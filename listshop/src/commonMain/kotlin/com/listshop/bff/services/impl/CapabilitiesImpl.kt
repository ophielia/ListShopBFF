package com.listshop.bff.services.impl

import com.listshop.bff.services.*
import kotlinx.coroutines.flow.StateFlow


internal class CapabilitiesImpl(override val state: StateFlow<CapabilityState>): Capabilities {
    override fun permissionFor(capability: Capability): Permission =
         state.value.permissionFor(capability)

    override fun isVisible(capability: Capability): Boolean =
         state.value.isVisible(capability)

    override fun isAllowed(capability: Capability): Boolean =
         state.value.isAllowed(capability)

}
