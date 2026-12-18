package com.diegoluan.stackfactory.auth

import android.util.Patterns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegoluan.stackfactory.R
import com.diegoluan.stackfactory.AppVersionLabel
import com.diegoluan.stackfactory.account.PrivacyCenterButton
import kotlinx.coroutines.delay

/** Splash Compose após splash do sistema; sem alterar o AndroidManifest. */
@Composable
fun StackAuthGate(controller: StackAuthController, content: @Composable () -> Unit) {
    var splash by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(1250)
        splash = false
    }
    when {
        splash -> StackFactorySplash()
        !controller.hasAccount -> StackLoginScreen(controller)
        else -> content()
    }
}

@Composable
private fun StackFactorySplash() {
    Box(Modifier.fillMaxSize().background(Color(0xFF081019)).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painter = painterResource(R.drawable.stackfactory_arte_abertura),
                contentDescription = null,
                modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth().heightIn(max = 280.dp),
                contentScale = ContentScale.Fit
            )
            Text("STACK FACTORY", color = Color.White, fontWeight = FontWeight.Black,
                fontSize = 26.sp, letterSpacing = 2.sp, textAlign = TextAlign.Center)
            Text("Precisão e estratégia", color = Color(0xFF74D7E4),
                fontSize = 14.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun StackLoginScreen(controller: StackAuthController) {
    StackLoginContent(
        busy = controller.busy, error = controller.error, collision = controller.accountCollision,
        notice = controller.notice, legacyGuest = controller.user?.isAnonymous == true,
        onGoogle = controller::signInWithGoogle,
        onExisting = controller::enterExistingGoogleAccount,
        onCancelCollision = controller::dismissCollision,
        onEmail = controller::signInWithEmail,
        onRegister = controller::registerWithEmail,
        onReset = controller::resetPassword
    )
}

private enum class EmailMode { LOGIN, REGISTER, RESET }

/** Same composable in the app and isolated UI tests. No offline or guest entry point. */
@Composable
internal fun StackLoginContent(
    busy: Boolean, error: String?, collision: Boolean,
    onGoogle: () -> Unit = {},
    onExisting: () -> Unit = {}, onCancelCollision: () -> Unit = {},
    onEmail: (String, String) -> Unit = { _, _ -> },
    onRegister: (String, String) -> Unit = { _, _ -> },
    onReset: (String) -> Unit = {},
    notice: String? = null, legacyGuest: Boolean = false
) {
    var emailMode by remember { mutableStateOf<EmailMode?>(null) }
    val cyan = Color(0xFF75E9FF)
    val muted = Color(0xFFB7C7DD)
    val available = !busy && !collision
    Box(Modifier.fillMaxSize().background(Color(0xFF080F20)).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppVersionLabel(Modifier.align(Alignment.Start))
            Image(painterResource(R.drawable.stackfactory_arte_abertura), null,
                Modifier.fillMaxWidth().height(172.dp).clip(RoundedCornerShape(18.dp)),
                contentScale = ContentScale.Fit)
            Text("STACK FACTORY", color = cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 2.sp)
            Text("Precisão em cada bloco", color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = 26.sp, textAlign = TextAlign.Center)
            Text(if (legacyGuest) "Vincule seu perfil anterior a uma conta para preservar o UID."
                else "Entre ou crie sua conta para começar a jogar.", color = muted,
                fontSize = 14.sp, textAlign = TextAlign.Center)
            Column(Modifier.fillMaxWidth().background(Color(0xFF132139), RoundedCornerShape(20.dp))
                .border(1.dp, Color(0xFF304560), RoundedCornerShape(20.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onGoogle, enabled = available,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_google"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1F1F1F),
                        disabledContainerColor = Color(0xFFB7C0CA), disabledContentColor = Color(0xFF52575D))) {
                    Image(painterResource(R.drawable.sf_google_g), contentDescription = null,
                        modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Continuar com Google", fontWeight = FontWeight.Medium)
                }
                OutlinedButton(onClick = { emailMode = EmailMode.LOGIN }, enabled = available,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_email")) {
                    Text("Entrar com e-mail", color = Color.White)
                }
                Button(onClick = { emailMode = EmailMode.REGISTER }, enabled = available,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_register"),
                    colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = Color(0xFF0B182B))) {
                    Text("Criar conta com e-mail", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = { emailMode = EmailMode.RESET }, enabled = available,
                    modifier = Modifier.fillMaxWidth().testTag("sf_login_reset")) {
                    Text("Esqueci minha senha", color = muted)
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).testTag("sf_login_busy"), color = cyan)
                error?.let { Text(it, color = Color(0xFFFFC5A3), fontSize = 13.sp, modifier = Modifier.testTag("sf_login_error")) }
                notice?.let { Text(it, color = cyan, fontSize = 13.sp, modifier = Modifier.testTag("sf_login_notice")) }
                if (collision) {
                    Text("Escolha como continuar. Não combinamos perfis automaticamente.", color = muted, fontSize = 13.sp)
                    Button(onClick = onExisting, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sf_login_existing")) { Text("Entrar na conta existente") }
                    OutlinedButton(onClick = onCancelCollision, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sf_login_cancel_collision")) { Text("Cancelar e voltar ao login", color = Color.White) }
                }
            }
            PrivacyCenterButton()
        }
    }
    emailMode?.let { mode ->
        EmailAccountDialog(mode, onDismiss = { emailMode = null }, onSubmit = { email, password ->
            emailMode = null
            when (mode) {
                EmailMode.LOGIN -> onEmail(email, password)
                EmailMode.REGISTER -> onRegister(email, password)
                EmailMode.RESET -> onReset(email)
            }
        })
    }
}

/** Credentials are held only in transient Compose state, never saved state or preferences. */
@Composable
private fun EmailAccountDialog(mode: EmailMode, onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val validEmail = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val valid = validEmail && when (mode) {
        EmailMode.LOGIN -> password.isNotEmpty()
        EmailMode.REGISTER -> password.length >= 8 && password == confirmation
        EmailMode.RESET -> true
    }
    fun dismiss() {
        email = ""
        password = ""
        confirmation = ""
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text(when (mode) {
            EmailMode.LOGIN -> "Entrar com e-mail"
            EmailMode.REGISTER -> "Criar conta"
            EmailMode.RESET -> "Recuperar senha"
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mode == EmailMode.REGISTER) Text("Use um e-mail válido e uma senha com pelo menos 8 caracteres.")
                OutlinedTextField(value = email, onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth().testTag("sf_email_input"),
                    label = { Text("E-mail") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                if (mode != EmailMode.RESET) OutlinedTextField(value = password, onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().testTag("sf_password_input"),
                    label = { Text("Senha") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (mode == EmailMode.REGISTER) OutlinedTextField(value = confirmation, onValueChange = { confirmation = it },
                    modifier = Modifier.fillMaxWidth().testTag("sf_confirm_password_input"),
                    label = { Text("Confirmar senha") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = {
            TextButton(enabled = valid, modifier = Modifier.testTag("sf_email_submit"),
                onClick = {
                    val enteredEmail = email.trim()
                    val enteredPassword = password
                    email = ""
                    password = ""
                    confirmation = ""
                    onSubmit(enteredEmail, enteredPassword)
                }) { Text(when (mode) {
                    EmailMode.LOGIN -> "Entrar"
                    EmailMode.REGISTER -> "Cadastrar"
                    EmailMode.RESET -> "Enviar"
                }) }
        },
        dismissButton = { TextButton(onClick = { dismiss() }) { Text("Cancelar") } }
    )
}

/** Confirmation reused by the actual menu and the isolated UI regression. */
@Composable
internal fun AccountSignOutDialog(guest: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Sair da conta?") },
        text = { Text(if (guest) "Sem vínculo com Google, talvez não seja possível recuperar o perfil visitante. O progresso local permanece no aparelho."
            else "Você poderá entrar novamente com seu método de login. O progresso local permanece no aparelho.") },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("sf_logout_confirm")) { Text("Sair", color = Color(0xFFFFC48D)) } },
        dismissButton = { Column(horizontalAlignment = Alignment.End) {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("sf_logout_cancel")) { Text("Cancelar", color = Color(0xFF75E9FF)) }
            TextButton(onClick = onDelete, modifier = Modifier.testTag("sf_logout_delete")) { Text("Excluir conta", color = Color(0xFFFFBDBD)) }
        } }, containerColor = Color(0xFF132139), titleContentColor = Color.White, textContentColor = Color(0xFFDAE4F2))
}
