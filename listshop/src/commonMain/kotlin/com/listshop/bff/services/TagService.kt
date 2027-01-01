package com.listshop.bff.services

import com.listshop.bff.data.model.ShoppingListTag
import com.listshop.bff.data.model.Tag

interface TagService {
    suspend fun retrieveTagsAndSaveLocally()
    suspend fun buildTagTree(): TagTree
    suspend fun clearCurrentTagTree()
    suspend fun createTag(tagName: String, parentId: String, tagType: String): ShoppingListTag
    suspend fun clearUserTags()
    suspend fun updateTag(tagId: String, tagName: String): ShoppingListTag
    suspend fun searchTags(fragment: String, tagTypes: List<String>, excludeGroups: Boolean): List<Tag>
    suspend fun isProvisioned(): Boolean


}
