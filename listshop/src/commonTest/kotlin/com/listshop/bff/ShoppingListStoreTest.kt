package com.listshop.bff

import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.services.Observables
import com.listshop.bff.services.impl.ObservablesImpl
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ShoppingListStoreTest {
    @Test
    fun startsWithoutAListAndExposesOnlyReadAccess() {
        val observables: Observables = ObservablesImpl(ShoppingListStore(), TagTreeStore())

        assertNull(observables.currentShoppingList.value)
        assertFalse(observables.currentShoppingList is MutableStateFlow<*>)
    }

    @Test
    fun existingAndNewSubscribersSeeTheLatestList() = runTest {
        val store = ShoppingListStore()
        val tagStore = TagTreeStore()
        val observables = ObservablesImpl(store, tagStore)
        val firstList = ShoppingList.empty().copy(externalId = "1")
        val secondList = ShoppingList.empty().copy(externalId = "2")
        store.publish(firstList)
        val updates = async(start = CoroutineStart.UNDISPATCHED) {
            observables.currentShoppingList.take(2).toList()
        }

        store.publish(secondList)

        assertEquals(listOf(firstList, secondList), updates.await())
        assertEquals(secondList, observables.currentShoppingList.first())
    }

    @Test
    fun publishingDoesNotAffectOtherStores() {
        val first = ShoppingListStore()
        val second = ShoppingListStore()

        first.publish(ShoppingList.empty())

        assertNull(second.currentShoppingList.value)
    }
}
