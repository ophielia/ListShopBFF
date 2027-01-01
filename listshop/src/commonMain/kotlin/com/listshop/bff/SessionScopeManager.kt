package com.listshop.bff

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

// Identity is unique even when the same account signs back in. Child coroutines inherit it.
private class Generation(val owner: SessionScopeManager) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<Generation>
}

internal suspend fun <T> sessionCommit(action: suspend () -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val generation = context[Generation] ?: return action()
    return generation.owner.commit(action)
}

internal class SessionScopeManager(private val sdkScope: CoroutineScope) {
    private val mutex = Mutex()
    private val current = MutableStateFlow(newScope())

    private fun newScope() = CoroutineScope(
        sdkScope.coroutineContext + SupervisorJob(sdkScope.coroutineContext.job) + Generation(this)
    )

    suspend fun <T> commit(action: suspend () -> T): T = mutex.withLock {
        val context = currentCoroutineContext()
        context.ensureActive()
        current.value.ensureActive()
        if (context[Generation] !== current.value.coroutineContext[Generation]) {
            throw CancellationException("Session replaced")
        }
        action()
    }

    suspend fun <T> execute(block: suspend CoroutineScope.() -> T): T {
        val scope = current.value
        return scope.async(block = block).await()
    }

    suspend fun reset() = mutex.withLock {
        sdkScope.ensureActive()
        current.value.cancel()
        current.value = newScope()
    }

    // The SDK owns the handoff so cancelling either the screen or the old scope
    // cannot interrupt it. Only local changes run under the commit lock.
    suspend fun <T> replace(
        prepare: suspend () -> T,
        install: suspend (T) -> Unit,
        initialize: suspend () -> Unit
    ) {
        val previous = current.value
        sdkScope.async {
            val result = previous.async { prepare() }.await()
            val next = mutex.withLock {
                ensureActive()
                if (previous !== current.value) throw CancellationException("Session replaced")
                install(result)
                ensureActive()
                previous.cancel()
                newScope().also { current.value = it }
            }
            next.async { initialize() }.await()
        }.await()
    }
}
