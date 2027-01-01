package com.listshop.bff.data.bff

import com.listshop.bff.services.RestrictionReason

sealed interface BFFError {
    data class AccessDenied(val reason: RestrictionReason) : BFFError
    data class Validation(val reasons: List<ValidationReason>) : BFFError {
        init { require(reasons.isNotEmpty()) }
    }
    data class Authentication(val reason: AuthenticationFailure) : BFFError
    data class Conflict(val reason: ConflictReason) : BFFError
    data class OperationFailed(val reason: FailureReason) : BFFError
    data object Unexpected : BFFError
}

// Illustrative reasons, introduced only as corresponding cases arise.
sealed interface ValidationReason {
    data object InvalidEmail : ValidationReason
    data class PasswordTooShort(val minimumLength: Int) : ValidationReason
    data class PasswordTooLong(val maximumLength: Int) : ValidationReason
}

enum class AuthenticationFailure { InvalidCredentials, ServerError, Offline, LogoutError }
enum class ConflictReason { StaleResolution, ResolutionInProgress }
enum class FailureReason { LocalStorageUnavailable, ServerFailure }
