package com.listshop.bff

import com.listshop.bff.services.*
import com.listshop.bff.services.impl.CapabilitiesImpl
import com.listshop.bff.services.impl.CapabilityStateImpl
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class CapabilityStateStoreTest {
    @Test
    fun derivesSnapshotsWithoutSubscribersUntilScopeCloses() = runTest {
        val store = ApplicationStateStore()
        store.updateAuthenticationState(AuthenticationState.Authenticated)
        val derived = CapabilityStateStore(store.currentApplicationState, backgroundScope)
        val capabilities = CapabilitiesImpl(derived.state)
        val initial = capabilities.state.value
        assertEquals(
            CapabilityStateImpl(
                AuthenticationState.Authenticated,
                ConnectivityState.Unknown,
                SynchronizationState.Idle
            ),
            initial
        )
        runCurrent()

        store.updateAuthenticationState(AuthenticationState.LoggedOut)
        runCurrent()
        assertEquals(
            AuthenticationState.LoggedOut,
            (capabilities.state.value as CapabilityStateImpl).authenticationState
        )

        store.publish(
            store.currentApplicationState.value.copy(
                connectivity = ConnectivityState.Online,
                synchronization = SynchronizationState.Pending
            )
        )
        runCurrent()
        val latest = capabilities.state.value
        assertEquals(
            CapabilityStateImpl(AuthenticationState.LoggedOut, ConnectivityState.Online, SynchronizationState.Pending),
            latest
        )
        assertEquals(AuthenticationState.Authenticated, (initial as CapabilityStateImpl).authenticationState)

        store.updateInitializationState(InitializationState.Ready)
        runCurrent()
        assertSame(latest, capabilities.state.value)

        backgroundScope.cancel()
        store.updateAuthenticationState(AuthenticationState.Anonymous)
        runCurrent()
        assertSame(latest, capabilities.state.value)
    }
}
