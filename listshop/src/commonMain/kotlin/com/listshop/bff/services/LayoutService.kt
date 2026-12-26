package com.listshop.bff.services

import com.listshop.bff.data.remote.ApiTag

interface LayoutService {
    suspend fun retrieveLayoutsAndSaveLocally()
    suspend fun updateLayoutInformationForTag(newTag: ApiTag)
    suspend fun isProvisioned(): Boolean
}
