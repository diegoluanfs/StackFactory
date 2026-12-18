package com.diegoluan.stackfactory.integration

import android.content.Context
import android.content.pm.ApplicationInfo

/** Only requested in a debuggable build; immutable for the process, never stored. */
internal object DebugIntegrationMode {
    const val EXTRA_ADS = "sf_test_ads"
    const val EXTRA_TELEMETRY = "sf_test_telemetry"
    const val EXTRA_FIREBASE = "sf_test_firebase"

    @Volatile private var selection: Triple<Boolean, Boolean, Boolean>? = null

    fun allowed(debuggable: Boolean, requested: Boolean) = debuggable && requested

    private fun debuggable(context: Context) =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    @Synchronized
    fun configure(context: Context, ads: Boolean, telemetry: Boolean, firebase: Boolean = false) {
        if (selection == null) {
            val debug = debuggable(context)
            selection = Triple(allowed(debug, ads), allowed(debug, telemetry), allowed(debug, firebase && !telemetry))
        }
    }

    fun ads(context: Context) = debuggable(context) && selection?.first == true
    fun telemetry(context: Context) = debuggable(context) && selection?.second == true
    fun firebase(context: Context) = debuggable(context) && selection?.third == true
}
