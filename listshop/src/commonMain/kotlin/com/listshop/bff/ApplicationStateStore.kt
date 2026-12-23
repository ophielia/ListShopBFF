package com.listshop.bff

import com.listshop.bff.services.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ApplicationStateStore {
    private val currentState = MutableStateFlow<ApplicationState>(
        ApplicationState(
            initialization = InitializationState.NotInitialized,
            connectivity = ConnectivityState.Unknown,
            authentication = AuthenticationState.Anonymous,
            synchronization = SynchronizationState.Idle
        )
    )
    val currentApplicationState = currentState.asStateFlow()

    fun publish(applicationState: ApplicationState) {
        currentState.value = applicationState
    }

    fun updateInitializationState(state: InitializationState) {
        val current = currentState.value
        currentState.value = current.copy(initialization = state)
    }

    fun updateAuthenticationState(authenticationState: AuthenticationState) {
        val current = currentState.value
        currentState.value = current.copy(authentication = authenticationState)
    }
}
