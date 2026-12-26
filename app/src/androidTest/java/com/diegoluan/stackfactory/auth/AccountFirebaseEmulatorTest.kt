package com.diegoluan.stackfactory.auth

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.diegoluan.stackfactory.lumis.LumisRepository
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.MedalTier
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Real Firebase SDK against a named, demo-only local Auth emulator; never real OAuth or App Check. */
@RunWith(AndroidJUnit4::class)
class AccountFirebaseEmulatorTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private fun <T> wait(task: com.google.android.gms.tasks.Task<T>): T = Tasks.await(task, 25, TimeUnit.SECONDS)
    private fun mockGoogle(subject: String) = GoogleAuthProvider.getCredential(JSONObject()
        .put("sub", subject).put("email", "$subject@example.invalid").put("email_verified", true).toString(), null)
    @Suppress("DEPRECATION")
    private fun isolated(block: (FirebaseAuth) -> Unit) {
        val context = inst.targetContext
        check(InstrumentationRegistry.getArguments().getString("sfLocalAuth") == "demo-only") { "Use the isolated lab runner" }
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        check(cm.allNetworks.none { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }) { "Dedicated offline emulator required" }
        check(FirebaseAuth.getInstance().currentUser == null) { "Default Firebase account must be signed out" }
        val app = FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
            .setProjectId("demo-stackfactory-account").setApplicationId("1:1234567890:android:1234567890abcdef")
            .setApiKey("fake-api-key").build(), "sf-account-test-${UUID.randomUUID()}")
        val auth = FirebaseAuth.getInstance(app)
        try {
            auth.useEmulator("127.0.0.1", 19099)
            check(auth.currentUser == null)
            block(auth)
            check(FirebaseAuth.getInstance().currentUser == null) { "Default account changed" }
        } finally { auth.signOut(); app.delete() }
    }
    @Test fun googleRegistrationLoginLogoutAndDistinctAccount() = isolated { auth ->
        val name = "sf_auth_wallet_${UUID.randomUUID()}.db"
        val context = inst.targetContext
        val day = "2026-12-07"
        try {
            LumisRepository(context, name).use { wallet ->
                val before = wallet.awardForProgress(CheckInState(100, MedalTier.GOLD, 1, 1,
                    List(7) { MedalTier.NONE }, 0, 0, 0, day))
                assertEquals(30L, before.balanceUnits)
                val first = "sf-${UUID.randomUUID()}"
                val a = wait(StackAuthSession.authenticate(auth, mockGoogle(first)))
                assertEquals(true, a.additionalUserInfo?.isNewUser)
                val uid = requireNotNull(a.user).uid
                assertFalse(requireNotNull(auth.currentUser).isAnonymous)
                StackAuthSession.logout(auth); assertNull(auth.currentUser)
                val again = wait(StackAuthSession.authenticate(auth, mockGoogle(first)))
                assertEquals(false, again.additionalUserInfo?.isNewUser)
                assertEquals(uid, again.user?.uid)
                StackAuthSession.logout(auth); assertNull(auth.currentUser)
                val other = wait(StackAuthSession.authenticate(auth, mockGoogle("sf-${UUID.randomUUID()}")))
                assertNotEquals(uid, other.user?.uid)
                // This is deliberately a DEVICE-local wallet: account changes neither transfer nor erase it.
                assertEquals(before, wallet.snapshot(day))
            }
        } finally { context.deleteDatabase(name) }
    }
    @Test fun visitorLinkKeepsUidAndReloginRestoresIt() = isolated { auth ->
        val guest = requireNotNull(wait(auth.signInAnonymously()).user)
        assertTrue(guest.isAnonymous)
        val uid = guest.uid
        val subject = "sf-${UUID.randomUUID()}"
        val linked = requireNotNull(wait(StackAuthSession.authenticate(auth, mockGoogle(subject))).user)
        assertEquals(uid, linked.uid); assertFalse(linked.isAnonymous)
        StackAuthSession.logout(auth); assertNull(auth.currentUser)
        assertEquals(uid, wait(StackAuthSession.authenticate(auth, mockGoogle(subject))).user?.uid)
    }
    @Test fun collisionDoesNotReplaceGuestUntilExplicitDecision() = isolated { auth ->
        val subject = "sf-${UUID.randomUUID()}"
        val original = requireNotNull(wait(StackAuthSession.authenticate(auth, mockGoogle(subject))).user).uid
        StackAuthSession.logout(auth)
        val guest = requireNotNull(wait(auth.signInAnonymously()).user).uid
        assertNotEquals(original, guest)
        try {
            wait(StackAuthSession.authenticate(auth, mockGoogle(subject)))
            fail("Linking an already-owned identity must fail")
        } catch (e: ExecutionException) {
            assertTrue("Expected Firebase auth rejection", e.cause is com.google.firebase.auth.FirebaseAuthException)
        }
        assertEquals(guest, auth.currentUser?.uid); assertEquals(true, auth.currentUser?.isAnonymous)
        assertEquals(original, wait(StackAuthSession.enterExisting(auth, mockGoogle(subject))).user?.uid)
        StackAuthSession.logout(auth); assertNull(auth.currentUser)
    }
    @Test fun registeredEmailCanReloginAndGuestCannotPlay() = isolated { auth ->
        assertFalse(StackAuthSession.canPlay(auth.currentUser))
        val email = "sf-${UUID.randomUUID()}@example.invalid"
        val password = "synthetic-password-123"
        val registered = requireNotNull(wait(StackAuthSession.registerEmail(auth, email, password)).user)
        assertTrue(StackAuthSession.canPlay(registered))
        val uid = registered.uid
        auth.signOut()
        assertFalse(StackAuthSession.canPlay(auth.currentUser))
        assertEquals(uid, wait(auth.signInWithEmailAndPassword(email, password)).user?.uid)
        auth.signOut()
        val legacy = requireNotNull(wait(auth.signInAnonymously()).user)
        assertFalse(StackAuthSession.canPlay(legacy))
        val legacyUid = legacy.uid
        val linked = requireNotNull(wait(StackAuthSession.registerEmail(auth, "sf-${UUID.randomUUID()}@example.invalid", password)).user)
        assertEquals(legacyUid, linked.uid)
        assertTrue(StackAuthSession.canPlay(linked))
    }

    @Test fun duplicateEmailDoesNotReplaceExistingAccount() = isolated { auth ->
        val email = "sf-${UUID.randomUUID()}@example.invalid"
        val password = "synthetic-password-123"
        val uid = requireNotNull(wait(StackAuthSession.registerEmail(auth, email, password)).user).uid
        auth.signOut()
        try {
            wait(StackAuthSession.registerEmail(auth, email, password))
            fail("Duplicate registration must not sign in automatically")
        } catch (failure: ExecutionException) {
            assertTrue(failure.cause is com.google.firebase.auth.FirebaseAuthException)
        }
        assertNull(auth.currentUser)
        assertEquals(uid, wait(auth.signInWithEmailAndPassword(email, password)).user?.uid)
    }

    @Test fun passwordResetChangesPasswordAndPreservesUid() = isolated { auth ->
        val email = "sf-${UUID.randomUUID()}@example.invalid"
        val oldPassword = "synthetic-old-123!"
        val newPassword = "synthetic-new-456!"
        val uid = requireNotNull(wait(StackAuthSession.registerEmail(auth, email, oldPassword)).user).uid
        auth.signOut()
        wait(StackAuthSession.requestPasswordReset(auth, " $email "))
        assertNull(auth.currentUser)
        // Demo-only emulator endpoint: never retrieves or prints live reset links.
        val connection = URL("http://127.0.0.1:19099/emulator/v1/projects/demo-stackfactory-account/oobCodes")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        val codes = try {
            assertEquals(200, connection.responseCode)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONArray("oobCodes")
        } finally { connection.disconnect() }
        val resetCodes = (0 until codes.length()).map { codes.getJSONObject(it) }
            .filter { it.optString("email") == email && it.optString("requestType") == "PASSWORD_RESET" }
        assertEquals("Expected one reset action for the synthetic user", 1, resetCodes.size)
        val code = resetCodes.single().getString("oobCode")
        assertEquals(email, wait(auth.verifyPasswordResetCode(code)))
        wait(auth.confirmPasswordReset(code, newPassword))
        try {
            wait(auth.signInWithEmailAndPassword(email, oldPassword))
            fail("Previous password must not authenticate")
        } catch (failure: ExecutionException) {
            assertTrue(failure.cause is com.google.firebase.auth.FirebaseAuthException)
        }
        assertNull(auth.currentUser)
        assertEquals(uid, wait(auth.signInWithEmailAndPassword(email, newPassword)).user?.uid)
    }

}
