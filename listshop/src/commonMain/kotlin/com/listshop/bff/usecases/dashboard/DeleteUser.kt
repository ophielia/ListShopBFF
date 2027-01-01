package com.listshop.bff.usecases.dashboard

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.toAuthenticationError
import com.listshop.bff.services.SessionCoordinator
import kotlin.coroutines.cancellation.CancellationException

class DeleteUser internal constructor(
    private val sessionCoordinator: SessionCoordinator,
    private val analyticsHandle: AnalyticsHandle
) {
    suspend fun process(): BFFResult<Unit> {
        analyticsHandle.debug("DeleteUser - begin use case")
        try {
            sessionCoordinator.deleteUser()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            analyticsHandle.listShopAnalytics.error("Error in Delete User call")
            return BFFResult.Failure(e.toAuthenticationError())
        }
        return BFFResult.Success(Unit)
    }
}
