package com.diegoluan.stackfactory.ads

import android.content.Context
import android.content.pm.ApplicationInfo
import com.diegoluan.stackfactory.R
import com.diegoluan.stackfactory.integration.DebugIntegrationMode
import com.diegoluan.stackfactory.privacy.AudienceStore

/** Debug can request official demo units only. Release always requires approval and consent. */
internal object AdReleasePolicy {
    enum class Mode { OFF, DEMO, PRODUCTION }

    fun mode(debuggable: Boolean, testRequested: Boolean, releaseApproved: Boolean, adult: Boolean): Mode =
        if (debuggable) {
            if (testRequested) Mode.DEMO else Mode.OFF
        } else if (releaseApproved && adult) Mode.PRODUCTION else Mode.OFF

    fun mode(context: Context): Mode = mode(
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        DebugIntegrationMode.ads(context),
        context.resources.getBoolean(R.bool.sf_ads_compliance_approved),
        AudienceStore.permitsOptionalRemote(context)
    )

    fun approved(context: Context) = mode(context) != Mode.OFF
    fun isDemo(context: Context) = mode(context) == Mode.DEMO

    fun canLoad(approved: Boolean, consentConfirmed: Boolean, sdkAllowsAds: Boolean): Boolean =
        approved && consentConfirmed && sdkAllowsAds

    /** Permission in the release manifest is not permission to use the ID in every session. */
    fun advertisingIdAllowed(
        mode: Mode,
        adult: Boolean,
        consentConfirmed: Boolean,
        sdkAllowsAds: Boolean
    ): Boolean = mode == Mode.PRODUCTION && canLoad(adult, consentConfirmed, sdkAllowsAds)
}
