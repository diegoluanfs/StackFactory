package com.diegoluan.stackfactory.telemetry

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.diegoluan.stackfactory.R
import com.diegoluan.stackfactory.integration.DebugIntegrationMode
import com.diegoluan.stackfactory.privacy.AudienceStore
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Telemetria opt-in, separada dos dados necessários para jogar (Lumis/check-in).
 * Nenhum MAC, Android ID ou identificador publicitário é coletado por este módulo.
 * Uma nova instalação não é tratada como a mesma pessoa.
 *
 * GA4 SDK queues and batches analytics events itself. Do not duplicate new events in UID-linked Firestore.
 * Keep the legacy deletion queue independent of the analytics consent.
 */
object StackTelemetry {
    private const val TAG = "StackTelemetry"
    private const val PREFS = "stackfactory_telemetry_settings"
    private const val KEY_ENABLED = "telemetry_opt_in_v3"
    private const val KEY_PREVIOUS_ENABLED = "telemetry_opt_in_v2"
    private const val TEST_PREFS = "stackfactory_telemetry_test_settings"
    private const val KEY_LEGACY_ENABLED = "telemetry_opt_in"
    private const val KEY_OPEN_GAME = "unfinished_game"
    private const val SYNC_NAME = "stackfactory_telemetry_upload"
    private const val DELETE_NAME = "stackfactory_telemetry_delete"
    private const val KEY_DELETE_REMOTE = "delete_remote_pending"
    private const val KEY_DELETE_OWNERS = "delete_remote_owners_v2"
    private const val KEY_UNRESOLVED_LEGACY = "delete_remote_unresolved_legacy"
    private const val KEY_LEGACY_OWNER = "pending_delete_uid"

    private var store: TelemetryDatabase? = null
    private val game = TelemetryGameState()
    private var sessionId = ""
    private var foregroundAtMs = 0L
    private var inForeground = false

    @Synchronized
    fun initialize(context: Context) {
        if (store != null) return
        val app = context.applicationContext
        store = TelemetryDatabase(app)
        val enabled = isEnabled(app)
        applyStartupPrivacy(app)
        // The retired upload worker must never send old or new events into a different UID.
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(SYNC_NAME) }
        if (remoteDeletionPending(app)) scheduleRemoteDeletion(app)

        // Partida perdida ao encerrar o processo: registra como interrompida,
        // sem inventar pontuação ou duplicar conclusão de partida.
        if (enabled && !isDebug(app)) {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val abandonedId = prefs.getString(KEY_OPEN_GAME, null)
            if (!abandonedId.isNullOrBlank()) {
                append(app, "game_interrupted", "", abandonedId, 0)
                prefs.edit().remove(KEY_OPEN_GAME).commit()
            }
        }
    }


    private fun isDebug(context: Context) =
        context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0

    private fun consentPrefs(context: Context) = context.applicationContext.getSharedPreferences(
        if (isDebug(context)) TEST_PREFS else PREFS, Context.MODE_PRIVATE
    )

    fun isCollectionApproved(context: Context): Boolean =
        context.resources.getBoolean(R.bool.sf_telemetry_compliance_approved) &&
            AudienceStore.permitsOptionalRemote(context) &&
            (!isDebug(context) || DebugIntegrationMode.firebase(context))

    fun hasStoredOptIn(context: Context): Boolean {
        val prefs = consentPrefs(context)
        return prefs.getBoolean(KEY_ENABLED, false) || prefs.getBoolean(KEY_PREVIOUS_ENABLED, false) ||
            prefs.getBoolean(KEY_LEGACY_ENABLED, false)
    }

    /** Offer optional statistics only once to eligible adults with no recorded decision. */
    fun shouldOfferConsent(context: Context): Boolean {
        val prefs = consentPrefs(context)
        return isCollectionApproved(context) && !prefs.contains(KEY_ENABLED) &&
            !prefs.contains(KEY_PREVIOUS_ENABLED) && !prefs.contains(KEY_LEGACY_ENABLED)
    }

    @Synchronized
    fun recordConsentChoice(context: Context, enabled: Boolean) {
        if (!isCollectionApproved(context)) return
        setEnabled(context, enabled)
        // An explicit refusal must persist even when the SDK was already off.
        if (!enabled && !consentPrefs(context).contains(KEY_ENABLED)) {
            consentPrefs(context).edit().putBoolean(KEY_ENABLED, false).commit()
        }
    }

    fun isEnabled(context: Context): Boolean =
        TelemetryReleasePolicy.canCollect(isCollectionApproved(context),
            consentPrefs(context).getBoolean(KEY_ENABLED, false))

    fun applyStartupPrivacy(context: Context) {
        val enabled = isEnabled(context)
        applyAnalyticsCollection(context, enabled)
        // DebugView checks are intentionally not production crash reports.
        applyCrashCollection(context, enabled && !isDebug(context))
    }

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        // A fresh opt-in is always needed; unknown and minor ages cannot enable remote analytics.
        if (enabled && !isCollectionApproved(app)) return
        initialize(app)
        if (enabled && isEnabled(app)) return
        if (!enabled && !hasStoredOptIn(app)) {
            applyStartupPrivacy(app)
            return
        }
        if (isDebug(app)) {
            if (!consentPrefs(app).edit().putBoolean(KEY_ENABLED, enabled).commit()) return
            applyStartupPrivacy(app)
            if (enabled && inForeground) {
                sessionId = newId()
                foregroundAtMs = System.currentTimeMillis()
                append(app, "sf_session_open", sessionId, "", 0)
            } else if (!enabled) {
                game.abandon()
                sessionId = ""
                runCatching { FirebaseAnalytics.getInstance(app).resetAnalyticsData() }
            }
            return
        }
        // Offline opt-out clears local events but cannot invent a remote owner.
        val pending = readDeletionQueue(app)
        val updated = if (!enabled) pending.request(currentUid()) else pending
        if (!app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, enabled)
                .remove(KEY_LEGACY_ENABLED)
                .remove(KEY_PREVIOUS_ENABLED)
                .putStringSet(KEY_DELETE_OWNERS, updated.owners)
                .putBoolean(KEY_UNRESOLVED_LEGACY, updated.unresolvedLegacy)
                .remove(KEY_DELETE_REMOTE)
                .remove(KEY_LEGACY_OWNER)
                .remove(KEY_OPEN_GAME)
                .commit()) {
            Log.w(TAG, "Não foi possível salvar a preferência de privacidade")
            return
        }
        applyStartupPrivacy(app)
        if (enabled) {
            if (inForeground) {
                sessionId = newId()
                foregroundAtMs = System.currentTimeMillis()
                append(app, "sf_session_open", sessionId, "", 0)
            }
        } else {
            // Cancela envios futuros e elimina a fila local de análise.
            WorkManager.getInstance(app).cancelUniqueWork(SYNC_NAME)
            store?.purgeAll()
            scheduleRemoteDeletion(app)
            sessionId = ""
            game.abandon()
            FirebaseApp.getApps(app).firstOrNull()?.let {
                runCatching { FirebaseAnalytics.getInstance(app).resetAnalyticsData() }
            }
        }
    }

    private fun recordingEnabled(context: Context) = isEnabled(context) || DebugIntegrationMode.telemetry(context)

    @Synchronized
    fun onForeground(context: Context) {
        val app = context.applicationContext
        initialize(app)
        if (inForeground) return
        inForeground = true
        if (!recordingEnabled(app)) return
        sessionId = newId()
        foregroundAtMs = System.currentTimeMillis()
        append(app, "sf_session_open", sessionId, "", 0)
    }

    @Synchronized
    fun onBackground(context: Context) {
        val app = context.applicationContext
        if (!inForeground) return
        inForeground = false
        if (!recordingEnabled(app)) return
        val seconds = ((System.currentTimeMillis() - foregroundAtMs) / 1000L)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        append(app, "sf_session_close", sessionId, "", seconds)
        sessionId = ""
        if (!isDebug(app)) store?.purgeUploaded()
    }

    @Synchronized
    fun gameStarted(context: Context) {
        val app = context.applicationContext
        initialize(app)
        if (!recordingEnabled(app)) return
        // Um reinício manual no meio da partida encerra a tentativa anterior como abandono.
        if (game.abandon()) append(app, "sf_game_abandoned", sessionId, game.gameId.orEmpty(), game.lastScore)
        val newGameId = newId()
        game.start(newGameId, System.currentTimeMillis())
        if (!isDebug(app)) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_OPEN_GAME, newGameId).commit()
        append(app, "sf_game_started", sessionId, newGameId, 0)
    }

    @Synchronized
    fun scoreChanged(context: Context, score: Int) {
        val app = context.applicationContext
        if (!recordingEnabled(app)) return
        val changed = game.score(score) ?: return
        val (old, latest) = changed
        val gameId = game.gameId.orEmpty()
        if (TelemetryRules.isCheckpoint(old, latest)) {
            append(app, "sf_score_checkpoint", sessionId, gameId, latest)
        }
        TelemetryRules.newlyReachedMilestones(old, latest).forEach { threshold ->
            append(app, "sf_medal_reached", sessionId, gameId, threshold)
        }
    }

    @Synchronized
    fun gameFinished(context: Context, finalScore: Int) {
        val app = context.applicationContext
        if (!recordingEnabled(app)) return
        if (!game.finish(finalScore)) return
        val duration = (System.currentTimeMillis() - game.startedAtMs)
            .coerceAtLeast(0L) / 1000L
        append(
            app, "sf_game_finished", sessionId, game.gameId.orEmpty(), game.lastScore,
            "seconds:${duration.coerceAtMost(86400L)}"
        )
        if (!isDebug(app)) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_OPEN_GAME).commit()
    }

    @Synchronized
    fun revived(context: Context) {
        val app = context.applicationContext
        if (!recordingEnabled(app) || !game.canRevive()) return
        append(app, "sf_game_revived", sessionId, game.gameId.orEmpty(), game.lastScore)
    }

    @Synchronized
    fun skillSelected(context: Context, skill: String) {
        val app = context.applicationContext
        if (!recordingEnabled(app) || game.gameId == null) return
        append(app, "sf_skill_selected", sessionId, game.gameId.orEmpty(), 0, skill)
    }

    @Synchronized
    fun lumisGranted(context: Context, awardedCentilumis: Int) {
        val app = context.applicationContext
        if (!recordingEnabled(app) || awardedCentilumis <= 0) return
        // Apenas análise: este evento nunca altera nem valida o saldo de Lumis.
        append(app, "sf_lumis_earned", sessionId, game.gameId.orEmpty(), awardedCentilumis)
    }

    private fun append(
        context: Context,
        type: String,
        session: String,
        game: String,
        value: Int,
        detail: String = ""
    ) {
        if (DebugIntegrationMode.telemetry(context)) {
            // Real gameplay hooks and rules, isolated output. No identifiers, storage or network.
            Log.d("StackTelemetryTest", "$type value=$value")
            return
        }
        if (!isEnabled(context)) return
        // Firebase Analytics provides buffering; do not store event/session IDs in Firestore.
        logAnalytics(context, type, value, detail)
    }

    /** Retained API for legacy callers; no new UID-linked analytics uploads. */
    fun scheduleSync(context: Context) {
        // Only cancel old jobs; Analytics manages delivery separately.
        runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(SYNC_NAME) }
    }

    fun adStatus(context: Context, format: String, action: String, demo: Boolean) {
        if (!isEnabled(context) || !FirebaseApp.getApps(context).any()) return
        if (isDebug(context) && (!DebugIntegrationMode.firebase(context) || !demo)) return
        if (!isDebug(context) && demo) return
        if (format !in setOf("banner", "interstitial", "rewarded") ||
            action !in setOf("request", "loaded", "load_failed", "shown", "impression", "earned", "show_failed", "show_exception")) return
        runCatching {
            FirebaseAnalytics.getInstance(context).logEvent("sf_ad_status", Bundle().apply {
                putString("ad_format", format)
                putString("ad_action", action)
                putLong("test_event", if (demo) 1L else 0L)
            })
        }.onFailure { Log.w(TAG, "Failed to log ad diagnostic", it) }
    }

    private fun currentUid(): String? =
        runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()

    private fun readDeletionQueue(context: Context): TelemetryDeletionQueue {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return TelemetryDeletionQueue(
            prefs.getStringSet(KEY_DELETE_OWNERS, emptySet()).orEmpty().toSet(),
            prefs.getBoolean(KEY_UNRESOLVED_LEGACY, false)
        ).migrate(prefs.getBoolean(KEY_DELETE_REMOTE, false), prefs.getString(KEY_LEGACY_OWNER, null))
    }

    @Synchronized
    fun remoteDeletionPending(context: Context, uid: String? = currentUid()): Boolean =
        readDeletionQueue(context).pending(uid)

    /** Resume only requests belonging to the authenticated user. */
    fun onIdentityAvailable(context: Context) {
        if (remoteDeletionPending(context)) scheduleRemoteDeletion(context)
    }

    /** Ao trocar UID, eventos analíticos não enviados não podem migrar de conta. */
    @Synchronized
    fun prepareForAccountChange(context: Context) {
        val app = context.applicationContext
        // Optional cleanup steps are independent. The old uploader remains retired;
        // a failed cancellation or local DB operation must not prevent auth or carry
        // the in-memory session into a different UID.
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(SYNC_NAME) }
            .onFailure { Log.w(TAG, "Account-change cancellation failed: ${it.javaClass.simpleName}") }
        runCatching { store?.purgeAll() }
            .onFailure { Log.w(TAG, "Account-change local purge failed: ${it.javaClass.simpleName}") }
        inForeground = false
        game.abandon()
        sessionId = ""
        runCatching { app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_OPEN_GAME).commit() }
            .onFailure { Log.w(TAG, "Account-change preference cleanup failed: ${it.javaClass.simpleName}") }
    }

    @Synchronized
    fun remoteDeletionFinished(context: Context, uid: String): Boolean {
        val pending = readDeletionQueue(context).complete(uid)
        val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_DELETE_OWNERS, pending.owners)
            .putBoolean(KEY_UNRESOLVED_LEGACY, pending.unresolvedLegacy)
            .remove(KEY_DELETE_REMOTE).remove(KEY_LEGACY_OWNER).commit()
        return saved
    }

    private fun scheduleRemoteDeletion(context: Context) {
        if (!FirebaseApp.getApps(context).any()) return
        val uid = currentUid() ?: return
        if (!remoteDeletionPending(context, uid)) return
        try {
            val request = OneTimeWorkRequestBuilder<TelemetryDeleteWorker>()
                .setInputData(workDataOf("owner_uid" to uid))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "$DELETE_NAME-$uid", ExistingWorkPolicy.KEEP, request
            )
        } catch (error: Exception) {
            Log.w(TAG, "Não foi possível agendar exclusão de telemetria", error)
        }
    }

    private fun logAnalytics(context: Context, type: String, value: Int, detail: String) {
        if (!FirebaseApp.getApps(context).any() || !isEnabled(context)) return
        try {
            val params = Bundle().apply {
                putLong("numeric_value", value.toLong())
                if (type == "sf_skill_selected") putString("skill_type", detail.take(40))
                if (type == "sf_game_finished") detail.removePrefix("seconds:").toLongOrNull()?.let { putLong("duration_seconds", it) }
            }
            FirebaseAnalytics.getInstance(context).logEvent(type, params)
            Log.d(TAG, "analytics_event=$type")
        } catch (error: Exception) {
            Log.w(TAG, "Falha ao registrar evento Analytics", error)
        }
    }

    private fun applyAnalyticsCollection(context: Context, enabled: Boolean) {
        if (!FirebaseApp.getApps(context).any()) return
        runCatching {
            val analytics = FirebaseAnalytics.getInstance(context)
            if (!enabled) analytics.setAnalyticsCollectionEnabled(false)
            analytics.setConsent(mapOf(
                FirebaseAnalytics.ConsentType.ANALYTICS_STORAGE to
                    if (enabled) FirebaseAnalytics.ConsentStatus.GRANTED else FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_STORAGE to FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_USER_DATA to FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_PERSONALIZATION to FirebaseAnalytics.ConsentStatus.DENIED
            ))
            if (enabled) analytics.setAnalyticsCollectionEnabled(true)
            Log.i(TAG, "analytics_collection_enabled=$enabled")
        }.onFailure { Log.w(TAG, "Analytics indisponivel", it) }
    }

    private fun applyCrashCollection(context: Context, enabled: Boolean) {
        if (!FirebaseApp.getApps(context).any()) return
        runCatching {
            FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(enabled)
        }.onFailure { Log.w(TAG, "Crashlytics indisponivel", it) }
    }

    private fun newId(): String = UUID.randomUUID().toString()
}
