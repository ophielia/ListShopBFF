package com.listshop.bff.services.impl

import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.services.*


internal class SynchronizationImpl() : Synchronization {
    override suspend fun resolve(
        request: ResolutionRequest,
        resolution: Resolution
    ): LegacyBFFResult<Unit> {
        TODO("Not yet implemented")
    }

}
