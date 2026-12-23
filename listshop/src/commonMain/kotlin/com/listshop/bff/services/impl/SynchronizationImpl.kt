package com.listshop.bff.services.impl

import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.services.*
import kotlinx.coroutines.flow.StateFlow


internal class SynchronizationImpl(): Synchronization {
    override suspend fun resolve(
        request: ResolutionRequest,
        resolution: Resolution
    ): BFFResult<Unit> {
        TODO("Not yet implemented")
    }

}
