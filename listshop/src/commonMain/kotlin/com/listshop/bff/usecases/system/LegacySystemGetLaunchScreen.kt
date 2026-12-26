package com.listshop.bff.usecases.system

import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.data.state.TransitionViewState
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.services.UserService

class LegacySystemGetLaunchScreen internal constructor(
    private val connectionStatus: ConnectionStatus,
    private val sessionService: SessionService,
    private val userService: UserService,
    private val listService: ListService
) {

    suspend fun process(): LegacyBFFResult<TransitionViewState> {
        TODO("not implemented")
        // this should be removed
    }

}
