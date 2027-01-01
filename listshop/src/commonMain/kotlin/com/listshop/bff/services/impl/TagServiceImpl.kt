package com.listshop.bff.services.impl

import com.listshop.bff.sessionCommit
import com.listshop.analytics.AppInfo
import com.listshop.analytics.ListShopAnalytics
import com.listshop.bff.TagTreeStore
import com.listshop.bff.data.model.ShoppingListTag
import com.listshop.bff.data.model.Tag
import com.listshop.bff.data.model.TagType
import com.listshop.bff.data.remote.PostApiTag
import com.listshop.bff.data.remote.PutApiTag
import com.listshop.bff.db.TagEntity
import com.listshop.bff.exceptions.InternalDataException
import com.listshop.bff.exceptions.LoggedOutException
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.remote.TagApi
import com.listshop.bff.repositories.TagRepository
import com.listshop.bff.services.LayoutService
import com.listshop.bff.services.SessionService
import com.listshop.bff.services.TagService
import com.listshop.bff.services.TagTree
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TagServiceImpl internal constructor(

    private val tagApi: TagApi,
    private val tagRepo: TagRepository,
    private val tagTreeStore: TagTreeStore,
    private val layoutService: LayoutService,
    private val sessionService: SessionService,
    val appInfo: AppInfo,
    val listShopAnalytics: ListShopAnalytics? = null
) : TagService {

    override suspend fun retrieveTagsAndSaveLocally() = withContext(Dispatchers.Default) {
        // get the list of api tags
        val apiTags = tagApi.retrieveApiTags()

        // clear all current api tags
        sessionCommit { tagRepo.replaceTagsLocally(apiTags) }
    }

    override suspend fun buildTagTree(): TagTree = withContext(Dispatchers.Default) {
        val typesForTreeAsStrings = TagType.entries.map { it.display }
        // get the saved tags
        val lookups = tagRepo.findTagsByTypes(typesForTreeAsStrings)
        if (lookups.isEmpty()) {
            throw NonProvisionedException("No tags available in storage")
        }
        val tagTree = TagTree(lookups)

        tagTree
    }

    override suspend fun clearCurrentTagTree(): Unit = withContext(Dispatchers.Default) {
        tagRepo.clearLocalUserTags()
        tagTreeStore.publish(null)
    }
    override suspend fun createTag(
        tagName: String,
        parentId: String,
        tagType: String
    ): ShoppingListTag = withContext(Dispatchers.Default) {
        // if user isn't logged in, stop everything right here
        checkUserLoggedIn()

        // create payload from parameters
        val postApiTag = PostApiTag(
            name = tagName,
            parentId = parentId,
            tagType = tagType
        )
        // call api
        val newTagId = tagApi.createTag(postApiTag)

        // retrieve new tag
        val newTag = tagApi.retrieveTag(newTagId)

        // save tag locally
        sessionCommit { tagRepo.insertApiTagsLocally(listOf(newTag)) }
        // get layout information for tag
        layoutService.updateLayoutInformationForTag(newTag)

        ShoppingListTag.create(newTag, true)
    }

    override suspend fun updateTag(tagId: String, tagName: String): ShoppingListTag = withContext(Dispatchers.Default) {
        // if user isn't logged in, stop everything right here
        checkUserLoggedIn()
        // get parent id
        val originalTag = getOriginalTagFromLocal(tagId)
        val parentId = originalTag.parentId ?: ""
        if (parentId.isEmpty()) {
            throw InternalDataException("Parent id not found for tag $tagId")
        }
        // create payload from parameters
        val putApiTag = PutApiTag(name = tagName)
        // call api
        tagApi.updateTag(tagId, putApiTag)

        // retrieve tag
        val updatedTag = tagApi.retrieveTag(tagId)
        // set parentid in tag (workaround, while endpoint still isnt returning parent id for single tag
        updatedTag.parentId = parentId

        // save tag locally
        sessionCommit { tagRepo.updateApiTagLocally(tagId, tagName) }

        // reload user layouts
        //MM - once we have an endpoint, we can change this so that we only add the tag to the layout
        // AND / OR - change this so that it runs in the background
        // fixing this - LS-2323
        layoutService.retrieveLayoutsAndSaveLocally()

        ShoppingListTag.create(updatedTag, true)
    }

    override suspend fun isProvisioned(): Boolean = withContext(Dispatchers.Default) {
        tagRepo.isProvisioned()
    }

    override suspend fun searchTags(
        fragment: String,
        tagTypes: List<String>,
        excludeGroups: Boolean
    ): List<Tag> = withContext(Dispatchers.Default) {
        val lowerCaseFragment = fragment.lowercase()
        val tagEntities = tagRepo.searchTags(lowerCaseFragment, tagTypes, excludeGroups)
        tagEntities.map { Tag.create(it) }
    }

    private suspend fun getOriginalTagFromLocal(tagId: String): TagEntity {
        try {
            return tagRepo.retrieveTagLocally(tagId)
        } catch (e: Exception) {
            throw InternalDataException("Tag $tagId not found locally")
        }

    }

    private suspend fun checkUserLoggedIn() {
        if (sessionService.currentUserSession().userToken == null) {
            throw LoggedOutException("User cannot perform tag operation when not user is not logged in")
        }
    }

    override suspend fun clearUserTags() = withContext(Dispatchers.Default) {
        tagRepo.clearLocalUserTags()
    }
}
