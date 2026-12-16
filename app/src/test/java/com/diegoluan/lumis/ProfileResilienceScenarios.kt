package com.diegoluan.lumis

import kotlinx.coroutines.*

/** Same scenarios run by Gradle/JUnit and the standalone JVM harness. No Firebase/network. */
object ProfileResilienceScenarios {
    private fun profile(revision: Long = 1, avatar: String = "classic") = mapOf<String, Any?>(
        "revision" to revision, "avatarId" to avatar, "displayName" to "Player", "items" to listOf(avatar, avatar))
    private class MemoryCache : ProfileCache {
        val values = mutableMapOf<String, ConfirmedProfile>()
        override suspend fun read(uid: String) = values[uid]
        override suspend fun write(uid: String, profile: ConfirmedProfile) { values[uid] = profile }
    }
    fun cases(): Map<String, suspend () -> Unit> = linkedMapOf(
        "isolation" to {
            check(LumisIsolation.localWallet(null) == "stackfactory_lumis_v1.db")
            check(LumisIsolation.localWallet("a") != LumisIsolation.localWallet("b"))
            check(LumisIsolation.localWallet("a") != LumisIsolation.localWallet(null))
            check(LumisIsolation.localWallet("a") == LumisIsolation.localWallet("a"))
            check(!LumisIsolation.localWallet("../../outside").contains('/'))
        },
        "decodeStrict" to {
            check(ConfirmedProfile.decode(profile()).items == listOf("classic"))
            for (bad in listOf(profile() - "items", profile() + ("revision" to -1), profile() + ("revision" to 1.5), profile() + ("items" to listOf(2)), profile() + ("avatarId" to "../"), profile() + ("displayName" to "bad\nname"))) {
                check(runCatching { ConfirmedProfile.decode(bad) }.isFailure)
            }
        },
        "offlineWithoutCache" to {
            val s = ProfileSession("a", MemoryCache(), { "a" }, { throw CoreFailure("UNAVAILABLE") })
            check(s.restore().profile == null)
            check(s.refresh() == CoreView(CoreStatus.RETRY_WAIT, retrySeconds = 10))
        },
        "offlineCacheAndRecovery" to {
            val c = MemoryCache(); c.write("a", ConfirmedProfile.decode(profile(2)))
            var online = false
            val s = ProfileSession("a", c, { "a" }, { if (!online) throw CoreFailure("UNAVAILABLE") else profile(3, "fox") })
            check(s.restore().profile?.revision == 2L)
            repeat(8) { n -> val v = s.refresh(); check(v.status == CoreStatus.RETRY_WAIT && v.profile?.revision == 2L && v.retrySeconds == CoreRetry.seconds(n+1)) }
            online = true; check(s.refresh().profile?.avatarId == "fox"); check(s.view.status == CoreStatus.CONNECTED)
            check(c.read("a")?.revision == 3L)
            online = false; check(s.refresh().retrySeconds == 10L)
        },
        "permissionStopsRetry" to {
            val s = ProfileSession("a", MemoryCache(), { "a" }, { throw CoreFailure("PERMISSION_DENIED") })
            check(s.refresh().status == CoreStatus.BLOCKED)
            check(s.view.retrySeconds == 0L)
            check(!CoreRetry.retryable("UNAUTHENTICATED")); check(!CoreRetry.retryable("INVALID_ARGUMENT"))
        },
        "timeout" to {
            val s = ProfileSession("a", MemoryCache(), { "a" }, { delay(1000); profile() }, timeoutMs = 25)
            check(s.refresh().status == CoreStatus.RETRY_WAIT)
        },
        "staleRevision" to {
            val c = MemoryCache(); c.write("a", ConfirmedProfile.decode(profile(4)))
            val s = ProfileSession("a", c, { "a" }, { profile(3) }); s.restore()
            check(s.refresh().status == CoreStatus.BLOCKED); check(c.read("a")?.revision == 4L)
        },
        "accountChangeDuringRequest" to {
            val c = MemoryCache(); var uid: String? = "a"
            val s = ProfileSession("a", c, { uid }, { uid = "b"; profile() })
            check(s.refresh() == CoreView(CoreStatus.VISITOR)); check(c.values.isEmpty())
            val b = ProfileSession("b", c, { uid }, { profile(3) }); check(b.restore().profile == null); check(b.refresh().profile?.revision == 3L)
        },
        "logoutAndSameUidLogin" to {
            val c = MemoryCache(); var uid: String? = "a"
            lateinit var s: ProfileSession
            s = ProfileSession("a", c, { uid }, { uid = null; s.invalidate(); uid = "a"; profile() })
            check(s.refresh() == CoreView(CoreStatus.VISITOR)); check(c.values.isEmpty())
        },
        "cacheIsolationAcrossRestart" to {
            val c = MemoryCache(); c.write("a", ConfirmedProfile.decode(profile(9)))
            val b = ProfileSession("b", c, { "b" }, { throw CoreFailure("IO") })
            check(b.restore().profile == null); check(b.refresh().profile == null)
            val a = ProfileSession("a", c, { "a" }, { throw CoreFailure("IO") })
            check(a.restore().profile?.revision == 9L)
        },
        "concurrentRefresh" to {
            coroutineScope {
                val c = MemoryCache(); var calls = 0
                val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
                val s = ProfileSession("a", c, { "a" }, { calls++; entered.complete(Unit); release.await(); profile() })
                val first = async { s.refresh() }; entered.await()
                check(s.refresh().status == CoreStatus.SYNCING); check(calls == 1)
                release.complete(Unit); check(first.await().status == CoreStatus.CONNECTED)
            }
        },
        "lifecycleCancellation" to {
            coroutineScope {
                val c = MemoryCache(); val entered = CompletableDeferred<Unit>()
                var count = 0
                val s = ProfileSession("a", c, { "a" }, { if (++count == 1) { entered.complete(Unit); awaitCancellation() }; profile() })
                val job = launch { s.refresh() }; entered.await(); job.cancelAndJoin()
                check(c.values.isEmpty()); check(s.refresh().status == CoreStatus.CONNECTED)
            }
        },
        "cacheFailureDoesNotBlockGame" to {
            val c = object : ProfileCache {
                override suspend fun read(uid: String): ConfirmedProfile? = error("broken file")
                override suspend fun write(uid: String, profile: ConfirmedProfile) { error("disk full") }
            }
            val s = ProfileSession("a", c, { "a" }, { profile() }); check(s.restore().profile == null)
            check(s.refresh().status == CoreStatus.CONNECTED)
        },
        "malformedServerReply" to {
            val c = MemoryCache(); c.write("a", ConfirmedProfile.decode(profile()))
            val s = ProfileSession("a", c, { "a" }, { emptyMap() }); s.restore()
            check(s.refresh().status == CoreStatus.BLOCKED); check(s.view.profile?.revision == 1L)
        },
        "boundedBackoff" to {
            check((1..8).map(CoreRetry::seconds) == listOf(10L,20L,40L,80L,160L,300L,300L,300L))
            check(CoreRetry.retryable("DEADLINE_EXCEEDED")); check(!CoreRetry.retryable("NOT_FOUND"))
        }
    )
    fun runAll() = runBlocking { for ((name, test) in cases()) { test(); println("PASS $name") }; cases().size }
}
