package com.listshop.bff.data.bff

import com.listshop.bff.exceptions.LoginBadCredentialsException
import com.listshop.bff.exceptions.LoginServerException
import com.listshop.bff.exceptions.ServerErrorException
import kotlinx.coroutines.CancellationException
import kotlin.test.*

class BFFErrorMapperTest {
    @Test
    fun mapsKnownFailures() {
        assertEquals(BFFError.Authentication(AuthenticationFailure.InvalidCredentials), LoginBadCredentialsException().toBFFError())
        assertEquals(BFFError.Authentication(AuthenticationFailure.ServerError), LoginServerException().toBFFError())
        assertEquals(BFFError.OperationFailed(FailureReason.ServerFailure), ServerErrorException().toBFFError())
    }

    @Test
    fun fallsBackToUnexpected() {
        assertEquals(BFFError.Unexpected, Exception().toBFFError())
    }

    @Test
    fun preservesCancellation() {
        val cancellation = CancellationException("Session ended")
        assertSame(cancellation, assertFailsWith<CancellationException> { cancellation.toBFFError() })
    }
}
