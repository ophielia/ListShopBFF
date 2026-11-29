package com.listshop.bff.repositories

import com.listshop.bff.data.model.ListInfo
import com.listshop.bff.data.model.UserInfo
import com.listshop.bff.db.ListInfoEntity
import com.listshop.bff.db.UserInfoEntity
import com.listshop.bff.db.UserPropertiesEntity


interface SessionInfoRepository {
    suspend fun getUserInfo(): UserInfoEntity?
    suspend fun createUserInfo(): UserInfoEntity?
    suspend fun updateUserInfo(userInfo: UserInfo)
    suspend fun getListInfo(): ListInfoEntity?
    suspend fun createListInfo(): ListInfoEntity?
    suspend fun updateListInfo(listInfo: ListInfo)
    suspend fun getUserProperties(): List<UserPropertiesEntity>
    suspend fun createOrReplaceUserProperty(key: String, value: String)
    suspend fun replaceUserProperties(propertyMap: Map<String, String>)
    suspend fun deleteUserInfo()
    suspend fun deleteListInfo()
    suspend fun deleteAllUserProperties()
}
