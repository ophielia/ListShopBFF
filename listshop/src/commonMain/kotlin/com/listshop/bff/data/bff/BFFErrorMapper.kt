package com.listshop.bff.data.bff

import com.listshop.bff.exceptions.LoginBadCredentialsException
import com.listshop.bff.exceptions.LoginServerException
import com.listshop.bff.exceptions.RequiresOnlineException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.exceptions.SessionInitializationException
import com.listshop.bff.exceptions.SessionInvalidationException
import com.listshop.bff.exceptions.SignUpException
import com.listshop.bff.exceptions.UserDeletionException
import com.listshop.bff.exceptions.LoggedOutException
import com.listshop.bff.services.RestrictionReason
import kotlinx.coroutines.CancellationException

internal fun Exception.toBFFError(): BFFError = when (this) {
    is CancellationException -> throw this
    is LoginBadCredentialsException -> BFFError.Authentication(AuthenticationFailure.InvalidCredentials)
    is LoginServerException -> BFFError.Authentication(AuthenticationFailure.ServerError)
    is SignUpException -> BFFError.OperationFailed(FailureReason.ServerFailure)
    is ServerErrorException -> BFFError.OperationFailed(FailureReason.ServerFailure)
    is UserDeletionException -> BFFError.OperationFailed(FailureReason.ServerFailure)
    is SessionInitializationException ->
        BFFError.OperationFailed(FailureReason.LocalStorageUnavailable)
    is SessionInvalidationException -> BFFError.Authentication(reason = AuthenticationFailure.LogoutError)
    else -> BFFError.Unexpected
}

internal fun Exception.toAuthenticationError(): BFFError = when (this) {
    is LoggedOutException -> BFFError.AccessDenied(RestrictionReason.LoginRequired)
    is RequiresOnlineException -> BFFError.Authentication(AuthenticationFailure.Offline)
    else -> toBFFError()
}
