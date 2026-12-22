package com.listshop.bff.usecases.dashboard

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.LegacyBFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.services.UserService

class UpdateUserProperty(
    private val property: String,
    private val value: String,
    private val userService: UserService,
    private val analyticsHandle: AnalyticsHandle,
) {
    suspend fun process(): BFFResult<Unit> {
        analyticsHandle.debug("UpdateUserPropertiesUseCase - begin use case")

        try {
            userService.updateUserProperty(property, value)
            analyticsHandle.debug("UpdateUserPropertiesUseCase - end use case")
            return BFFResult.Success(Unit)
        } catch (e: Exception) {
            analyticsHandle.error("Error while updating user property - ${e.message}")
            return BFFResult.Failure(LegacyBFFError.rawErrorFromException(e))
        }
    }
}
