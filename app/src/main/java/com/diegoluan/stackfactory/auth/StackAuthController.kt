package com.diegoluan.stackfactory.auth

import android.util.Patterns
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.lifecycleScope
import com.diegoluan.stackfactory.R
import com.diegoluan.stackfactory.telemetry.StackTelemetry
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

/**
 * Login Firebase independente do Play Games e do consentimento de Analytics.
 * Se já houver UID anônimo, o Google é vinculado ao MESMO UID.
 * Colisão entre contas não faz merge automático de medalhas ou Lumis.
 */
class StackAuthController(private val activity: ComponentActivity) {
    private val credentialManager by lazy { CredentialManager.create(activity) }
    private val auth: FirebaseAuth? = try {
        if (FirebaseApp.getApps(activity).isNotEmpty()) FirebaseAuth.getInstance() else null
    } catch (error: Exception) {
        Log.w("StackAuth", "Firebase unavailable; authentication required type=${error.javaClass.simpleName}")
        null
    }
    private val firebaseReady = auth != null
    private val debuggable = (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    private var lastDiagnostic by mutableStateOf<String?>(null)
    val diagnosticCode: String? get() = if (debuggable) lastDiagnostic else null

    var user: FirebaseUser? by mutableStateOf(auth?.currentUser)
        private set
    var hasAccount by mutableStateOf(StackAuthSession.canPlay(auth?.currentUser))
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var accountCollision by mutableStateOf(false)
        private set
    private var pendingExistingCredential: AuthCredential? = null

    private var closed = false
    private val authStateListener = FirebaseAuth.AuthStateListener { current -> publishUser(current.currentUser) }

    private fun publishUser(current: FirebaseUser?) {
        user = current
        hasAccount = StackAuthSession.canPlay(current)
    }

    init {
        if (!firebaseReady) {
            error = "Serviço de conta indisponível nesta instalação. Atualize o aplicativo e tente novamente."
            diagnostic(AuthOperation.LOGIN, "ERROR_FIREBASE_NOT_CONFIGURED")
        }
        auth?.addAuthStateListener(authStateListener)
    }

    fun close() {
        closed = true
        pendingExistingCredential = null
        auth?.removeAuthStateListener(authStateListener)
    }

    fun showLogin() = clearFeedback()

    fun clearFeedback() {
        if (busy || accountCollision) return
        error = null
        notice = null
        lastDiagnostic = null
    }

    // Optional analytics cleanup must not prevent Firebase authentication.
    private fun prepareIdentityChange() {
        runCatching { StackTelemetry.prepareForAccountChange(activity) }
            .onFailure { Log.w("StackAuth", "account_change_cleanup_failed type=${it.javaClass.simpleName}") }
    }

    private fun failureCode(failure: Throwable?): String = when (failure) {
        is FirebaseNetworkException -> "ERROR_NETWORK_REQUEST_FAILED"
        is FirebaseTooManyRequestsException -> "ERROR_TOO_MANY_REQUESTS"
        is FirebaseAuthWeakPasswordException -> "ERROR_WEAK_PASSWORD"
        is FirebaseAuthException -> AuthFailurePolicy.safeCode(failure.errorCode)
        else -> "ERROR_UNKNOWN"
    }

    private fun diagnostic(operation: AuthOperation, value: String) {
        val code = AuthFailurePolicy.safeCode(value)
        lastDiagnostic = code
        // Do not log the exception message, email, password, token or UID.
        Log.w("StackAuth", "auth_failure operation=${operation.name} code=$code")
    }

    private fun reportAuthFailure(operation: AuthOperation, failure: Throwable?) {
        val code = failureCode(failure)
        diagnostic(operation, code)
        showError(AuthFailurePolicy.message(operation, code))
    }

    private fun reportLocalFailure(operation: AuthOperation, code: String, message: String) {
        diagnostic(operation, code)
        showError(message)
    }

    fun signInWithGoogle() {
        val service = auth ?: return reportLocalFailure(AuthOperation.GOOGLE, "ERROR_FIREBASE_NOT_CONFIGURED", "Serviço de conta indisponível nesta instalação.")
        if (busy || hasAccount) return
        notice = null
        accountCollision = false
        pendingExistingCredential = null
        error = null
        lastDiagnostic = null
        val clientId = activity.resources.getIdentifier(
            "default_web_client_id", "string", activity.packageName
        )
        if (clientId == 0) return reportLocalFailure(AuthOperation.GOOGLE, "ERROR_MISSING_OAUTH_CLIENT",
            "Não foi possível configurar o acesso com Google nesta instalação.")
        busy = true
        activity.lifecycleScope.launch {
            try {
                // Fluxo dedicado ao clique no botao "Continuar com Google".
                // Ao contrario do bottom sheet, permite escolher/reativar contas
                // e e recomendado quando a acao foi solicitada pelo jogador.
                val option = GetSignInWithGoogleOption.Builder(
                    activity.getString(clientId)
                ).build()
                val response = credentialManager.getCredential(
                    context = activity,
                    request = GetCredentialRequest.Builder()
                        .addCredentialOption(option).build()
                )
                val selected = response.credential
                if (selected !is CustomCredential ||
                    selected.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    busy = false
                    return@launch reportLocalFailure(AuthOperation.GOOGLE, "ERROR_INVALID_GOOGLE_CREDENTIAL", "O Google não retornou uma credencial válida.")
                }
                val idToken = GoogleIdTokenCredential.createFrom(selected.data).idToken
                val googleCredential = GoogleAuthProvider.getCredential(idToken, null)
                if (service.currentUser == null) prepareIdentityChange()
                val result = StackAuthSession.authenticate(service, googleCredential)
                result.addOnCompleteListener { task ->
                    if (closed) return@addOnCompleteListener
                    busy = false
                    if (task.isSuccessful) {
                        Log.i("StackAuth", "auth_success operation=GOOGLE")
                        publishUser(task.result?.user)
                        error = null
                    } else if (service.currentUser?.isAnonymous == true &&
                        task.exception is FirebaseAuthUserCollisionException
                    ) {
                        // O visitante NÃO é substituído silenciosamente pela conta existente.
                        pendingExistingCredential = googleCredential
                        accountCollision = true
                        error = "Esta conta Google já possui um perfil. Os dados do visitante não serão combinados automaticamente."
                    } else {
                        reportAuthFailure(AuthOperation.GOOGLE, task.exception)
                    }
                }
            } catch (cancelled: GetCredentialCancellationException) {
                busy = false
            } catch (noAccount: NoCredentialException) {
                busy = false
                diagnostic(AuthOperation.GOOGLE, "ERROR_NO_GOOGLE_CREDENTIAL")
                showError(
                    "Nenhuma conta Google disponivel. No emulador, use uma imagem " +
                        "Google Play e adicione uma conta em Configuracoes > Contas. " +
                        "Depois tente novamente."
                )
            } catch (error: GetCredentialException) {
                busy = false
                diagnostic(AuthOperation.GOOGLE, "ERROR_GOOGLE_CREDENTIAL_MANAGER")
                showError("Nao foi possivel abrir o Google. Confira Play Services, internet e OAuth no Firebase.")
            } catch (error: GoogleIdTokenParsingException) {
                busy = false
                reportLocalFailure(AuthOperation.GOOGLE, "ERROR_INVALID_GOOGLE_CREDENTIAL", "A credencial Google recebida é inválida.")
            } catch (error: Exception) {
                busy = false
                reportAuthFailure(AuthOperation.GOOGLE, error)
            }
        }
    }

    private fun validEmail(email: String) = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()

    private fun beginEmailOperation(operation: AuthOperation): FirebaseAuth? {
        val service = auth ?: run {
            diagnostic(operation, "ERROR_FIREBASE_NOT_CONFIGURED")
            showError("Serviço de conta indisponível. Confira a configuração do Firebase nesta instalação.")
            return null
        }
        if (busy || hasAccount || accountCollision) return null
        error = null
        notice = null
        pendingExistingCredential = null
        lastDiagnostic = null
        return service
    }

    /** Existing account login never creates a new account. */
    fun signInWithEmail(email: String, password: String) {
        val service = beginEmailOperation(AuthOperation.LOGIN) ?: return
        if (!validEmail(email) || password.isEmpty()) return showError("Informe e-mail válido e senha.")
        val address = email.trim()
        if (service.currentUser?.isAnonymous == true) {
            pendingExistingCredential = EmailAuthProvider.getCredential(address, password)
            accountCollision = true
            error = "Entrar em outra conta não combina os dados do perfil visitante. Para preservar o UID, vincule uma nova conta."
            return
        }
        busy = true
        try {
            prepareIdentityChange()
            service.signInWithEmailAndPassword(address, password).addOnCompleteListener { task ->
                if (closed) return@addOnCompleteListener
                busy = false
                if (task.isSuccessful) {
                    Log.i("StackAuth", "auth_success operation=LOGIN")
                    publishUser(task.result?.user)
                } else reportAuthFailure(AuthOperation.LOGIN, task.exception)
            }
        } catch (failure: Exception) {
            busy = false
            reportAuthFailure(AuthOperation.LOGIN, failure)
        }
    }

    fun registerWithEmail(email: String, password: String) {
        val service = beginEmailOperation(AuthOperation.REGISTER) ?: return
        if (!validEmail(email) || password.length < 8) return showError("Informe e-mail válido e senha com pelo menos 8 caracteres.")
        val address = email.trim()
        busy = true
        try {
            val credential = EmailAuthProvider.getCredential(address, password)
            if (service.currentUser == null) prepareIdentityChange()
            StackAuthSession.registerEmail(service, address, password).addOnCompleteListener { task ->
                if (closed) return@addOnCompleteListener
                busy = false
                if (task.isSuccessful) {
                    Log.i("StackAuth", "auth_success operation=REGISTER")
                    publishUser(task.result?.user)
                } else if (service.currentUser?.isAnonymous == true &&
                    task.exception is FirebaseAuthUserCollisionException) {
                    diagnostic(AuthOperation.REGISTER, failureCode(task.exception))
                    pendingExistingCredential = credential
                    accountCollision = true
                    error = "Não foi possível vincular este e-mail. Você pode entrar na conta existente sem combinar perfis."
                } else {
                    reportAuthFailure(AuthOperation.REGISTER, task.exception)
                }
            }
        } catch (failure: Exception) {
            busy = false
            reportAuthFailure(AuthOperation.REGISTER, failure)
        }
    }

    fun resetPassword(email: String) {
        val service = beginEmailOperation(AuthOperation.RESET) ?: return
        if (!validEmail(email)) return reportLocalFailure(AuthOperation.RESET, "ERROR_INVALID_EMAIL", "Informe um e-mail válido.")
        busy = true
        Log.i("StackAuth", "auth_request_started operation=RESET")
        try {
            StackAuthSession.requestPasswordReset(service, email).addOnCompleteListener { task ->
                if (closed) return@addOnCompleteListener
                busy = false
                if (task.isSuccessful || failureCode(task.exception) == "ERROR_USER_NOT_FOUND") {
                    Log.i("StackAuth", "auth_request_accepted operation=RESET")
                    notice = "Solicitação recebida. Se houver uma conta elegível para este e-mail, você receberá um link para definir uma nova senha. Confira a caixa de entrada e o spam. Se utiliza Google, volte ao login e escolha Continuar com Google."
                } else {
                    reportAuthFailure(AuthOperation.RESET, task.exception)
                }
            }
        } catch (failure: Exception) {
            busy = false
            reportAuthFailure(AuthOperation.RESET, failure)
        }
    }

    /** Decisão explícita do usuário após colisão, sem merge automático de dados. */
    fun enterExistingGoogleAccount() {
        val service = auth ?: return
        val credential = pendingExistingCredential ?: return
        if (busy || !accountCollision) return
        busy = true
        // Nunca enviar telemetria pendente da conta antiga para o novo UID.
        try {
            prepareIdentityChange()
            StackAuthSession.enterExisting(service, credential).addOnCompleteListener { task ->
                if (closed) return@addOnCompleteListener
                busy = false
                if (task.isSuccessful) {
                    pendingExistingCredential = null
                    accountCollision = false
                    publishUser(task.result?.user)
                    error = null
                } else {
                    reportAuthFailure(AuthOperation.LOGIN, task.exception)
                }
            }
        } catch (failure: Exception) {
            busy = false
            reportAuthFailure(AuthOperation.LOGIN, failure)
        }
    }

    fun dismissCollision() {
        accountCollision = false
        pendingExistingCredential = null
        error = null
        lastDiagnostic = null
    }

    /** Sair não apaga o progresso do SQLite/SharedPreferences. */
    fun signOut() {
        prepareIdentityChange()
        auth?.let(StackAuthSession::logout)
        publishUser(null)
        notice = null
        pendingExistingCredential = null
        accountCollision = false
        error = null
        lastDiagnostic = null
        activity.lifecycleScope.launch {
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
        }
    }

    private fun showError(message: String) { error = message }
}

/** Shared identity operations. No embedded credentials or alternate endpoint in production. */
internal object StackAuthSession {
    fun canPlay(user: FirebaseUser?): Boolean = user?.isAnonymous == false
    fun registerEmail(auth: FirebaseAuth, email: String, password: String): com.google.android.gms.tasks.Task<com.google.firebase.auth.AuthResult> {
        val existing = auth.currentUser
        return if (existing?.isAnonymous == true) existing.linkWithCredential(EmailAuthProvider.getCredential(email, password))
        else auth.createUserWithEmailAndPassword(email, password)
    }
    fun authenticate(auth: FirebaseAuth, credential: AuthCredential): com.google.android.gms.tasks.Task<com.google.firebase.auth.AuthResult> {
        val existing = auth.currentUser
        return if (existing != null && existing.isAnonymous) existing.linkWithCredential(credential)
        else auth.signInWithCredential(credential)
    }
    fun enterExisting(auth: FirebaseAuth, credential: AuthCredential) = auth.signInWithCredential(credential)
    fun logout(auth: FirebaseAuth) = auth.signOut()

    /** Use the Firebase-managed action link; no custom redirect or session change. */
    fun requestPasswordReset(auth: FirebaseAuth, email: String): com.google.android.gms.tasks.Task<Void> {
        auth.setLanguageCode("pt-BR")
        return auth.sendPasswordResetEmail(email.trim())
    }
}
