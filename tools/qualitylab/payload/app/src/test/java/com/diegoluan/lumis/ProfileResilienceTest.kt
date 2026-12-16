package com.diegoluan.lumis

import org.junit.Test
import kotlinx.coroutines.runBlocking

class ProfileResilienceTest {
    private fun scenario(name: String) = runBlocking { ProfileResilienceScenarios.cases().getValue(name)() }
    @Test fun isolation() = scenario("isolation")
    @Test fun decodeStrict() = scenario("decodeStrict")
    @Test fun offlineWithoutCache() = scenario("offlineWithoutCache")
    @Test fun offlineCacheAndRecovery() = scenario("offlineCacheAndRecovery")
    @Test fun permissionStopsRetry() = scenario("permissionStopsRetry")
    @Test fun timeout() = scenario("timeout")
    @Test fun staleRevision() = scenario("staleRevision")
    @Test fun accountChangeDuringRequest() = scenario("accountChangeDuringRequest")
    @Test fun logoutAndSameUidLogin() = scenario("logoutAndSameUidLogin")
    @Test fun cacheIsolationAcrossRestart() = scenario("cacheIsolationAcrossRestart")
    @Test fun concurrentRefresh() = scenario("concurrentRefresh")
    @Test fun lifecycleCancellation() = scenario("lifecycleCancellation")
    @Test fun cacheFailureDoesNotBlockGame() = scenario("cacheFailureDoesNotBlockGame")
    @Test fun malformedServerReply() = scenario("malformedServerReply")
    @Test fun boundedBackoff() = scenario("boundedBackoff")
}
