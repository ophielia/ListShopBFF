package com.listshop.bff.services

import com.listshop.analytics.AppInfo
import com.listshop.bff.data.session.DishSessionMemory
import com.listshop.bff.data.session.UserSession

interface SessionService {
    suspend fun currentUserSession(): UserSession
    fun currentAppInfo(): AppInfo
    suspend fun updateSessionOnLogin(token: String, userName: String)
    suspend fun updateSessionOnLogout()
    suspend fun updateSessionOnUserDeletion()
    suspend fun setUserToken(token: String?)
    suspend fun setUserName(name: String)
    suspend fun setUserLastSeenToNow()
    suspend fun setUserLastSignedInToNow()
    suspend fun setUserCreatedOnServerToNow()
    suspend fun setLookupDataLastSyncedToNow()
    suspend fun setCurrentListId(listId: String)
    suspend fun setLocalListUpdated(updateString: String)
    suspend fun setLocalListUpdated()
    suspend fun setLocalLastSynced()
    suspend fun setServerListLastSynced()
    suspend fun currentListSession(): ListSession
    suspend fun setUserProperty(property: String, saveValue: String)
    suspend fun setUserProperties(propertyMap: Map<String, String>)
    suspend fun clearSessionData()
    suspend fun currentDishMemory(): DishSessionMemory
}
