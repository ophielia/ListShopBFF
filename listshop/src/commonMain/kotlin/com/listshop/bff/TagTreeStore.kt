package com.listshop.bff

import com.listshop.bff.services.TagTree
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class TagTreeStore {
    private val currentTree = MutableStateFlow<TagTree?>(null)
    val currentTagTree = currentTree.asStateFlow()

    fun publish(tagTree: TagTree?) {
        currentTree.value = tagTree
    }
}
