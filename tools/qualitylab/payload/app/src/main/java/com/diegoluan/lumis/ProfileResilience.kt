package com.diegoluan.lumis

import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Shared, Android-independent policy. This snapshot is never an authorization or balance. */
data class ConfirmedProfile(val revision: Long, val avatarId: String, val displayName: String, val items: List<String>) {
    companion object {
        private val id = Regex("[A-Za-z0-9_.:-]{1,96}")
        fun decode(raw: Map<String, Any?>): ConfirmedProfile {
            val number = raw["revision"] as? Number ?: error("Missing revision")
            val revision = number.toLong()
            require(revision >= 0 && revision <= 9_007_199_254_740_991L && number.toDouble() == revision.toDouble())
            val avatar = raw["avatarId"] as? String ?: error("Missing avatar")
            require(id.matches(avatar))
            val name = raw["displayName"] as? String ?: error("Missing name")
            require(name.length <= 64 && name.none { it.isISOControl() })
            val items = raw["items"] as? List<*> ?: error("Missing inventory")
            require(items.size <= 1000 && items.all { it is String && id.matches(it) })
            return ConfirmedProfile(revision, avatar, name, items.filterIsInstance<String>().distinct().sorted())
        }
    }
}

enum class CoreStatus { VISITOR, TEST_MODE, SYNCING, CONNECTED, RETRY_WAIT, BLOCKED }
data class CoreView(val status: CoreStatus, val profile: ConfirmedProfile? = null, val retrySeconds: Long = 0)

/** No raw UID in a filename, no collision between anonymous/Google sessions or the legacy device wallet. */
object LumisIsolation {
    fun uidKey(uid: String): String {
        require(uid.isNotBlank() && uid.length <= 128)
        return MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    // Old device wallet remains available to offline play, never imported into an account.
    fun localWallet(uid: String?): String = if (uid == null) "stackfactory_lumis_v1.db"
        else "stackfactory_lumis_uid_${uidKey(uid)}.db"
}

interface ProfileCache {
    suspend fun read(uid: String): ConfirmedProfile?
    suspend fun write(uid: String, profile: ConfirmedProfile)
}

/** A Firebase permission or contract error must not be retried endlessly. */
object CoreRetry {
    fun retryable(code: String): Boolean = code in setOf("UNAVAILABLE", "DEADLINE_EXCEEDED", "RESOURCE_EXHAUSTED", "ABORTED", "INTERNAL", "UNKNOWN", "IO")
    fun seconds(failures: Int): Long = (10L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(300L)
}
class CoreFailure(val code: String) : Exception(code)

/** One instance per signed-in composition. Never issues monetary or equip operations. */
class ProfileSession(
    private val uid: String,
    private val cache: ProfileCache,
    private val currentUid: () -> String?,
    private val join: suspend () -> Map<String, Any?>,
    private val timeoutMs: Long = 15_000L
) {
    var view = CoreView(CoreStatus.SYNCING)
        private set
    private var failures = 0
    private var inFlight = false
    private var invalidated = false
    private fun active() = !invalidated && currentUid() == uid
    fun invalidate() { invalidated = true; view = CoreView(CoreStatus.VISITOR) }
    suspend fun restore(): CoreView {
        if (!active()) { invalidate(); return view }
        val cached = try { cache.read(uid) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (active()) view = CoreView(CoreStatus.SYNCING, cached) else invalidate()
        return view
    }
    suspend fun refresh(publish: (CoreView) -> Unit = {}): CoreView {
        if (!active()) { invalidate(); return view }
        if (inFlight) return view
        inFlight = true
        view = CoreView(CoreStatus.SYNCING, view.profile)
        try {
            publish(view)
            val next = withTimeout(timeoutMs) { ConfirmedProfile.decode(join()) }
            if (!active()) { invalidate(); return view }
            val previous = view.profile
            // Never replace a newer confirmed profile with a stale reply.
            if (previous != null && next.revision < previous.revision) throw CoreFailure("STALE_RESPONSE")
            try { cache.write(uid, next) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* cache is optional */ }
            if (!active()) { invalidate(); return view }
            failures = 0
            view = CoreView(CoreStatus.CONNECTED, next)
        } catch (e: TimeoutCancellationException) {
            failed("DEADLINE_EXCEEDED")
        } catch (e: CancellationException) {
            throw e
        } catch (e: CoreFailure) {
            failed(e.code)
        } catch (_: Exception) {
            failed("INVALID_RESPONSE")
        } finally { inFlight = false }
        if (!active()) invalidate()
        return view
    }
    private fun failed(code: String) {
        if (!active()) { invalidate(); return }
        failures = (failures + 1).coerceAtMost(32)
        view = if (CoreRetry.retryable(code)) CoreView(CoreStatus.RETRY_WAIT, view.profile, CoreRetry.seconds(failures))
            else CoreView(CoreStatus.BLOCKED, view.profile)
    }
}
