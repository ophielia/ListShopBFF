package com.listshop.bff.services.impl

import com.listshop.analytics.Analytics
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.remote.PostShoppingList
import com.listshop.bff.remote.ShoppingListApi
import com.listshop.bff.repositories.ListRepository
import com.listshop.bff.services.ListSession
import com.listshop.bff.services.SessionService
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.everySuspend
import dev.mokkery.matcher.any
import dev.mokkery.matcher.capture.Capture
import dev.mokkery.matcher.capture.capture
import dev.mokkery.matcher.capture.get
import dev.mokkery.mock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class ListServiceImplTest {
    private val remoteApi = mock<ShoppingListApi>()
    private val listRepo = mock<ListRepository>()
    private val sessionService = mock<SessionService>()
    private val shoppingListStore = ShoppingListStore()
    private val analytics = mock<Analytics>()
    private val listShopAnalytics = initDummyAnalytics(analytics).listShopAnalytics

    private lateinit var service: ListServiceImpl

    @BeforeTest
    fun setUp() {
        service = ListServiceImpl(
            remoteApi = remoteApi,
            listRepo = listRepo,
            sessionService = sessionService,
            shoppingListStore = shoppingListStore,
            listShopAnalytics = listShopAnalytics
        )
    }

    private fun selectedList(id: String?) {
        everySuspend { sessionService.currentListSession() } returns ListSession(null, null, id, null, null, null)
    }

    @Test
    fun mismatchedMergeCannotReplaceLocalListOrAdvanceSyncTimestamps() = runTest {
        val local = ShoppingList.empty().copy(externalId = "111")
        selectedList(local.externalId)
        shoppingListStore.publish(local)
        everySuspend { listRepo.retrieveLocalList() } returns local
        everySuspend { remoteApi.mergeLocalListWithServer(any()) } returns local.copy(externalId = "333")

        // Strict mocks reject any unexpected repository writes or session updates.
        assertNull(service.mergeLocalWithServerList())
        assertSame(local, shoppingListStore.currentShoppingList.value)
    }

    @Test
    fun mismatchedCurrentListIsRejectedWithoutSavingOrRequestingMostRecent() = runTest {
        selectedList("111")
        everySuspend { remoteApi.retrieveListById("111") } returns ShoppingList.empty().copy(externalId = "333")
        assertNull(service.retrieveCurrentList())
    }

    @Test
    fun cancelledCurrentListRequestDoesNotFallBackToMostRecent() = runTest {
        selectedList("111")
        everySuspend { remoteApi.retrieveListById("111") } calls { throw CancellationException("Session ended") }
        assertFailsWith<CancellationException> { service.retrieveCurrentList() }
    }

    @Test
    fun missingSelectionFetchesMostRecentAndDefersWritesUntilCommit() = runTest {
        selectedList(null)
        val recent = ShoppingList.empty().copy(externalId = "222")
        everySuspend { remoteApi.retrieveMostRecentList() } returns recent
        val snapshot = shoppingListStore.coordinator.snapshot()
        val pending = requireNotNull(service.fetchCurrentList())
        assertSame(recent, pending.list)
        assertNull(shoppingListStore.currentShoppingList.value)

        val saved = Capture.slot<ShoppingList>()
        everySuspend { listRepo.saveListLocally(capture(saved)) } returns Unit
        everySuspend { sessionService.setCurrentListId("222") } returns Unit
        everySuspend { sessionService.setLocalListUpdated() } returns Unit
        shoppingListStore.coordinator.publish(snapshot, pending)
        assertSame(recent, saved.get())
        assertSame(recent, shoppingListStore.currentShoppingList.value)
    }

    @Test
    fun `when addServerList is called then remoteApi createList is invoked`() = runTest {
        val dummyId = "new-list-123"
        val payloadCapture = Capture.slot<PostShoppingList>()

        everySuspend { remoteApi.createList(capture(payloadCapture)) } returns dummyId

        val result = service.addServerList()

        assertEquals(dummyId, result)
        assertNull(payloadCapture.get().name)
    }
}
