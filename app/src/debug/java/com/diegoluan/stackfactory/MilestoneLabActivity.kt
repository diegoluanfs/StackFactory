package com.diegoluan.stackfactory

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.diegoluan.stackfactory.ads.AdReleasePolicy
import com.diegoluan.stackfactory.game.MilestoneLabObservation
import com.diegoluan.stackfactory.integration.DebugIntegrationMode
import com.google.android.gms.ads.AdRequest
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth

/** Non-exported, instrumentation-only host. Never bypasses the release account gate. */
class MilestoneLabActivity : MainActivity() {
    @Suppress("DEPRECATION")
    override fun isIsolatedGameplayLab(): Boolean {
        if (!MilestoneLabObservation.enabled || Build.HARDWARE !in setOf("ranchu", "goldfish")) return false
        if (DebugIntegrationMode.firebase(this) || DebugIntegrationMode.telemetry(this)) return false
        if (FirebaseApp.getApps(this).isNotEmpty() &&
            runCatching { FirebaseAuth.getInstance().currentUser != null }.getOrDefault(true)) return false
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val online = cm.allNetworks.any {
            cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }
        return when (AdReleasePolicy.mode(this)) {
            AdReleasePolicy.Mode.OFF -> !online
            AdReleasePolicy.Mode.DEMO -> AdRequest.Builder().build().isTestDevice(this)
            AdReleasePolicy.Mode.PRODUCTION -> false
        }
    }
}
