package com.listshop.bff

import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.model.TagTreeNodeType
import com.listshop.bff.services.TagTree
import com.listshop.bff.services.TestUtils
import com.listshop.bff.services.impl.ObservablesImpl
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame

class TagTreeStoreTest {
    private val trees = TagTreeStore()
    private val lists = ShoppingListStore()
    private val observables = ObservablesImpl(lists, trees)

    private fun tree(tagName: String = "apples") = TagTree(
        listOf(
            TestUtils.buildTagEntity("fruit", 1, 0, true),
            TestUtils.buildTagEntity(tagName, 2, 1, false)
        )
    )

    @Test
    fun startsEmptyAndExposesOnlyReadAccess() {
        assertNull(observables.tagTree.value)
        assertFalse(observables.tagTree is MutableStateFlow<*>)
    }

    @Test
    fun existingAndLateSubscribersReceiveThePublishedTree() = runTest {
        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            observables.tagTree.first { it != null }
        }
        val published = tree()
        trees.publish(published)

        assertSame(published, waiting.await())
        assertSame(published, observables.tagTree.first())
    }

    @Test
    fun replacingTreePreservesPreviouslyObservedContent() = runTest {
        trees.publish(tree("apples"))
        val previous = observables.tagTree.first()!!
        val retainedTag = previous.contentList("1").single()

        trees.publish(tree("pears"))

        assertEquals("pears", observables.tagTree.first()!!.contentList("1").single().name)
        assertEquals("apples", previous.contentList("1").single().name)
        assertEquals("apples", retainedTag.name)
    }

    @Test
    fun changingSourceListAfterConstructionPreservesTreeMembership() {
        val source = mutableListOf(
            TestUtils.buildTagEntity("fruit", 1, 0, true),
            TestUtils.buildTagEntity("apples", 2, 1, false)
        )
        trees.publish(TagTree(source))
        source.clear()
        source.add(TestUtils.buildTagEntity("pears", 3, 0, false))

        val published = observables.tagTree.value!!
        assertEquals(listOf("1", "2"), published.contentList("0").map { it.id }.sorted())
        assertEquals(listOf("2"), published.contentList("1").map { it.id })
    }

    @Test
    fun filteredAndAbbreviatedQueriesPreserveTheFullHierarchy() {
        val published = tree()
        trees.publish(published)
        val groups = published.contentList("0", nodeType = TagTreeNodeType.GROUPS_ONLY)
        assertEquals("1", groups.single().id)
        assertEquals("-1", published.contentList("0", abbreviatedTo = 1).last().id)

        val current = observables.tagTree.value!!
        assertEquals(listOf("1", "2"), current.contentList("0").map { it.id }.sorted())
        assertEquals("2", current.contentList("1").single().id)
    }

    @Test
    fun switchingListsKeepsThePublishedTree() {
        val published = tree()
        trees.publish(published)
        for (id in listOf("A", "B", "A")) {
            lists.publish(ShoppingList.empty().copy(externalId = id))
            assertEquals(id, observables.currentShoppingList.value?.externalId)
            assertSame(published, observables.tagTree.value)
            assertEquals("apples", published.contentList("1").single().name)
        }
    }
}
