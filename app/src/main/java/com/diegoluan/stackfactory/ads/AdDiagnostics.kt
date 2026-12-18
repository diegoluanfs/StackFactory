package com.diegoluan.stackfactory.ads

import android.content.Context
import android.util.Log
import com.google.android.gms.ads.AdValue
import com.diegoluan.stackfactory.telemetry.StackTelemetry

/** Local diagnostics; opt-in adults can also measure delivery, without duplicate ad revenue events. */
internal object AdDiagnostics {
    fun event(format: String, action: String, details: String = "", context: Context? = null) {
        Log.d("StackFactoryAds", "$format | $action $details")
        if (context != null && AdReleasePolicy.approved(context)) {
            StackTelemetry.adStatus(context, format, action, AdReleasePolicy.isDemo(context))
        }
    }

    fun paid(format: String, value: AdValue, demo: Boolean = false) {
        if (demo) { event(format, "demo_paid_ignored"); return }
        Log.d("StackFactoryAds",
            "$format | paid | micros=${value.valueMicros} currency=${value.currencyCode} precision=${value.precisionType}")
        // AdMob/GA4 linked SDK owns ad_impression revenue. Do not log it a second time.
    }
}
