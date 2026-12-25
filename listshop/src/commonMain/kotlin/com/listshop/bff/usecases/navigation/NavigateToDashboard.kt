package com.listshop.bff.usecases.navigation

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.DashboardViewState
import com.listshop.bff.data.state.TransitionViewState
import com.listshop.bff.services.SessionService

class NavigateToDashboard(
    private val sessionService: SessionService,
    private val analyticsHandle: AnalyticsHandle
) {
    suspend fun process(): LegacyBFFResult<TransitionViewState> {
        analyticsHandle.debug("NavigateToDashboard - begin use case")
        try {
            val goal = TransitionViewState.Dashboard(DashboardViewState.mainDashboard)
            sessionService.setUserLastSeenToNow()
            analyticsHandle.debug("NavigateToDashboard - end use case")
            return LegacyBFFResult.Success(goal)
        } catch (e: Exception) {
            analyticsHandle.error("NavigateToDashboard - error while navigating to dashboard - ${e.message}")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }
    }

}
