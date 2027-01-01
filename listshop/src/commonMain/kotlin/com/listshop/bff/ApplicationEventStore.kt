package com.listshop.bff

import com.listshop.bff.data.bff.BFFEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

internal class ApplicationEventStore {
    private val _events = MutableSharedFlow<BFFEvent>()
    val events = _events.asSharedFlow()

    suspend fun publish(event: BFFEvent) {
        sessionCommit { _events.emit(event) }
    }

}
