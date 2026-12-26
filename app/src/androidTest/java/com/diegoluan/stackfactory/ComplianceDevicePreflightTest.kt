package com.diegoluan.stackfactory

import android.app.KeyguardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.telemetry.StackTelemetry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Verify isolation before the selected local regression, not Firebase production. */
@RunWith(AndroidJUnit4::class)
class ComplianceDevicePreflightTest {
    @Test
    fun dedicatedEmulatorIsAwakeAndUnlocked() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("Wake the dedicated emulator before running UI tests",
            context.getSystemService(PowerManager::class.java)?.isInteractive == true)
        assertTrue("Unlock the dedicated emulator before running UI tests",
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false)
    }

    @Test
    @Suppress("DEPRECATION")
    fun demoDebugPackageHasNoAdvertisingIdPermission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getPackageInfo(
            context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS
        )
        val permissions = info.requestedPermissions.orEmpty()
        assertFalse("Debug ads must not have AAID permission",
            "com.google.android.gms.permission.AD_ID" in permissions)
        assertFalse("Debug ads must not have AdServices AAID permission",
            "android.permission.ACCESS_ADSERVICES_AD_ID" in permissions)
    }

    @Test
    fun defaultDebugTelemetryRejectsNewOptIn() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = StackTelemetry.hasStoredOptIn(context)
        assertFalse(StackTelemetry.isCollectionApproved(context))
        StackTelemetry.setEnabled(context, true)
        assertFalse(StackTelemetry.isEnabled(context))
        assertEquals(previous, StackTelemetry.hasStoredOptIn(context))
    }

    @Test
    @Suppress("DEPRECATION")
    fun disposableOfflineDeviceHasNoActiveFirebaseAccount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        assertFalse("Network capability available; disconnect dedicated emulator",
            cm.allNetworks.any {
                cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            })
        if (FirebaseApp.getApps(context).isNotEmpty()) {
            assertNull("An authenticated account exists; do not use personal data",
                FirebaseAuth.getInstance().currentUser)
        }
    }
}
