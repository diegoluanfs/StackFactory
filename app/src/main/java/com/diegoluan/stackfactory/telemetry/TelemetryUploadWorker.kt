package com.diegoluan.stackfactory.telemetry

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * Compatibility for already-scheduled jobs from earlier releases.
 * New analytics use GA4 directly, without UID-linked duplicate Firestore events.
 * Existing deletion requests are still handled by TelemetryDeleteWorker.
 */
class TelemetryUploadWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = Result.success()
}
