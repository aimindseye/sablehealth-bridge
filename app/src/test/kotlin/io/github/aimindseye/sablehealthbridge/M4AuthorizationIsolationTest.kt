package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.SLEEP_SCOPE
import io.github.aimindseye.sablehealthbridge.core.m4ScopeAccepted
import io.github.aimindseye.sablehealthbridge.core.m4Scopes
import io.github.aimindseye.sablehealthbridge.core.scopeAccepted
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4AuthorizationIsolationTest {
    @Test
    fun alternatingRequestsDoNotAccumulateScopes() {
        val sleep = probeAuthorizationRequest()
        val cloud = m4Request()
        val again = probeAuthorizationRequest()
        for (request in listOf(sleep, cloud, again)) {
            check(request.optOutIncludingGrantedScopes)
            check(!request.isOfflineAccessRequested)
        }
        val sleepScopes = sleep.requestedScopes.map { it.scopeUri }.toSet()
        val cloudScopes = cloud.requestedScopes.map { it.scopeUri }.toSet()
        val nextScopes = again.requestedScopes.map { it.scopeUri }.toSet()
        check(sleepScopes == setOf(SLEEP_SCOPE) && nextScopes == sleepScopes)
        check(cloudScopes == m4Scopes)
        val access = "synthetic-access"
        check(scopeAccepted(sleepScopes, access))
        check(m4ScopeAccepted(cloudScopes, access))
        check(scopeAccepted(nextScopes, access))
        check(!scopeAccepted(sleepScopes + cloudScopes, access))
        check(!m4ScopeAccepted(sleepScopes + cloudScopes, access))
        check(silentAccess(ProbeAuthorization(false, nextScopes, access)) == access)
        check(runCatching { silentAccess(ProbeAuthorization(true, nextScopes, access)) }.isFailure)
        check(runCatching { silentAccess(ProbeAuthorization(false, cloudScopes, access)) }.isFailure)
    }

    @Test
    fun rejectionMessagesAreSpecificAndContainNoGrantMaterial() {
        check(sleepGrantProblem(emptySet()).startsWith("Sleep read access not granted"))
        check(sleepGrantProblem(m4Scopes + SLEEP_SCOPE).startsWith("Unexpected Google scopes"))
        check(sleepGrantProblem(setOf(SLEEP_SCOPE)).startsWith("Google sleep access token unavailable"))
    }
}
