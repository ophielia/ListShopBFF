package com.listshop.bff.services

import com.listshop.bff.data.bff.BFFEvent
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface Application {
    fun initialize()
    val state: StateFlow<ApplicationState>
    val events: SharedFlow<BFFEvent>
}

data class ApplicationState(
    val initialization: InitializationState,
    val connectivity: ConnectivityState,
    val authentication: AuthenticationState,
    val synchronization: SynchronizationState
)

sealed interface InitializationState {
    data object NotInitialized : InitializationState
    data object Initializing : InitializationState
    data object Ready : InitializationState
    data class Failed(val reason: InitializationFailure) : InitializationState
}

enum class InitializationFailure {
    ConnectionRequired, ReferenceDataUnavailable,
    LocalStorageUnavailable, UnexpectedError, UpgradeRequired
}

sealed interface ConnectivityState {
    data object Unknown : ConnectivityState
    data object Verifying : ConnectivityState
    data object Online : ConnectivityState
    data class Offline(val reason: OfflineReason) : ConnectivityState
}

enum class OfflineReason { NoNetwork, ServerUnreachable }

enum class AuthenticationState {
    Anonymous, Authenticated, LoggedOut, SessionInvalidated
}

enum class CompatibilityCheckResult {
    Compatible,
    Incompatible,
    Unknown
}

sealed interface SynchronizationState {
    data object Idle : SynchronizationState
    data object Pending : SynchronizationState
    data object Synchronizing : SynchronizationState
    data class ResolutionRequired(
        val resolution: ResolutionRequest
    ) : SynchronizationState
}
