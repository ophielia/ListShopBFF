package com.listshop.bff.usecases.onboarding

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.AuthenticationFailure
import com.listshop.bff.data.bff.BFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.FailureReason
import com.listshop.bff.exceptions.AuthorizationException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.UserService

class SignIn internal constructor(
    private val userName: String,
    private val password: String,
    private val userService: UserService,
    private val syncService: SyncService,
    private val listService: ListService,
    private val analyticsHandle: AnalyticsHandle
) {

    suspend fun process(): BFFResult<Unit> {
        // sign in user
        analyticsHandle.debug("SignIn - begin use case")
        try {
            userService.signInUser(userName, password)
        } catch (exception: AuthorizationException) {
            analyticsHandle.error("Error while signing in - ${exception.message}")
            // user couldn't sign in - return error
            return BFFResult.Failure(BFFError.Authentication(reason = AuthenticationFailure.InvalidCredentials))
        } catch (exception: ServerErrorException) {
            analyticsHandle.error("Server unavailable - con't sign in - ${exception.message}")
            return BFFResult.Failure(BFFError.OperationFailed(reason = FailureReason.ServerFailure))
        }

        // user successfully signed in

        try {
            // sync lookup data
            syncService.refreshLookupData()

            // merge local list if pertinent
            syncService.mergeLocalListWithServer()

            // get most recent list
            listService.refreshMostRecentList()

            // return tag tree, list, and list of lists
            analyticsHandle.debug("SignIn - end use case")
            return BFFResult.Success(value = Unit)

        } catch (exception: Exception) {
            analyticsHandle.error("Error processing data after login - ${exception.message.toString()}")
            // going to the list screen, with empties
            return BFFResult.Success(value = Unit)
        }
    }
}
