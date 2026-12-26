package com.listshop.bff.usecases.dashboard

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.data.bff.BFFErrorSubtype
import com.listshop.bff.data.bff.BFFErrorType
import com.listshop.bff.data.bff.LegacyBFFError
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ShoppingListTag
import com.listshop.bff.services.TagService

class CreateTag(
    private val tagName: String,
    private val tagType: String,
    private val parentId: String,
    private val tagService: TagService,
    private val analyticsHandle: AnalyticsHandle
) {
    suspend fun process(): LegacyBFFResult<ShoppingListTag> {
        analyticsHandle.debug("CreateTag - begin use case")
        if (tagName.isBlank() || tagType.isBlank() || parentId.isBlank()) {
            val bfferror =
                LegacyBFFError(
                    BFFErrorType.VALIDATION,
                    BFFErrorSubtype.INVALID_INPUT,
                    "name, type or parentId is blank"
                )
            return LegacyBFFResult.Failure(bfferror)
        }
        try {
            val newTag = tagService.createTag(tagName, parentId, tagType)
            analyticsHandle.debug("CreateTag - end use case")
            return LegacyBFFResult.Success(newTag)
        } catch (e: Exception) {
            analyticsHandle.listShopAnalytics.error("Error while creating tag")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }

    }

}
