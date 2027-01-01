package com.listshop.bff.usecases.onboarding

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.BFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.ValidationReason
import com.listshop.bff.data.bff.toAuthenticationError
import com.listshop.bff.exceptions.SessionLoadDataException
import com.listshop.bff.services.SessionCoordinator
import io.ktor.utils.io.*

class SignUp internal constructor(
    private val userName: String,
    private val password: String,
    private val sessionCoordinator: SessionCoordinator,
    private val analyticsHandle: AnalyticsHandle
) {

    suspend fun process(): BFFResult<Unit> {
        // validate input
        analyticsHandle.debug("SignUp - begin use case")
        val errors = checkParameters()
        if (!errors.isEmpty()) {
            return BFFResult.Failure(BFFError.Validation(errors))
        }

        // signup user - (setting all session stuff in method)
        try {
            sessionCoordinator.signUp(userName, password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionLoadDataException) {
            // Authentication succeeded, subsequent data loading failed
            analyticsHandle.error(
                "Unable to load some data post create user - ${e.message}"
            )
        } catch (e: Exception) {
            analyticsHandle.error("Error creating user - ${e.message}")
            return BFFResult.Failure(e.toAuthenticationError())
        }
        return BFFResult.Success(Unit)
    }

    private fun checkParameters(): List<ValidationReason> {
        var validations = mutableListOf<ValidationReason>()
        if (userName.isBlank() || password.isBlank()) {
            validations.add(ValidationReason.InvalidEmail)
        }
        if (userName.length > 255) {
            validations.add(ValidationReason.InvalidEmail)
        }
        if (password.length > 255) {
            validations.add(ValidationReason.PasswordTooLong(50))
        }
        if (password.length < 10) {
            validations.add(ValidationReason.PasswordTooShort(10))
        }
        return validations
    }

}
