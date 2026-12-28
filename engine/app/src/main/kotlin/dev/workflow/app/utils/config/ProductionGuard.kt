package dev.workflow.app.utils.config

import dev.workflow.app.services.isProduction
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.env.Environment

private val ENCRYPTED = setOf("require", "verify-ca", "verify-full")

/**
 * soc2.5, soc2.6: production refuses to start with dev identity (`X-User`, the local persona file), a database
 * connection that may be unencrypted, or `TLS` off. An initializer (spring.factories), so it runs once logging is up and
 * before any bean exists: nothing has connected to the database yet. The message names settings, never their values.
 */
class ProductionGuard : ApplicationContextInitializer<ConfigurableApplicationContext> {
    override fun initialize(context: ConfigurableApplicationContext) {
        val problems = productionProblems(context.environment)
        check(problems.isEmpty()) { "refusing to start in production: ${problems.joinToString("; ")}" }
    }
}

/** What stops this environment from running as production; empty when it is safe, or is not production. */
fun productionProblems(environment: Environment): List<String> {
    if (!isProduction(environment)) return emptyList()
    fun setting(name: String) = environment.getProperty(name).orEmpty().trim()
    return listOfNotNull(
        "AUTH_MODE must be live (dev trusts the X-User header)".takeUnless { setting("workflow.auth.mode").equals("live", ignoreCase = true) },
        "RBAC_URL must be an https URL (there is no local user or role store)".takeUnless { setting("workflow.rbac.url").startsWith("https://", ignoreCase = true) },
        "DATABASE_URL needs sslmode=require, verify-ca or verify-full".takeUnless { encrypted(setting("spring.datasource.url")) },
        "TLS must be true (the engine runs behind an HTTPS proxy)".takeUnless { setting("workflow.tls").equals("true", ignoreCase = true) },
    )
}

/** Every `sslmode` in the JDBC URL demands TLS, and there is at least one. */
private fun encrypted(url: String): Boolean {
    val modes = url.substringAfter('?', "").split('&').filter { it.startsWith("sslmode=") }.map { it.substringAfter('=') }
    return modes.isNotEmpty() && modes.all { it in ENCRYPTED }
}
