package com.listshop.bff.repositories

import com.listshop.bff.data.remote.ApiLayout
import com.listshop.bff.data.remote.ApiLayoutCategory
import com.listshop.bff.data.remote.ApiTag

interface LayoutRepository {
    suspend fun replaceLayoutsLocally(layouts: List<ApiLayout>)
    suspend fun saveLayoutLocally(layout: ApiLayout)
    suspend fun clearLayoutDataLocally()
    suspend fun saveCategoryMappingLocally(tag: ApiTag, category: ApiLayoutCategory)
    suspend fun isProvisioned(): Boolean

}
