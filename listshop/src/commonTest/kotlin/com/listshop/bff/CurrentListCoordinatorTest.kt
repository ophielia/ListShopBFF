package com.listshop.bff

import com.listshop.bff.data.model.ShoppingList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CurrentListCoordinatorTest {
    private val store = ShoppingListStore()
    private val coordinator = store.coordinator
    private val list = ShoppingList.empty().copy(externalId = "111")

    @Test
    fun startupCanCommitDuringFetchButCannotOverwriteSuccessfulSelection() = runTest {
        val snapshot = coordinator.committedSnapshot()
        val response = CompletableDeferred<PendingList>()
        val selection = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { response.await() }
        }
        val startup = list.copy(externalId = "222")
        var saved: ShoppingList? = null
        assertTrue(coordinator.publish(snapshot, PendingList(startup) { saved = startup }))
        assertSame(startup, saved)
        assertSame(startup, store.currentShoppingList.value)
        assertFalse(selection.isCompleted)

        response.complete(PendingList(list) { saved = list })
        assertTrue(selection.await())
        assertFalse(coordinator.commit(snapshot) { fail("Stale result was committed") })
        assertSame(list, saved)
        assertSame(list, store.currentShoppingList.value)
    }

    @Test
    fun clearInvalidatesBothStartupAndPendingSelection() = runTest {
        val response = CompletableDeferred<PendingList>()
        val selection = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { response.await() }
        }
        val snapshot = coordinator.committedSnapshot()
        coordinator.clear()
        assertFalse(coordinator.publish(snapshot, PendingList(list)))
        response.complete(PendingList(list))
        assertFalse(selection.await())
        assertNull(store.currentShoppingList.value)
    }

    @Test
    fun selectionReturningDuringDeletionCannotRestoreTheList() = runTest {
        val previous = list.copy(externalId = "222")
        var persisted: ShoppingList? = previous
        store.publish(previous)
        val response = CompletableDeferred<PendingList>()
        val selection = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { response.await() }
        }

        coordinator.clear {
            persisted = null
            response.complete(PendingList(list) { persisted = list })
            testScheduler.runCurrent()
            assertFalse(selection.isCompleted, "Selection must wait for cleanup to release the lock")
        }

        assertFalse(selection.await())
        assertNull(persisted)
        assertNull(store.currentShoppingList.value)
    }

    @Test
    fun repeatedSelectionOfSameIdRejectsOlderContents() = runTest {
        val delayed = CompletableDeferred<PendingList>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { delayed.await() }
        }
        val newer = list.copy(name = "Updated")
        assertTrue(coordinator.select("111") { PendingList(newer) })
        delayed.complete(PendingList(list) { fail("Stale list was persisted") })
        assertFalse(first.await())
        assertSame(newer, store.currentShoppingList.value)
    }

    @Test
    fun failedNewerSelectionDoesNotReinstateEarlierRequest() = runTest {
        val previous = list.copy(externalId = "222")
        store.publish(previous)
        val delayed = CompletableDeferred<PendingList>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { delayed.await() }
        }
        assertFalse(coordinator.select("333") { PendingList(list) })
        delayed.complete(PendingList(list) { fail("Superseded list was persisted") })
        assertFalse(first.await())
        assertSame(previous, store.currentShoppingList.value)
        assertNotNull(coordinator.snapshot())
    }

    @Test
    fun cancelledSelectionPreservesCommittedGeneration() = runTest {
        val before = assertNotNull(coordinator.snapshot())
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { awaitCancellation() }
        }
        val during = coordinator.snapshot()
        assertNull(during)
        pending.cancelAndJoin()
        assertSame(before, coordinator.snapshot())
        assertFalse(coordinator.commit(during) { fail("Work started during selection was accepted") })
        assertTrue(coordinator.publish(coordinator.snapshot(), PendingList(list)))
        assertSame(list, store.currentShoppingList.value)
    }
}
