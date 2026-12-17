package com.diegoluan.stackfactory.telemetry

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.util.concurrent.TimeUnit

/** Exclusão remota solicitada quando o jogador desativa a telemetria. */
class TelemetryDeleteWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        // Old jobs without a bound owner do not delete anything. A new job is
        // scheduled when the actual owner signs in.
        val uid = inputData.getString("owner_uid") ?: return Result.success()
        if (!StackTelemetry.remoteDeletionPending(app, uid)) return Result.success()
        if (FirebaseApp.getApps(app).isEmpty()) return Result.retry()
        try {
            val auth = FirebaseAuth.getInstance()
            if (auth.currentUser?.uid != uid) return Result.retry()
            val collection = FirebaseFirestore.getInstance()
                .collection("players").document(uid).collection("telemetry")
            // Lotes pequenos limitam memória/tempo e permitem retentativa.
            repeat(25) {
                if (isStopped || auth.currentUser?.uid != uid ||
                    !StackTelemetry.remoteDeletionPending(app, uid)) return Result.retry()
                val snapshot = Tasks.await(collection.limit(100).get(Source.SERVER), 25, TimeUnit.SECONDS)
                if (snapshot.isEmpty) {
                    if (auth.currentUser?.uid != uid) return Result.retry()
                    return if (StackTelemetry.remoteDeletionFinished(app, uid)) Result.success() else Result.retry()
                }
                if (auth.currentUser?.uid != uid || isStopped ||
                    !StackTelemetry.remoteDeletionPending(app, uid)) return Result.retry()
                val batch = FirebaseFirestore.getInstance().batch()
                snapshot.documents.forEach { document -> batch.delete(document.reference) }
                Tasks.await(batch.commit(), 25, TimeUnit.SECONDS)
            }
            return Result.retry()
        } catch (error: Exception) {
            Log.w("StackTelemetryDelete", "Exclusao remota adiada", error)
            return Result.retry()
        }
    }
}
