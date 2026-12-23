package com.listshop.bff

import com.listshop.bff.data.session.UserSession
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.services.*
import com.listshop.bff.services.impl.ApplicationImpl
import dev.mokkery.answering.calls
import dev.mokkery.everySuspend
import dev.mokkery.mock
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationImplTest {
    private val store = ApplicationStateStore()
    private val trees = TagTreeStore()
    private val session = mock<SessionService>()
    private val sync = mock<SyncService>()
    private val lists = mock<ListService>()
    private val tree = TagTree()
    private val gate = CompletableDeferred<Unit>()
    private var attempts = 0
    private var cancelled = false
    private var provisioned = true
    private var listLoaded = false

    private fun application(scope: CoroutineScope): Application {
        store.publish(store.currentApplicationState.value.copy(connectivity = ConnectivityState.Online))
        everySuspend { session.setUserLastSeenToNow() } calls { Unit }
        everySuspend { session.currentUserSession() } calls {
            UserSession(null, null, null, null, UserSessionState.User, appVersion = "", appBuild = "", baseUrl = "")
        }
        everySuspend { sync.checkClientApiCompatibility() } calls { true }
        everySuspend { sync.refreshLookupData() } calls { Unit }
        everySuspend { lists.retrieveServerList() } calls {
            listLoaded = true
            null
        }
        val tags = object : TagService by mock<TagService>() {
            override suspend fun buildTagTree(): TagTree {
                attempts++
                try {
                    gate.await()
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                }
                if (!provisioned) throw NonProvisionedException()
                return tree
            }
        }
        return ApplicationImpl(store, trees, ShoppingListStore(), scope, session, sync, tags, lists)
    }

    @Test
    fun waitsForTreeAndIgnoresDuplicateCalls() = runTest {
        val app = application(this)
        app.initialize()
        app.initialize()
        assertEquals(0, attempts)
        runCurrent()
        assertTrue(listLoaded)
        assertEquals(InitializationState.Initializing, app.state.value.initialization)
        gate.complete(Unit)
        advanceUntilIdle()
        assertSame(tree, trees.currentTagTree.value)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        app.initialize()
        advanceUntilIdle()
        assertEquals(1, attempts)
    }

    @Test
    fun offlineFailureCanBeRetried() = runTest {
        val app = application(this)
        store.publish(app.state.value.copy(connectivity = ConnectivityState.Offline(OfflineReason.NoNetwork)))
        everySuspend { lists.retrieveOrCreateLocalList() } calls {
            listLoaded = true
            null
        }
        gate.complete(Unit)
        provisioned = false
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable), app.state.value.initialization)
        assertFalse(listLoaded)
        provisioned = true
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertTrue(listLoaded)
    }

    @Test
    fun childFailureDoesNotPublishReadyOrPreventRetry() = runTest {
        val app = application(this)
        provisioned = false
        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable), app.state.value.initialization)
        assertNull(trees.currentTagTree.value)

        provisioned = true
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertEquals(2, attempts)
    }

    @Test
    fun cancellingOwnerStopsPendingWorkAndPreventsRestart() = runTest {
        val owner = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job))
        val app = application(owner)
        app.initialize()
        runCurrent()
        owner.cancel()
        owner.cancel()
        advanceUntilIdle()
        assertTrue(cancelled)
        assertNull(trees.currentTagTree.value)
        assertFalse(app.state.value.initialization is InitializationState.Failed)
        store.publish(app.state.value.copy(initialization = InitializationState.NotInitialized))
        app.initialize()
        assertEquals(InitializationState.NotInitialized, app.state.value.initialization)
    }
}
