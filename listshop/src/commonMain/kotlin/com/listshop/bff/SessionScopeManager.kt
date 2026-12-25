package com.listshop.bff

import kotlinx.coroutines.*

internal class SessionScopeManager(
    private val sdkScope: CoroutineScope
) {
    var sessionScope = createSessionScope()
        private set

    private fun createSessionScope(): CoroutineScope {
        return CoroutineScope(
            sdkScope.coroutineContext +
                    SupervisorJob(sdkScope.coroutineContext[Job])
        )
    }

    fun reset() {
        sessionScope.cancel()
        sessionScope = createSessionScope()
    }

    suspend fun <T> execute(
        block: suspend CoroutineScope.() -> T
    ): T {
        return sessionScope.async(block = block).await()
    }
}
