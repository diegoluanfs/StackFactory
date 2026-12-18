package com.diegoluan.stackfactory

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.google.firebase.auth.FirebaseAuth

/** Non-exported debug-only host for existing offline benchmark instrumentation. */
class GameplayLabActivity : MainActivity() {
    @Suppress("DEPRECATION")
    override fun isIsolatedGameplayLab(): Boolean {
        if (Build.HARDWARE !in setOf("ranchu", "goldfish")) return false
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }) return false
        return runCatching { FirebaseAuth.getInstance().currentUser == null }.getOrDefault(false)
    }
}
