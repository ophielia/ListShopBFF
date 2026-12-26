package com.listshop.bff.services.impl

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.listshop.analytics.AppInfo
import com.listshop.analytics.ListShopAnalytics
import com.listshop.bff.data.remote.ApiTag
import com.listshop.bff.remote.LayoutApi
import com.listshop.bff.repositories.LayoutRepository
import com.listshop.bff.services.LayoutService
import com.listshop.bff.services.SessionService

class LayoutServiceImpl internal constructor(
    private val layoutApi: LayoutApi,
    private val layoutRepo: LayoutRepository,
    private val sessionService: SessionService,
    val appInfo: AppInfo,
    val listShopAnalytics: ListShopAnalytics
) : LayoutService {

    override suspend fun retrieveLayoutsAndSaveLocally() = withContext(Dispatchers.Default) {
        val userLayouts = layoutApi.retrieveAllLayouts()
        if (userLayouts.isNullOrEmpty()) return@withContext

        layoutRepo.replaceLayoutsLocally(userLayouts)
    }

    override suspend fun updateLayoutInformationForTag(newTag: ApiTag) = withContext(Dispatchers.Default) {
        if (newTag.externalId == null  ) {
            return@withContext
        }

        // get category for tag
        val category = layoutApi.retrieveLayoutForTag(newTag.externalId )
        layoutRepo.saveCategoryMappingLocally(newTag, category)
    }

    override suspend fun isProvisioned(): Boolean = withContext(Dispatchers.Default) {
        layoutRepo.isProvisioned()
    }

}

