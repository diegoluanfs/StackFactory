package com.diegoluan.stackfactory.auth

import org.junit.Assert.*
import org.junit.Test

class AuthFailurePolicyTest {
    @Test fun errorsAreSpecificAndActionable() {
        assertTrue(AuthFailurePolicy.message(AuthOperation.REGISTER, "ERROR_NETWORK_REQUEST_FAILED").contains("internet"))
        assertTrue(AuthFailurePolicy.message(AuthOperation.REGISTER, "ERROR_WEAK_PASSWORD").contains("senha"))
        assertTrue(AuthFailurePolicy.message(AuthOperation.REGISTER, "ERROR_OPERATION_NOT_ALLOWED").contains("não está disponível"))
        assertTrue(AuthFailurePolicy.message(AuthOperation.REGISTER, "ERROR_TOO_MANY_REQUESTS").contains("Aguarde"))
    }
    @Test fun loginDoesNotRevealWhetherEmailExists() {
        assertEquals(AuthFailurePolicy.message(AuthOperation.LOGIN, "ERROR_USER_NOT_FOUND"),
            AuthFailurePolicy.message(AuthOperation.LOGIN, "ERROR_WRONG_PASSWORD"))
    }
    @Test fun diagnosticCodeNeverContainsRawExceptionOrEmail() {
        assertEquals("ERROR_OPERATION_NOT_ALLOWED", AuthFailurePolicy.safeCode("ERROR_OPERATION_NOT_ALLOWED"))
        assertEquals("ERROR_UNKNOWN", AuthFailurePolicy.safeCode("message with example@example.invalid"))
        assertEquals("ERROR_UNKNOWN", AuthFailurePolicy.safeCode(null))
    }
}
