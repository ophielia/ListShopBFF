package com.listshop.bff.usecases.dashboard

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.toBFFError
import com.listshop.bff.exceptions.SessionInvalidationException
import com.listshop.bff.services.SessionCoordinator
import io.ktor.utils.io.*

class Logout internal constructor(
    private val sessionCoordinator: SessionCoordinator,
    private val analyticsHandle: AnalyticsHandle
) {
    suspend fun process(): BFFResult<Unit> {
        analyticsHandle.debug("Logout - begin use case")

        // logout User
        try {
            sessionCoordinator.logout()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionInvalidationException) {
            analyticsHandle.error("Logout - error while logging out user ${e}")
            return BFFResult.Failure(e.toBFFError())
        }
        analyticsHandle.debug("Logout - end use case")
        return BFFResult.Success(Unit)
    }

}




