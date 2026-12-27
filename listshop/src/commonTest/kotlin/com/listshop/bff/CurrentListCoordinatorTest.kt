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
    fun cancelledSelectionReleasesCoordinatorWithoutRevivingStaleWork() = runTest {
        val before = assertNotNull(coordinator.snapshot())
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            coordinator.select("111") { awaitCancellation() }
        }
        val during = coordinator.snapshot()
        assertNull(during)
        pending.cancelAndJoin()
        assertFalse(coordinator.commit(before) { fail("Earlier work was accepted") })
        assertFalse(coordinator.commit(during) { fail("Work started during selection was accepted") })
        assertTrue(coordinator.publish(coordinator.snapshot(), PendingList(list)))
        assertSame(list, store.currentShoppingList.value)
    }
}
