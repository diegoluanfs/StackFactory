package com.diegoluan.stackfactory.ads

import android.content.Context
import com.diegoluan.stackfactory.R

/**
 * Uniform release hold, not a reviewer or age bypass. No ad requests until
 * the actual audience, SDKs and applicable data restrictions are validated.
 * This gate does not certify that dependency startup collects no data.
 */
internal object AdReleasePolicy {
    fun approved(context: Context): Boolean =
        context.resources.getBoolean(R.bool.sf_ads_compliance_approved)

    fun canLoad(approved: Boolean, consentConfirmed: Boolean, sdkAllowsAds: Boolean): Boolean =
        approved && consentConfirmed && sdkAllowsAds
}
