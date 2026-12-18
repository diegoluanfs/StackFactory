package com.diegoluan.stackfactory.auth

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
        controller.user == null && !controller.offlineEnabled -> StackLoginScreen(controller)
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
        onGoogle = controller::signInWithGoogle, onGuest = controller::signInAsGuest,
        onOffline = controller::useOfflineMode, onExisting = controller::enterExistingGoogleAccount,
        onKeepGuest = controller::dismissCollision, onEmail = controller::signInWithEmail
    )
}

/** Same composable in the app and in UI tests; callbacks are supplied by the real controller. */
@Composable
internal fun StackLoginContent(
    busy: Boolean, error: String?, collision: Boolean,
    onGoogle: () -> Unit, onGuest: () -> Unit, onOffline: () -> Unit,
    onExisting: () -> Unit, onKeepGuest: () -> Unit,
    onEmail: ((String, String) -> Unit)? = null
) {
    var emailOpen by remember { mutableStateOf(false) }
    val cyan = Color(0xFF75E9FF)
    val muted = Color(0xFFB7C7DD)
    Box(Modifier.fillMaxSize().background(Color(0xFF080F20)).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(painterResource(R.drawable.stackfactory_arte_abertura), null,
                Modifier.fillMaxWidth().height(172.dp).clip(RoundedCornerShape(18.dp)),
                contentScale = ContentScale.Fit)
            Text("STACK FACTORY", color = cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 2.sp)
            Text("Precisão em cada bloco", color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = 26.sp, textAlign = TextAlign.Center)
            Text("Jogue offline ou entre na sua conta para acessar os recursos vinculados ao perfil.", color = muted,
                fontSize = 14.sp, textAlign = TextAlign.Center)
            Column(Modifier.fillMaxWidth().background(Color(0xFF132139), RoundedCornerShape(20.dp))
                .border(1.dp, Color(0xFF304560), RoundedCornerShape(20.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("ACESSO À CONTA", color = muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Button(onClick = onGoogle, enabled = !busy && !collision,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_google"),
                    colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = Color(0xFF0B182B))) {
                    Text("Continuar com Google", fontWeight = FontWeight.Bold)
                }
                if (onEmail != null) {
                    OutlinedButton(onClick = { emailOpen = true }, enabled = !busy && !collision,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_email")) {
                        Text("Entrar com e-mail", color = Color.White)
                    }
                }
                OutlinedButton(onClick = onGuest, enabled = !busy && !collision,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sf_login_guest")) {
                    Text("Jogar como visitante", color = Color.White)
                }
                TextButton(onClick = onOffline, enabled = !busy && !collision,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sf_login_offline")) {
                    Text("Continuar offline, sem backup", color = muted, textAlign = TextAlign.Center)
                }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).testTag("sf_login_busy"), color = cyan)
                error?.let { Text(it, color = Color(0xFFFFC5A3), fontSize = 13.sp, modifier = Modifier.testTag("sf_login_error")) }
                if (collision) {
                    Text("Escolha como continuar. Não combinamos perfis automaticamente.", color = muted, fontSize = 13.sp)
                    Button(onClick = onExisting, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sf_login_existing")) { Text("Entrar na conta Google existente") }
                    OutlinedButton(onClick = onKeepGuest, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sf_login_keep_guest")) { Text("Permanecer como visitante", color = Color.White) }
                }
            }
            Text("O modo offline não exige conta. O login não ativa estatísticas opcionais.",
                color = muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            PrivacyCenterButton()
        }
    }
    if (emailOpen && onEmail != null) {
        ExistingEmailDialog(onDismiss = { emailOpen = false }, onSubmit = { email, password ->
            emailOpen = false
            onEmail(email, password)
        })
    }
}

/** Credentials are held only in transient Compose state, never in saved state or preferences. */
@Composable
internal fun ExistingEmailDialog(onDismiss: () -> Unit, onSubmit: (String, String) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    fun dismiss() {
        email = ""
        password = ""
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text("Entrar em conta existente") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Utilize as credenciais de uma conta já cadastrada. Esta opção não cria uma nova conta.")
                OutlinedTextField(value = email, onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth().testTag("sf_email_input"),
                    label = { Text("E-mail") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                OutlinedTextField(value = password, onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().testTag("sf_password_input"),
                    label = { Text("Senha") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = {
            TextButton(enabled = email.isNotBlank() && password.isNotEmpty(),
                modifier = Modifier.testTag("sf_email_submit"),
                onClick = {
                    val enteredEmail = email.trim()
                    val enteredPassword = password
                    email = ""
                    password = ""
                    onSubmit(enteredEmail, enteredPassword)
                }) { Text("Entrar") }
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
