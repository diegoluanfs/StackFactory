package com.diegoluan.lumis

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

/** Shared SDK. Uses the existing Firebase Auth instance; does not create a second identity. */
class LumisClient(private val auth: FirebaseAuth, private val app: String, firebaseApp: FirebaseApp = FirebaseApp.getInstance()) {
    init { require(app == "stackfactory" || app == "cozypaws") }
    private val functions = FirebaseFunctions.getInstance(firebaseApp, "us-central1")
    val uid: String? get() = auth.currentUser?.takeUnless { it.isAnonymous }?.uid
    suspend fun signIn(activity: Activity, webClientId: String): Map<String, Any?> {
        // An anonymous legacy profile may own data. Do not silently switch its UID.
        val old = auth.currentUser
        check(old == null || !old.isAnonymous) { "Anonymous account migration requires review" }
        if (old != null) return join()
        val option = GetGoogleIdOption.Builder().setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(false).setAutoSelectEnabled(false).build()
        val result = CredentialManager.create(activity).getCredential(activity,
            GetCredentialRequest.Builder().addCredentialOption(option).build()).credential
        require(result is CustomCredential && result.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
        val credential = GoogleAuthProvider.getCredential(GoogleIdTokenCredential.createFrom(result.data).idToken, null)
        auth.signInWithCredential(credential).await()
        return join()
    }
    suspend fun signOut(activity: Activity) {
        auth.signOut()
        runCatching { CredentialManager.create(activity).clearCredentialState(ClearCredentialStateRequest()) }
    }
    suspend fun join(expectedUid: String = requireNotNull(uid)) = call("lumisJoin", emptyMap(), expectedUid)
    suspend fun equip(revision: Long, avatarId: String, displayName: String) =
        call("lumisEquip", mapOf("revision" to revision, "avatarId" to avatarId, "displayName" to displayName))
    suspend fun verifyPurchase(sku: String, token: String, expectedUid: String) =
        call("lumisVerifyPurchase", mapOf("sku" to sku, "token" to token), expectedUid)
    suspend fun requestDeletion(scope: String) = call("lumisRequestDeletion", mapOf("scope" to scope))
    fun obfuscatedAccountId(expectedUid: String = requireNotNull(uid)): String {
        check(uid == expectedUid) { "Account changed" }
        return MessageDigest.getInstance("SHA-256").digest(expectedUid.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private suspend fun call(name: String, data: Map<String, Any?>, expectedUid: String = requireNotNull(uid)): Map<String, Any?> {
        val before = requireNotNull(uid) { "Sign in first" }
        check(before == expectedUid) { "Account changed before request" }
        val callable = functions.getHttpsCallable(name)
        val reference = if (name == "lumisJoin") callable.withTimeout(10L, java.util.concurrent.TimeUnit.SECONDS) else callable
        check(uid == expectedUid) { "Account changed before request" }
        val result = reference.call(data + ("app" to app)).await().data
        check(uid == before) { "Account changed during request" }
        @Suppress("UNCHECKED_CAST")
        return result as? Map<String, Any?> ?: error("Invalid server response")
    }
}
