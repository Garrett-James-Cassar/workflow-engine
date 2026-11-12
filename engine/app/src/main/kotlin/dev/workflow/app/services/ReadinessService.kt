package dev.workflow.app.services

import dev.workflow.app.domain.ports.DatabaseProbe
import org.springframework.stereotype.Component

/** Readiness: the app's own infrastructure only (its database). Other fleet apps are never checked. */
@Component
class ReadinessService(private val database: DatabaseProbe) {
    /** Check name to whether it answers. */
    fun checks(): Map<String, Boolean> = mapOf("db" to database.up())
}
