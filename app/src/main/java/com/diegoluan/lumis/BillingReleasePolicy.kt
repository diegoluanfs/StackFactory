package com.diegoluan.lumis

import android.content.Context
import android.content.pm.ApplicationInfo
import com.diegoluan.stackfactory.R

/** Uniform release hold. No account-specific bypass or runtime toggle. */
internal object BillingReleasePolicy {
    fun approved(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0 &&
            context.resources.getBoolean(R.bool.sf_billing_compliance_approved)
}
