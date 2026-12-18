package com.diegoluan.stackfactory.privacy

import android.content.Context
import android.content.pm.ApplicationInfo

internal object AudienceStore {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
            "stackfactory_test_audience" else "stackfactory_audience", Context.MODE_PRIVATE
    )

    fun read(context: Context): AudienceBand = runCatching {
        AudienceBand.valueOf(prefs(context).getString("band", AudienceBand.UNSET.name)!!)
    }.getOrDefault(AudienceBand.UNSET)

    // Only the band is saved on-device. The exact date is never persisted or transmitted.
    fun save(context: Context, band: AudienceBand): Boolean =
        prefs(context).edit().putString("band", band.name).commit()

    fun permitsOptionalRemote(context: Context) = AudiencePolicy.optionalRemoteAllowed(read(context))
}
