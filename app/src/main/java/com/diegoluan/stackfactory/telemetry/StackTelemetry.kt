package com.diegoluan.stackfactory.telemetry

import android.content.Context
import android.os.Build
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
 * Eventos são persistidos antes do envio. WorkManager tenta novamente ao haver rede.
 * Não depender de onDestroy() ou bloquear a saída do app.
 */
object StackTelemetry {
    private const val TAG = "StackTelemetry"
    private const val PREFS = "stackfactory_telemetry_settings"
    private const val KEY_ENABLED = "telemetry_opt_in_v2"
    private const val KEY_LEGACY_ENABLED = "telemetry_opt_in"
    private const val KEY_OPEN_GAME = "unfinished_game"
    private const val SYNC_NAME = "stackfactory_telemetry_upload"
    private const val DELETE_NAME = "stackfactory_telemetry_delete"
    private const val KEY_DELETE_REMOTE = "delete_remote_pending"
    private const val KEY_DELETE_OWNERS = "delete_remote_owners_v2"
    private const val KEY_UNRESOLVED_LEGACY = "delete_remote_unresolved_legacy"
    private const val KEY_LEGACY_OWNER = "pending_delete_uid"
    private const val CHECKPOINT_INTERVAL = 10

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
        applyAnalyticsCollection(app, enabled)
        applyCrashCollection(app, enabled)
        if (!enabled) runCatching { WorkManager.getInstance(app).cancelUniqueWork(SYNC_NAME) }
        if (remoteDeletionPending(app)) scheduleRemoteDeletion(app)

        // Partida perdida ao encerrar o processo: registra como interrompida,
        // sem inventar pontuação ou duplicar conclusão de partida.
        if (enabled) {
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val abandonedId = prefs.getString(KEY_OPEN_GAME, null)
            if (!abandonedId.isNullOrBlank()) {
                append(app, "game_interrupted", "", abandonedId, 0)
                prefs.edit().remove(KEY_OPEN_GAME).commit()
            }
            scheduleSync(app)
        }
    }

    fun isCollectionApproved(context: Context): Boolean =
        context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0 &&
            context.resources.getBoolean(R.bool.sf_telemetry_compliance_approved)

    fun hasStoredOptIn(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_ENABLED, false) || prefs.getBoolean(KEY_LEGACY_ENABLED, false)
    }

    fun isEnabled(context: Context): Boolean =
        TelemetryReleasePolicy.canCollect(isCollectionApproved(context),
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false))

    @Synchronized
    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        // Uniform hold for all users. A legacy opt-in never enables new collection.
        if (enabled && !isCollectionApproved(app)) return
        initialize(app)
        if (enabled && isEnabled(app)) return
        if (!enabled && !hasStoredOptIn(app)) return
        // Offline opt-out clears local events but cannot invent a remote owner.
        val pending = readDeletionQueue(app)
        val updated = if (!enabled) pending.request(currentUid()) else pending
        if (!app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, enabled)
                .remove(KEY_LEGACY_ENABLED)
                .putStringSet(KEY_DELETE_OWNERS, updated.owners)
                .putBoolean(KEY_UNRESOLVED_LEGACY, updated.unresolvedLegacy)
                .remove(KEY_DELETE_REMOTE)
                .remove(KEY_LEGACY_OWNER)
                .remove(KEY_OPEN_GAME)
                .commit()) {
            Log.w(TAG, "Não foi possível salvar a preferência de privacidade")
            return
        }
        applyAnalyticsCollection(app, enabled)
        applyCrashCollection(app, enabled)
        if (enabled) {
            if (inForeground) {
                sessionId = newId()
                foregroundAtMs = System.currentTimeMillis()
                append(app, "sf_session_open", sessionId, "", 0, deviceDescription())
            }
            scheduleSync(app)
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
        append(app, "sf_session_open", sessionId, "", 0, deviceDescription())
        scheduleSync(app)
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
        if (!DebugIntegrationMode.telemetry(app)) store?.purgeUploaded()
        scheduleSync(app)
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
        if (!DebugIntegrationMode.telemetry(app)) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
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
        if (!DebugIntegrationMode.telemetry(app)) app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_OPEN_GAME).commit()
        scheduleSync(app)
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
        val event = TelemetryRecord(
            id = newId(),
            type = type,
            sessionId = session,
            gameId = game,
            createdAtMs = System.currentTimeMillis(),
            value = value,
            detail = detail
        )
        try {
            if (store?.append(event) == true) {
                logAnalytics(context, type, value, detail)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Falha local de telemetria; nao bloquear jogabilidade", error)
        }
    }

    /** Reenvio no inicio, a cada partida encerrada e quando o app vai ao fundo. */
    fun scheduleSync(context: Context) {
        val app = context.applicationContext
        if (DebugIntegrationMode.telemetry(app) || !isEnabled(app) || remoteDeletionPending(app)) return
        try {
            val request = OneTimeWorkRequestBuilder<TelemetryUploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(app).enqueueUniqueWork(
                SYNC_NAME, ExistingWorkPolicy.KEEP, request
            )
        } catch (error: Exception) {
            Log.w(TAG, "Nao foi possivel agendar envio", error)
        }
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
        else scheduleSync(context)
    }

    /** Ao trocar UID, eventos analíticos não enviados não podem migrar de conta. */
    @Synchronized
    fun prepareForAccountChange(context: Context) {
        val app = context.applicationContext
        WorkManager.getInstance(app).cancelUniqueWork(SYNC_NAME)
        // A legacy request without a known UID must never be assigned to a new login.
        store?.purgeAll()
        inForeground = false
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(KEY_OPEN_GAME).commit()
        game.abandon()
        sessionId = ""
    }

    @Synchronized
    fun remoteDeletionFinished(context: Context, uid: String): Boolean {
        val pending = readDeletionQueue(context).complete(uid)
        val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY_DELETE_OWNERS, pending.owners)
            .putBoolean(KEY_UNRESOLVED_LEGACY, pending.unresolvedLegacy)
            .remove(KEY_DELETE_REMOTE).remove(KEY_LEGACY_OWNER).commit()
        if (saved) scheduleSync(context)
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
            }
            FirebaseAnalytics.getInstance(context).logEvent(type, params)
        } catch (error: Exception) {
            Log.w(TAG, "Falha ao registrar evento Analytics", error)
        }
    }

    private fun applyAnalyticsCollection(context: Context, enabled: Boolean) {
        if (!FirebaseApp.getApps(context).any()) return
        runCatching { FirebaseAnalytics.getInstance(context).setAnalyticsCollectionEnabled(enabled) }
            .onFailure { Log.w(TAG, "Analytics indisponivel", it) }
    }

    private fun applyCrashCollection(context: Context, enabled: Boolean) {
        if (!FirebaseApp.getApps(context).any()) return
        runCatching {
            FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(enabled)
        }.onFailure { Log.w(TAG, "Crashlytics indisponivel", it) }
    }

    private fun deviceDescription(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80)

    private fun newId(): String = UUID.randomUUID().toString()
}
