package dev.workflow.app.services

import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles

private val PRODUCTION = arrayOf("prod", "production", "live")

/** Production is the `prod`, `production` or `live` Spring profile, or one of those names in `APP_ENV` (any case). */
fun isProduction(environment: Environment): Boolean =
    environment.acceptsProfiles(Profiles.of(*PRODUCTION)) || environment.getProperty("APP_ENV")?.trim()?.lowercase() in PRODUCTION
