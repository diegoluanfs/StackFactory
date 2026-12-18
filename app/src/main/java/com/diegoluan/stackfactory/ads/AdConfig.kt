package com.diegoluan.stackfactory.ads

import android.content.Context

internal object AdConfig {
    enum class Format { BANNER, INTERSTITIAL, REWARDED }

    fun unit(mode: AdReleasePolicy.Mode, format: Format): String? = when (mode) {
        AdReleasePolicy.Mode.OFF -> null
        AdReleasePolicy.Mode.DEMO -> when (format) {
            Format.BANNER -> "ca-app-pub-3940256099942544/9214589741"
            Format.INTERSTITIAL -> "ca-app-pub-3940256099942544/1033173712"
            Format.REWARDED -> "ca-app-pub-3940256099942544/5224354917"
        }
        AdReleasePolicy.Mode.PRODUCTION -> when (format) {
            Format.BANNER -> "ca-app-pub-9294489692358309/1370783722"
            Format.INTERSTITIAL -> "ca-app-pub-9294489692358309/6431538717"
            Format.REWARDED -> "ca-app-pub-9294489692358309/6331035166"
        }
    }

    fun unit(context: Context, format: Format): String? = unit(AdReleasePolicy.mode(context), format)

    const val GAMES_BETWEEN_ADS = 3
}
