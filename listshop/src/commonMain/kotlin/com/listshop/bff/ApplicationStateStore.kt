package com.listshop.bff

import com.listshop.bff.services.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    fun tryStartInitialization(): Boolean {
        while (true) {
            val current = currentState.value
            when (current.initialization) {
                InitializationState.Initializing, InitializationState.Ready -> return false
                else -> {
                    val starting = current.copy(initialization = InitializationState.Initializing)
                    if (currentState.compareAndSet(current, starting)) return true
                }
            }
        }
    }

    fun updateInitializationState(state: InitializationState) {
        currentState.update { it.copy(initialization = state) }
    }

    fun updateSynchronizationState(state: SynchronizationState) {
        currentState.update { it.copy(synchronization = state) }
    }

    fun updateConnectivity(state: ConnectivityState) {
        currentState.update { it.copy(connectivity = state) }
    }

    fun updateAuthenticationState(authenticationState: AuthenticationState) {
        currentState.update { it.copy(authentication = authenticationState) }
    }
}
