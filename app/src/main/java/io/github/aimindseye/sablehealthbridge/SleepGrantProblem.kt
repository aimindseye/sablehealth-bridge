package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.SLEEP_SCOPE

/** Only called after strict scope/token validation has rejected the grant. */
internal fun sleepGrantProblem(scopes: Collection<String>): String =
    when {
        SLEEP_SCOPE !in scopes -> "Sleep read access not granted; reconnect Google Health"
        scopes.toSet() != setOf(SLEEP_SCOPE) -> "Unexpected Google scopes; reconnect sleep access"
        else -> "Google sleep access token unavailable; reconnect Google Health"
    }
