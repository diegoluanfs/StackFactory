package com.diegoluan.stackfactory.auth

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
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
        onReset = controller::resetPassword,
        onClearFeedback = controller::clearFeedback,
        diagnostic = controller.diagnosticCode
    )
}

private enum class EmailMode { LOGIN, REGISTER, RESET }

/** Real form is visible immediately; each mode has one primary submit and an explicit navigation link. */
@Composable
internal fun StackLoginContent(
    busy: Boolean, error: String?, collision: Boolean,
    onGoogle: () -> Unit = {},
    onExisting: () -> Unit = {}, onCancelCollision: () -> Unit = {},
    onEmail: (String, String) -> Unit = { _, _ -> },
    onRegister: (String, String) -> Unit = { _, _ -> },
    onReset: (String) -> Unit = {},
    notice: String? = null, legacyGuest: Boolean = false,
    onClearFeedback: () -> Unit = {}, diagnostic: String? = null,
    startInRegistration: Boolean = false
) {
    // Credentials remain only in transient memory. Never rememberSaveable or persist them.
    var emailMode by remember { mutableStateOf(if (startInRegistration) EmailMode.REGISTER else EmailMode.LOGIN) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmation by remember { mutableStateOf(false) }
    val cyan = Color(0xFF75E9FF)
    val muted = Color(0xFFB7C7DD)
    val mode = emailMode
    val focusManager = LocalFocusManager.current
    val scroll = rememberScrollState()
    LaunchedEffect(mode, collision) { scroll.scrollTo(0) }
    val available = !busy && !collision
    val validEmail = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val valid = validEmail && when (mode) {
        EmailMode.LOGIN -> password.isNotEmpty()
        EmailMode.REGISTER -> password.length >= 8 && password == confirmation
        EmailMode.RESET -> true
    }

    fun navigate(next: EmailMode) {
        if (!available) return
        focusManager.clearFocus()
        password = ""
        confirmation = ""
        showPassword = false
        showConfirmation = false
        emailMode = next
        onClearFeedback()
    }

    fun submit() {
        if (!valid || !available) return
        focusManager.clearFocus()
        val address = email.trim()
        when (mode) {
            EmailMode.LOGIN -> onEmail(address, password)
            EmailMode.REGISTER -> onRegister(address, password)
            EmailMode.RESET -> onReset(address)
        }
    }

    BackHandler(enabled = mode != EmailMode.LOGIN || busy || collision) {
        if (!busy) {
            if (collision) onCancelCollision()
            else navigate(EmailMode.LOGIN)
        }
    }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF080F20), Color(0xFF102039))))
            .safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppVersionLabel(Modifier.align(Alignment.Start))
            Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Image(painterResource(R.drawable.stackfactory_arte_abertura), null,
                    Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.Fit)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("STACK FACTORY", color = cyan, fontWeight = FontWeight.Bold,
                        fontSize = 13.sp, letterSpacing = 1.6.sp)
                    Text(if (legacyGuest) "Vincule seu perfil" else "Sua conta, seu progresso",
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
            }
            if (legacyGuest) Text("Vincule o perfil anterior para manter sua identidade. Entrar em outra conta não combina os dados.",
                color = muted, fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF132139), RoundedCornerShape(24.dp))
                    .border(1.dp, Color(0xFF304560), RoundedCornerShape(24.dp)).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (collision) {
                    Text("Resolver acesso à conta", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("A entrada em outro perfil não combina contas automaticamente.", color = muted, fontSize = 14.sp)
                    AuthFeedback(error, notice)
                    Button(onClick = onExisting, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_existing"),
                        colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = Color(0xFF0B182B))) {
                        Text("Entrar na conta existente")
                    }
                    OutlinedButton(onClick = onCancelCollision, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sf_login_cancel_collision")) {
                        Text("Voltar", color = Color.White)
                    }
                } else {
                    Text(when (mode) {
                        EmailMode.LOGIN -> "Entrar na sua conta"
                        EmailMode.REGISTER -> "Criar sua conta"
                        EmailMode.RESET -> "Recuperar senha"
                    }, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    if (mode == EmailMode.LOGIN) {
                        Text("Acesse com seu e-mail ou conta Google.", color = muted, fontSize = 14.sp)
                    } else if (mode == EmailMode.REGISTER) {
                        Text("Use um e-mail válido e uma senha segura.", color = muted, fontSize = 13.sp)
                    } else if (mode == EmailMode.RESET) {
                        Text("Informe o e-mail para receber as instruções.", color = muted, fontSize = 13.sp)
                    }
                    val colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        cursorColor = cyan, focusedBorderColor = cyan, unfocusedBorderColor = Color(0xFF52718D),
                        focusedLabelColor = cyan, unfocusedLabelColor = muted,
                        disabledTextColor = muted, disabledLabelColor = muted
                    )
                    OutlinedTextField(value = email, onValueChange = { email = it },
                        modifier = Modifier.fillMaxWidth().testTag("sf_email_input"),
                        enabled = available, label = { Text("E-mail") }, singleLine = true, colors = colors,
                        shape = RoundedCornerShape(12.dp),
                        isError = email.isNotBlank() && !validEmail,
                        supportingText = if (email.isNotBlank() && !validEmail) ({ Text("Informe um e-mail válido.") }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email,
                            imeAction = if (mode == EmailMode.RESET) ImeAction.Done else ImeAction.Next),
                        keyboardActions = KeyboardActions(onDone = { submit() }))
                    if (mode != EmailMode.RESET) {
                        OutlinedTextField(value = password, onValueChange = { password = it },
                            modifier = Modifier.fillMaxWidth().testTag("sf_password_input"), enabled = available,
                            label = { Text("Senha") }, singleLine = true, colors = colors,
                            shape = RoundedCornerShape(12.dp),
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { showPassword = !showPassword }, enabled = available,
                                    modifier = Modifier.testTag("sf_password_visibility").semantics {
                                        contentDescription = if (showPassword) "Ocultar senha" else "Mostrar senha"
                                    }) { Text(if (showPassword) "Ocultar" else "Mostrar", color = cyan, fontSize = 12.sp) }
                            },
                            supportingText = if (mode == EmailMode.REGISTER) ({ Text("Pelo menos 8 caracteres", color = muted) }) else null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
                                imeAction = if (mode == EmailMode.REGISTER) ImeAction.Next else ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }))
                    }
                    if (mode == EmailMode.REGISTER) {
                        val mismatch = confirmation.isNotEmpty() && password != confirmation
                        OutlinedTextField(value = confirmation, onValueChange = { confirmation = it },
                            modifier = Modifier.fillMaxWidth().testTag("sf_confirm_password_input"), enabled = available,
                            label = { Text("Confirmar senha") }, singleLine = true, colors = colors,
                            shape = RoundedCornerShape(12.dp),
                            visualTransformation = if (showConfirmation) VisualTransformation.None else PasswordVisualTransformation(),
                            isError = mismatch,
                            trailingIcon = {
                                TextButton(onClick = { showConfirmation = !showConfirmation }, enabled = available) {
                                    Text(if (showConfirmation) "Ocultar" else "Mostrar", color = cyan, fontSize = 12.sp)
                                }
                            },
                            supportingText = if (mismatch) ({ Text("As senhas precisam ser iguais.") }) else null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { submit() }))
                    }

                    // Keep inputs and feedback visible after service failure. No modal reset or lost email.
                    if (mode == EmailMode.LOGIN) {
                        TextButton(onClick = { navigate(EmailMode.RESET) }, enabled = available,
                            modifier = Modifier.align(Alignment.End).testTag("sf_email_reset")) {
                            Text("Esqueci minha senha", color = cyan)
                        }
                    }
                    AuthFeedback(error, notice)
                    if (error != null && diagnostic != null) {
                        Text("DEBUG • $diagnostic", color = muted, fontSize = 12.sp,
                            modifier = Modifier.fillMaxWidth().testTag("sf_auth_diagnostic"))
                    }
                    Button(onClick = { submit() }, enabled = valid && available,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("sf_email_submit"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = Color(0xFF0B182B),
                            disabledContainerColor = Color(0xFF354D62), disabledContentColor = Color(0xFFC2D1E0))) {
                        Text(when (mode) {
                            EmailMode.LOGIN -> if (busy) "Entrando..." else "Entrar"
                            EmailMode.REGISTER -> if (busy) "Criando conta..." else "Criar conta"
                            EmailMode.RESET -> if (busy) "Enviando..." else "Enviar instruções"
                        }, fontWeight = FontWeight.Bold)
                    }

                    if (mode != EmailMode.RESET) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(Modifier.weight(1f), color = Color(0xFF40546A))
                            Text("ou", color = muted, fontSize = 12.sp)
                            HorizontalDivider(Modifier.weight(1f), color = Color(0xFF40546A))
                        }
                        Button(onClick = { focusManager.clearFocus(); onGoogle() }, enabled = available,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_google"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1F1F1F),
                                disabledContainerColor = Color(0xFFB7C0CA), disabledContentColor = Color(0xFF52575D))) {
                            Image(painterResource(R.drawable.sf_google_g), contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Continuar com Google", fontWeight = FontWeight.Medium)
                        }
                    }
                    if (mode == EmailMode.LOGIN) {
                        TextButton(onClick = { navigate(EmailMode.REGISTER) }, enabled = available,
                            modifier = Modifier.fillMaxWidth().testTag("sf_email_switch_register")) {
                            Text("Ainda não tem conta? Criar conta", color = cyan)
                        }
                    } else {
                        TextButton(onClick = { navigate(EmailMode.LOGIN) }, enabled = available,
                            modifier = Modifier.fillMaxWidth().testTag("sf_email_switch_login")) {
                            Text(if (mode == EmailMode.REGISTER) "Já possui conta? Entrar" else "Voltar ao login", color = cyan)
                        }
                    }
                }
                if (busy) {
                    CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(24.dp).testTag("sf_login_busy"),
                        color = cyan, strokeWidth = 2.dp)
                }
            }
            PrivacyCenterButton()
        }
    }
}

@Composable
private fun AuthFeedback(error: String?, notice: String?) {
    error?.let {
        Text(it, color = Color(0xFFFFC5A3), fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().testTag("sf_login_error").semantics { liveRegion = LiveRegionMode.Polite }
                .background(Color(0xFF422A2B), RoundedCornerShape(12.dp)).padding(12.dp))
    }
    notice?.let {
        Text(it, color = Color(0xFFB4F6DF), fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().testTag("sf_login_notice").semantics { liveRegion = LiveRegionMode.Polite }
                .background(Color(0xFF183932), RoundedCornerShape(12.dp)).padding(12.dp))
    }
}

@Preview(name = "Login • 360dp", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun LoginPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) { StackLoginContent(false, null, false) }
}

@Preview(name = "Cadastro • 360dp", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun RegisterPreview() {
    MaterialTheme(colorScheme = darkColorScheme()) { StackLoginContent(false, null, false, startInRegistration = true) }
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
