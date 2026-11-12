package dev.workflow.app

import dev.workflow.app.services.TimeoutPoller
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.TestPropertySource
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.readValue
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestSupport::class, SpanCapture::class)
@TestPropertySource(
    properties = [
        "workflow.timeouts.poll-interval=1h",
        "workflow.service.backoff=1ms",
        "logging.structured.ecs.service.environment=test",
        "workflow.http.allowed-hosts=localhost,127.0.0.1",
        "workflow.allow-reset=true", // the demo reset needs the flag (ResetGuardTest covers it off)
        "workflow.rate-limit.enabled=false", // the limiter is disabled in tests; RateLimitTest turns it on
        "spring.datasource.url=jdbc:h2:mem:workflow-test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.locations=classpath:db/migration-h2",
    ],
)
abstract class ApiTest {
    @Autowired lateinit var env: Environment
    @Autowired lateinit var json: JsonMapper
    @Autowired lateinit var clock: MutableClock
    @Autowired lateinit var poller: TimeoutPoller
    @Autowired lateinit var jdbc: JdbcClient

    private val http = HttpClient.newHttpClient()

    data class Res(val status: Int, val body: Any?) {
        @Suppress("UNCHECKED_CAST")
        val map get() = body as Map<String, Any?>

        @Suppress("UNCHECKED_CAST")
        val list get() = body as List<Map<String, Any?>>
    }

    /** Flow steps act as the engine admin unless a test names a persona; `user = ""` sends no identity at all. */
    protected fun call(method: String, path: String, user: String? = ADMIN, body: Any? = null): Res {
        val req = HttpRequest.newBuilder(URI.create("http://localhost:${env.getProperty("local.server.port")}$path"))
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(json.writeValueAsString(it)) } ?: HttpRequest.BodyPublishers.noBody())
            .header("Content-Type", "application/json")
            .apply { if (!user.isNullOrEmpty()) header("X-User", user) }
            .build()
        val res = http.send(req, HttpResponse.BodyHandlers.ofString())
        val parsed: Any? = if (res.body().isBlank()) null else runCatching { json.readValue<Any?>(res.body()) }.getOrDefault(res.body())
        return Res(res.statusCode(), parsed)
    }

    /** A response as the wire shows it: status, headers (lower-case names) and text. */
    data class Raw(val status: Int, val headers: Map<String, String>, val text: String) {
        @Suppress("UNCHECKED_CAST")
        val map get() = tools.jackson.databind.json.JsonMapper.builder().build().readValue(text, Map::class.java) as Map<String, Any?>
    }

    /** Sends the exact bytes and content type given (no JSON encoding), for the rejection tests. */
    protected fun raw(
        method: String,
        path: String,
        user: String? = ADMIN,
        body: String? = null,
        contentType: String? = "application/json",
        chunked: Boolean = false,
    ): Raw {
        val publisher = when {
            body == null -> HttpRequest.BodyPublishers.noBody()
            chunked -> HttpRequest.BodyPublishers.ofInputStream { body.byteInputStream() }
            else -> HttpRequest.BodyPublishers.ofString(body)
        }
        val req = HttpRequest.newBuilder(URI.create("http://localhost:${env.getProperty("local.server.port")}$path"))
            .method(method, publisher)
            .apply { if (contentType != null) header("Content-Type", contentType) }
            .apply { if (!user.isNullOrEmpty()) header("X-User", user) }
            .build()
        val res = http.send(req, HttpResponse.BodyHandlers.ofString())
        return Raw(res.statusCode(), res.headers().map().mapValues { it.value.first() }.mapKeys { it.key.lowercase() }, res.body())
    }

    protected companion object {
        const val ADMIN = "e.admin"
    }

    protected fun doc(notional: Long = 75_000_000, counterparty: String = "ACME") = Mother.doc(notional, counterparty)

    protected fun start(vars: Map<String, Any?>, name: String = "confirmation-approval"): Res =
        call("POST", "/api/v1/definitions/$name/instances", "a.ops", mapOf("vars" to vars)).also { assertEquals(201, it.status, "${it.body}") }

    protected fun openTask(instance: Res): String {
        @Suppress("UNCHECKED_CAST")
        val tasks = instance.map["openTasks"] as List<Map<String, Any?>>
        return tasks.single()["id"] as String
    }

    protected fun complete(instance: Res, user: String, outcome: String, form: Map<String, Any?> = emptyMap()): Res =
        call("POST", "/api/v1/tasks/${openTask(instance)}/complete", user, mapOf("outcome" to outcome, "form" to form))

    @Suppress("UNCHECKED_CAST")
    protected fun Res.vars(path: String): Any? =
        path.split('.').fold(map["vars"]) { node, key -> (node as? Map<String, Any?>)?.get(key) }

}
