package com.listshop.bff.services

import com.listshop.bff.data.bff.LegacyBFFResult
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

interface Synchronization {
    suspend fun resolve(
        request: ResolutionRequest,
        resolution: Resolution
    ): LegacyBFFResult<Unit>
}

class ResolutionRequest @OptIn(ExperimentalTime::class)
internal constructor(
    internal val requestId: String,
    val reason: ResolutionReason,
    val listName: String,
    val lastSynchronized: Instant?,
    val availableActions: List<ResolutionAction>
)

enum class ResolutionReason {
    SynchronizationOverdue, SynchronizationDateUnknown,
    OriginalListMissing, SynchronizationFailed, AnonymousListOnSignIn
}

enum class ResolutionAction { Synchronize, DiscardLocalChanges, SaveAsNewList }

sealed interface Resolution {
    data object Synchronize : Resolution
    data object DiscardLocalChanges : Resolution
    data class SaveAsNewList(val name: String) : Resolution
}
