package com.listshop.bff

import com.listshop.analytics.Analytics
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.session.UserSession
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.services.*
import com.listshop.bff.services.impl.ApplicationImpl
import com.listshop.bff.services.impl.EnvironmentImpl
import com.listshop.bff.services.impl.SessionCoordinatorImpl
import com.listshop.bff.usecases.dashboard.Logout
import dev.mokkery.answering.calls
import dev.mokkery.everySuspend
import dev.mokkery.mock
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationImplTest {
    private lateinit var sessions: SessionScopeManager
    private val analytics = initDummyAnalytics(object : Analytics {
        override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) = Unit
    })
    private lateinit var sessionCoordinator: SessionCoordinator
    private val store = ApplicationStateStore()
    private val trees = TagTreeStore()
    private val session = mock<SessionService>()
    private val sync = mock<SyncService>()
    private val users = mock<UserService>()
    private val lists = mock<ListService>()
    private val published = ShoppingListStore()
    private var local: ShoppingList? = null
    private var selectedId: String? = null
    private var userState = UserSessionState.User
    private val tree = TagTree()
    private val gate = CompletableDeferred<Unit>()
    private var attempts = 0
    private var cancelled = false
    private var referenceDataPresent = true
    private var treeAvailable = true
    private var listLoaded = false

    private fun TestScope.application(
        scope: CoroutineScope,
        listService: ListService = lists,
        syncService: SyncService = sync,
        probe: suspend () -> Boolean = { true }
    ): Application {
        val environment = EnvironmentImpl(store, backgroundScope, probe)
        everySuspend { session.setUserLastSeenToNow() } calls { Unit }
        everySuspend { session.currentUserSession() } calls {
            UserSession(null, null, null, null, userState, appVersion = "", appBuild = "", baseUrl = "")
        }
        everySuspend { session.currentListSession() } calls {
            ListSession(null, null, selectedId, null, null, null)
        }
        everySuspend { lists.retrieveLocalList() } calls { local }
        everySuspend { sync.checkClientApiCompatibility() } calls { CompatibilityCheckResult.Compatible }
        everySuspend { sync.isProvisioned() } calls { referenceDataPresent }
        everySuspend { sync.refreshLookupData() } calls { Unit }
        everySuspend { lists.fetchCurrentList() } calls {
            listLoaded = true
            null
        }
        val tags = object : TagService by mock<TagService>() {
            override suspend fun clearCurrentTagTree() = trees.publish(null)
            override suspend fun buildTagTree(): TagTree {
                attempts++
                try {
                    gate.await()
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                }
                if (!treeAvailable) throw NonProvisionedException()
                return tree
            }
        }
        // Keep session jobs on the test scheduler and dispose them at test teardown.
        val owner =
            if (scope === this) CoroutineScope(coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job)) else scope
        sessions = SessionScopeManager(owner)
        sessionCoordinator = SessionCoordinatorImpl(
            sessionScopeManager = sessions,
            appStateStore = store,
            userService = users,
            sessionService = session,
            syncService = syncService,
            tagService = tags,
            tagTreeStore = trees,
            listService = listService,
            listStore = published,
            analyticsHandle = analytics
        )
        return ApplicationImpl(
            applicationStateStore = store,
            eventStore = ApplicationEventStore(),
            sdkScope = owner,
            syncService = syncService,
            environment = environment,
            listCoordinator = published.coordinator,
            sessionCoordinator = sessionCoordinator,
            analyticsHandle = analytics
        )
    }

    @Test
    fun unavailableServerSkipsCompatibilityAndUsesLocalData() = runTest {
        val noRequests = object : SyncService by sync {
            override suspend fun checkClientApiCompatibility(): CompatibilityCheckResult =
                error("Unexpected version request")
        }
        val app = application(this, syncService = noRequests) { false }
        val saved = ShoppingList.empty()
        everySuspend { lists.retrieveOrCreateLocalList() } calls { saved }
        gate.complete(Unit)
        app.initialize()
        runCurrent()
        assertSame(saved, published.currentShoppingList.value)
        assertFalse(listLoaded)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertEquals(ConnectivityState.Offline(OfflineReason.ServerUnreachable), app.state.value.connectivity)
    }

    @Test
    fun unknownConnectivityChecksCompatibilityAndPublishesMergedList() = runTest {
        val app = application(this)
        store.updateConnectivity(ConnectivityState.Unknown)
        selectedId = "42"
        local = ShoppingList.empty().copy(externalId = "42")
        val merged = local!!.copy(name = "Merged")
        everySuspend { lists.fetchMergedList() } calls {
            assertEquals(SynchronizationState.Synchronizing, app.state.value.synchronization)
            PendingList(merged)
        }
        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertSame(merged, published.currentShoppingList.value)
        assertFalse(listLoaded)
        assertEquals(ConnectivityState.Online, app.state.value.connectivity)
        assertEquals(SynchronizationState.Idle, app.state.value.synchronization)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
    }

    @Test
    fun retryAfterUnreachableServerChecksCompatibilityAgain() = runTest {
        var checks = 0
        val delayedSync = object : SyncService by sync {
            override suspend fun checkClientApiCompatibility(): CompatibilityCheckResult {
                if (++checks == 1) awaitCancellation()
                return CompatibilityCheckResult.Compatible
            }
        }
        val app = application(this, syncService = delayedSync) {
            delay(2_000)
            true
        }
        store.updateConnectivity(ConnectivityState.Unknown)
        gate.complete(Unit)
        referenceDataPresent = false
        app.initialize()
        advanceUntilIdle()
        runCurrent()
        assertEquals(5_000L, currentTime)
        assertEquals(ConnectivityState.Offline(OfflineReason.ServerUnreachable), app.state.value.connectivity)
        assertEquals(
            InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable),
            app.state.value.initialization
        )

        referenceDataPresent = true
        app.initialize()
        advanceUntilIdle()
        assertEquals(2, checks)
        assertEquals(ConnectivityState.Online, app.state.value.connectivity)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
    }

    @Test
    fun differentLocalListIsNeverMerged() = runTest {
        val app = application(this)
        selectedId = "42"
        local = ShoppingList.empty().copy(externalId = "99")
        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertTrue(listLoaded)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
    }

    @Test
    fun anonymousStartupStaysLocal() = runTest {
        userState = UserSessionState.Anon
        val app = application(this)
        val anonymousList = ShoppingList.empty()
        everySuspend { lists.retrieveOrCreateLocalList() } calls { anonymousList }
        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertSame(anonymousList, published.currentShoppingList.value)
        assertFalse(listLoaded)
    }

    @Test
    fun timedOutMergeRestoresLocalListWithoutDownloading() = runTest {
        selectedId = "42"
        local = ShoppingList.empty().copy(externalId = "42")
        val slowLists = object : ListService by lists {
            override suspend fun fetchMergedList(): PendingList? = awaitCancellation()
        }
        val app = application(this, slowLists)
        gate.complete(Unit)
        app.initialize()
        runCurrent()
        assertEquals(SynchronizationState.Synchronizing, app.state.value.synchronization)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(SynchronizationState.Idle, app.state.value.synchronization)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertSame(local, published.currentShoppingList.value)
        assertFalse(listLoaded)
    }


    @Test
    fun provisionedListCommitsWhileTreeIsStillBuilding() = runTest {
        val app = application(this)
        val server = ShoppingList.empty().copy(externalId = "111")
        var saved: ShoppingList? = null
        everySuspend { lists.fetchCurrentList() } calls { PendingList(server) { saved = server } }
        app.initialize()
        runCurrent()
        assertSame(server, saved)
        assertSame(server, published.currentShoppingList.value)
        assertNull(trees.currentTagTree.value)
        assertEquals(InitializationState.Initializing, app.state.value.initialization)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(InitializationState.Ready, app.state.value.initialization)
    }

    @Test
    fun startupIsReadyBeforePendingSelectionFails() = runTest {
        val saved = ShoppingList.empty().copy(externalId = "111")
        val response = CompletableDeferred<PendingList>()
        val app = application(this) { false }
        everySuspend { lists.retrieveOrCreateLocalList() } calls { saved }
        gate.complete(Unit)
        val selection = async(start = CoroutineStart.UNDISPATCHED) {
            published.coordinator.select("222") { response.await() }
        }
        app.initialize()
        runCurrent()
        assertFalse(selection.isCompleted)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertSame(saved, published.currentShoppingList.value)

        response.complete(PendingList(saved.copy(externalId = "333")))
        assertFalse(selection.await())
        advanceUntilIdle()
        assertSame(saved, published.currentShoppingList.value)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
    }

    @Test
    fun selectionWinsAgainstDelayedStartup() = runTest { overlap(selectionFirst = false) }

    @Test
    fun startupCannotReplaceInFlightSelection() = runTest { overlap(selectionFirst = true) }

    @Test
    fun selectionDuringCompatibilityCheckWinsAgainstStartup() = runTest {
        val chosen = ShoppingList.empty().copy(externalId = "222")
        val compatibility = object : SyncService by sync {
            override suspend fun checkClientApiCompatibility(): CompatibilityCheckResult {
                assertTrue(published.coordinator.select("222") { PendingList(chosen) })
                return CompatibilityCheckResult.Compatible
            }
        }
        val app = application(this, syncService = compatibility)
        everySuspend { lists.fetchCurrentList() } calls {
            PendingList(ShoppingList.empty().copy(externalId = "111")) { error("Stale startup write") }
        }
        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertSame(chosen, published.currentShoppingList.value)
    }

    private suspend fun TestScope.overlap(selectionFirst: Boolean) {
        val response = CompletableDeferred<Unit>()
        val selection = CompletableDeferred<Unit>()
        val old = ShoppingList.empty().copy(externalId = "111")
        val chosen = old.copy(externalId = "222")
        var saved: ShoppingList? = null
        val delayed = object : ListService by lists {
            override suspend fun fetchCurrentList(): PendingList {
                response.await()
                return PendingList(old) { saved = old }
            }
        }
        val app = application(this, delayed)
        gate.complete(Unit)
        val selecting = async(start = CoroutineStart.LAZY) {
            published.coordinator.select("222") {
                selection.await()
                PendingList(chosen) { saved = chosen }
            }
        }
        if (selectionFirst) selecting.start() else app.initialize()
        runCurrent()
        if (selectionFirst) app.initialize() else selecting.start()
        runCurrent()
        selection.complete(Unit)
        assertTrue(selecting.await())
        response.complete(Unit)
        advanceUntilIdle()
        assertSame(chosen, saved)
        assertSame(chosen, published.currentShoppingList.value)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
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
    fun offlineStartupRequiresProvisioningBeforeBuildingTreeOrCreatingList() = runTest {
        referenceDataPresent = false
        val app = application(this) { false }
        everySuspend { lists.retrieveOrCreateLocalList() } calls {
            listLoaded = true
            ShoppingList.empty()
        }
        gate.complete(Unit)
        app.initialize()
        runCurrent()

        assertEquals(
            InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable),
            app.state.value.initialization
        )
        assertEquals(0, attempts)
        assertFalse(listLoaded)
        assertNull(trees.currentTagTree.value)
        assertNull(published.currentShoppingList.value)
    }

    @Test
    fun onlineStartupRechecksProvisioningAfterEachRefresh() = runTest {
        var refreshes = 0
        referenceDataPresent = false
        val app = application(this)
        everySuspend { sync.refreshLookupData() } calls {
            referenceDataPresent = ++refreshes == 2
        }
        val serverList = ShoppingList.empty().copy(externalId = "42")
        everySuspend { lists.fetchCurrentList() } calls { PendingList(serverList) }
        gate.complete(Unit)
        app.initialize()
        runCurrent()

        assertEquals(
            InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable),
            app.state.value.initialization
        )
        assertEquals(0, attempts)
        assertNull(trees.currentTagTree.value)
        assertNull(published.currentShoppingList.value)

        app.initialize()
        runCurrent()
        assertEquals(2, refreshes)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertSame(serverList, published.currentShoppingList.value)
        assertSame(tree, trees.currentTagTree.value)
    }

    @Test
    fun offlineFailureCanBeRetried() = runTest {
        val app = application(this) { false }
        everySuspend { lists.retrieveOrCreateLocalList() } calls {
            listLoaded = true
            null
        }
        gate.complete(Unit)
        referenceDataPresent = false
        app.initialize()
        advanceUntilIdle()
        assertEquals(
            InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable),
            app.state.value.initialization
        )
        assertFalse(listLoaded)
        referenceDataPresent = true
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertTrue(listLoaded)
    }

    @Test
    fun childFailureDoesNotPublishReadyOrPreventRetry() = runTest {
        val app = application(this)
        treeAvailable = false
        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertEquals(
            InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable),
            app.state.value.initialization
        )
        assertNull(trees.currentTagTree.value)

        treeAvailable = true
        app.initialize()
        advanceUntilIdle()
        assertEquals(InitializationState.Ready, app.state.value.initialization)
        assertEquals(2, attempts)
    }

    @Test
    fun replacingSessionDuringStartupAllowsRetry() = runTest {
        val app = application(this)
        app.initialize()
        runCurrent()
        assertEquals(InitializationState.Initializing, app.state.value.initialization)

        sessions.reset()
        runCurrent()
        assertTrue(cancelled)
        assertNull(trees.currentTagTree.value)
        assertEquals(InitializationState.NotInitialized, app.state.value.initialization)

        gate.complete(Unit)
        app.initialize()
        advanceUntilIdle()
        assertEquals(2, attempts)
        assertSame(tree, trees.currentTagTree.value)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
    }

    @Test
    fun logoutDuringStartupRejectsLateListAndAllowsRetry() = runTest {
        val old = ShoppingList.empty().copy(externalId = "old")
        val fresh = ShoppingList.empty().copy(externalId = "new")
        val release = CompletableDeferred<Unit>()
        var requests = 0
        val delayed = object : ListService by lists {
            override suspend fun fetchCurrentList(): PendingList {
                requests++
                // Simulate a transport that finishes even after cancellation.
                withContext(NonCancellable) { release.await() }
                return PendingList(old)
            }
        }
        val app = application(this, delayed)
        gate.complete(Unit)
        app.initialize()
        runCurrent()
        everySuspend { users.logoutOnServer() } calls { Unit }
        everySuspend { session.updateSessionOnLogout() } calls { userState = UserSessionState.UserLoggedOut }
        everySuspend { lists.clearCurrentList() } calls { published.coordinator.clear() }
        everySuspend { lists.retrieveOrCreateLocalList() } calls { fresh }
        try {
            assertEquals(1, requests)
            assertEquals(BFFResult.Success(Unit), Logout(sessionCoordinator, analytics).process())
            assertEquals(AuthenticationState.LoggedOut, app.state.value.authentication)
            assertSame(fresh, published.currentShoppingList.value)
        } finally {
            release.complete(Unit)
        }
        runCurrent()
        assertSame(fresh, published.currentShoppingList.value)
        assertEquals(AuthenticationState.LoggedOut, app.state.value.authentication)
        assertSame(tree, trees.currentTagTree.value)
        assertEquals(InitializationState.NotInitialized, app.state.value.initialization)

        app.initialize()
        runCurrent()
        assertEquals(AuthenticationState.LoggedOut, app.state.value.authentication)
        assertSame(fresh, published.currentShoppingList.value)
        assertEquals(InitializationState.Ready, app.state.value.initialization)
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
