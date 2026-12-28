package dev.workflow.app

import dev.workflow.app.utils.config.productionProblems
import dev.workflow.app.utils.config.web.TlsOnlyFilter
import org.junit.jupiter.api.Test
import org.springframework.mock.env.MockEnvironment
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import tools.jackson.databind.json.JsonMapper
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val SECURE_DB = "jdbc:postgresql://db.example.com:5432/workflow?sslmode=require"

/** soc2.5 (no access outside central RBAC) and soc2.6 (encrypted connections enforced). */
class ProductionGuardTest {
    private val safe = mapOf(
        "APP_ENV" to "prod",
        "workflow.auth.mode" to "live",
        "workflow.rbac.url" to "https://rbac.example.com",
        "spring.datasource.url" to SECURE_DB,
        "workflow.tls" to "true",
    )

    private fun problems(vararg changed: Pair<String, String>): List<String> =
        productionProblems(MockEnvironment().apply { (safe + changed).forEach { (k, v) -> setProperty(k, v) } })

    private fun assertRefused(setting: String, vararg changed: Pair<String, String>) =
        assertTrue(problems(*changed).single().startsWith(setting), "${problems(*changed)}")

    @Test
    fun `SOC2 a safe production starts and a dev setup is left alone`() {
        assertEquals(emptyList(), problems())
        assertEquals(emptyList(), productionProblems(MockEnvironment()))
        assertEquals(emptyList(), problems("APP_ENV" to "staging", "workflow.auth.mode" to "dev"))
    }

    @Test
    fun `SOC2 production refuses dev identity and a local role store`() {
        assertRefused("AUTH_MODE", "workflow.auth.mode" to "dev")
        assertRefused("AUTH_MODE", "workflow.auth.mode" to "")
        assertRefused("RBAC_URL", "workflow.rbac.url" to "")
        assertRefused("RBAC_URL", "workflow.rbac.url" to "http://rbac.example.com")
        for (name in listOf("production", "live", "PROD")) assertRefused("AUTH_MODE", "APP_ENV" to name, "workflow.auth.mode" to "dev")
        for (profile in listOf("prod", "production", "live")) {
            val byProfile = MockEnvironment().apply { setActiveProfiles(profile) }
            assertEquals(4, productionProblems(byProfile).size, profile)
        }
    }

    @Test
    fun `SOC2 production refuses a database URL that does not demand TLS, and TLS off`() {
        val base = "jdbc:postgresql://db:5432/workflow"
        for (query in listOf("", "?sslmode=disable", "?sslmode=prefer", "?ssl=true", "?sslmode=require&sslmode=disable")) {
            assertRefused("DATABASE_URL", "spring.datasource.url" to base + query)
        }
        for (mode in listOf("require", "verify-ca", "verify-full")) {
            assertEquals(emptyList(), problems("spring.datasource.url" to "$base?user=x&sslmode=$mode"))
        }
        assertRefused("TLS", "workflow.tls" to "false")
    }

    /** The real process, as it ships: `main` in its own JVM, configured by environment variables only. */
    @Test
    fun `SOC2 the engine started in production with AUTH_MODE=dev exits non-zero and says why`() {
        val out = File.createTempFile("production-guard", ".log").apply { deleteOnExit() }
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(java, "dev.workflow.app.WorkflowEngineApplicationKt").redirectErrorStream(true).redirectOutput(out).apply {
            environment().putAll(
                mapOf(
                    "CLASSPATH" to System.getProperty("java.class.path"), "PORT" to "0", "APP_ENV" to "prod", "AUTH_MODE" to "dev",
                    "RBAC_URL" to "https://rbac.example.com", "TLS" to "true", "DATABASE_URL" to SECURE_DB,
                ),
            )
        }.start()
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "still running after 60 s")
        } finally {
            process.destroyForcibly()
        }
        assertNotEquals(0, process.exitValue())
        assertTrue(out.readText().contains("refusing to start in production: AUTH_MODE must be live"), out.readText().take(2000))
    }

    private fun status(path: String, proto: String?, tls: Boolean = true): Int {
        val request = MockHttpServletRequest("GET", path).apply { if (proto != null) addHeader("X-Forwarded-Proto", proto) }
        val response = MockHttpServletResponse()
        TlsOnlyFilter(JsonMapper(), tls).doFilter(request, response, MockFilterChain())
        return response.status
    }

    @Test
    fun `SOC2 with TLS on plain HTTP answers 426, and HTTPS and the probes pass`() {
        assertEquals(426, status("/api/v1/instances", "http"))
        assertEquals(426, status("/api/v1/instances", null))
        assertEquals(426, status("/api/v1/instances", "http, https"))
        assertEquals(200, status("/api/v1/instances", "https"))
        for (probe in listOf("/health", "/ready")) assertEquals(200, status(probe, "http"))
        assertEquals(200, status("/api/v1/instances", "http", tls = false))
    }
}
