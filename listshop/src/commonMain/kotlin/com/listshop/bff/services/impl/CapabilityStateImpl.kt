package com.listshop.bff.services.impl

import com.listshop.bff.services.*


internal data class CapabilityStateImpl(
    val authenticationState: AuthenticationState,
    val connectivityState: ConnectivityState,
    val synchronizationState: SynchronizationState
) : CapabilityState {
    override fun permissionFor(capability: Capability): Permission {
        TODO("Not yet implemented")
    }

    override fun isVisible(capability: Capability): Boolean {
        return permissionFor(capability) != Permission.Unavailable
    }

    override fun isAllowed(capability: Capability): Boolean {
        return permissionFor(capability) == Permission.Allowed
    }

}
