package com.listshop.bff.services

import kotlinx.coroutines.flow.StateFlow

sealed interface Capability

// Representative groups. Finalize the supported members per domain.
enum class ItemCapability : Capability { AddSimple, Remove, CheckOff }
enum class ListCapability : Capability { Create, Switch, Rename, Delete }
enum class TagCapability : Capability { Search, Create }

sealed interface Permission {
    data object Allowed : Permission
    data object Unavailable : Permission
    data class Restricted(val reason: RestrictionReason) : Permission
}

enum class RestrictionReason {
    AccountRequired, LoginRequired, SessionInvalidated,
    NoNetwork, ServerUnreachable, SynchronizationPending
}

interface CapabilityState {
    fun permissionFor(capability: Capability): Permission
    fun isVisible(capability: Capability): Boolean
    fun isAllowed(capability: Capability): Boolean
}

interface Capabilities {
    val state: StateFlow<CapabilityState>

    fun permissionFor(capability: Capability): Permission
    fun isVisible(capability: Capability): Boolean
    fun isAllowed(capability: Capability): Boolean
}
