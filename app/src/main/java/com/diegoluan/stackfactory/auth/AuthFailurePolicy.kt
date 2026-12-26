package com.diegoluan.stackfactory.auth

internal enum class AuthOperation { LOGIN, REGISTER, RESET, GOOGLE }

/** Stable SDK codes only; never surface raw exception details or enumerate registered emails. */
internal object AuthFailurePolicy {
    private val pattern = Regex("ERROR_[A-Z0-9_]{1,80}")
    fun safeCode(value: String?): String = value?.takeIf { pattern.matches(it) } ?: "ERROR_UNKNOWN"

    fun message(operation: AuthOperation, code: String): String = when (code) {
        "ERROR_NETWORK_REQUEST_FAILED" -> "Sem conexão com o serviço de conta. Verifique a internet e tente novamente."
        "ERROR_TOO_MANY_REQUESTS", "ERROR_QUOTA_EXCEEDED" -> "Muitas tentativas em pouco tempo. Aguarde alguns minutos e tente novamente."
        "ERROR_OPERATION_NOT_ALLOWED", "ERROR_ADMIN_RESTRICTED_OPERATION" ->
            if (operation == AuthOperation.RESET) "A recuperação por e-mail está indisponível no momento. Tente mais tarde ou contate o suporte."
            else "Este método de acesso ou cadastro não está disponível no momento. Entre com Google ou tente novamente mais tarde."
        "ERROR_INVALID_API_KEY", "ERROR_API_KEY_SERVICE_BLOCKED", "ERROR_APP_NOT_AUTHORIZED", "ERROR_INVALID_APP_CREDENTIAL",
        "ERROR_MISSING_APP_CREDENTIAL", "ERROR_APP_NOT_VERIFIED", "ERROR_INVALID_APP_ID",
        "ERROR_CAPTCHA_CHECK_FAILED", "ERROR_RECAPTCHA_NOT_ENABLED" ->
            "Não foi possível validar este aplicativo no serviço de conta. Atualize o aplicativo ou contate o suporte."
        "ERROR_WEAK_PASSWORD", "ERROR_PASSWORD_DOES_NOT_MEET_REQUIREMENTS" ->
            "A senha não atende aos requisitos. Use pelo menos 8 caracteres, combinando maiúsculas, minúsculas, números e símbolos."
        "ERROR_INVALID_EMAIL" -> "Confira o formato do e-mail."
        "ERROR_EMAIL_ALREADY_IN_USE", "ERROR_CREDENTIAL_ALREADY_IN_USE", "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL",
        "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS",
        "ERROR_USER_DISABLED" -> when (operation) {
            AuthOperation.REGISTER -> "Não foi possível concluir o cadastro com esses dados. Se já possui uma conta, entre ou recupere a senha."
            AuthOperation.GOOGLE -> "Não foi possível entrar com Google. Tente o método usado no cadastro ou recupere sua senha."
            AuthOperation.RESET -> "Não foi possível solicitar a recuperação agora. Confira os dados e tente novamente."
            AuthOperation.LOGIN -> "Não foi possível entrar com essas credenciais. Confira os dados ou recupere a senha."
        }
        "ERROR_USER_TOKEN_EXPIRED", "ERROR_INVALID_USER_TOKEN", "ERROR_REQUIRES_RECENT_LOGIN" ->
            "Não foi possível validar a sessão anterior. Tente novamente ou contate o suporte para preservar seu perfil."
        else -> when (operation) {
            AuthOperation.REGISTER -> "Não foi possível criar a conta agora. Tente novamente ou contate o suporte."
            AuthOperation.LOGIN -> "Não foi possível entrar agora. Tente novamente."
            AuthOperation.RESET -> "Não foi possível solicitar a recuperação agora. Tente novamente."
            AuthOperation.GOOGLE -> "Não foi possível entrar com Google agora. Tente novamente."
        }
    }
}
