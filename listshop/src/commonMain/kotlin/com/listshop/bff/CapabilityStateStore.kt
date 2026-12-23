package com.listshop.bff

import com.listshop.bff.services.ApplicationState
import com.listshop.bff.services.CapabilityState
import com.listshop.bff.services.impl.CapabilityStateImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal class CapabilityStateStore(
    applicationState: StateFlow<ApplicationState>,
    sdkScope: CoroutineScope
) {
    val state: StateFlow<CapabilityState> = applicationState
        .map { it.toCapabilityState() }
        .stateIn(sdkScope, SharingStarted.Eagerly, applicationState.value.toCapabilityState())
}

private fun ApplicationState.toCapabilityState() = CapabilityStateImpl(
    authenticationState = authentication,
    connectivityState = connectivity,
    synchronizationState = synchronization
)
