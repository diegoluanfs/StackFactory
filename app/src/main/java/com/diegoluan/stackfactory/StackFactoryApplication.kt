package com.diegoluan.stackfactory

import android.app.Application
import com.diegoluan.stackfactory.telemetry.StackTelemetry

/** Reconcile persisted SDK preferences before MainActivity starts optional services. */
class StackFactoryApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        StackTelemetry.applyStartupPrivacy(this)
    }
}
