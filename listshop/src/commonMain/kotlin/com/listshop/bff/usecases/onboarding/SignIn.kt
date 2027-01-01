package com.listshop.bff.usecases.onboarding

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.AuthenticationFailure
import com.listshop.bff.data.bff.BFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.FailureReason
import com.listshop.bff.data.bff.toAuthenticationError
import com.listshop.bff.exceptions.AuthenticationException
import com.listshop.bff.exceptions.AuthorizationException
import com.listshop.bff.exceptions.LoginBadCredentialsException
import com.listshop.bff.exceptions.LoginServerException
import com.listshop.bff.exceptions.RequiresOnlineException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.exceptions.SessionException
import com.listshop.bff.exceptions.SessionLoadDataException
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionCoordinator
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.UserService
import io.ktor.http.Cookie
import io.ktor.utils.io.CancellationException

class SignIn internal constructor(
    private val userName: String,
    private val password: String,
    private val sessionCoordinator: SessionCoordinator,
    private val analyticsHandle: AnalyticsHandle
) {

    suspend fun process(): BFFResult<Unit> {
        // sign in user
        analyticsHandle.debug("SignIn - begin use case")
        try {
            sessionCoordinator.signIn(userName, password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionLoadDataException) {
            // Authentication succeeded, subsequent data loading failed
            analyticsHandle.error(
                "Unable to load some data post login - ${e.message}"
            )
        } catch (e: Exception) {
            analyticsHandle.error("Error signing in - ${e.message}")
            return BFFResult.Failure(e.toAuthenticationError())
        }
        return BFFResult.Success(value = Unit)
    }
}
