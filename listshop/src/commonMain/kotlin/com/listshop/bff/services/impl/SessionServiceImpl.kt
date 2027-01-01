package com.listshop.bff.services.impl

import com.listshop.analytics.AppInfo
import com.listshop.bff.data.model.ListInfo
import com.listshop.bff.data.model.UserInfo
import com.listshop.bff.data.session.DishSessionMemory
import com.listshop.bff.data.session.UserSession
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.db.ListInfoEntity
import com.listshop.bff.db.UserInfoEntity
import com.listshop.bff.db.UserPropertiesEntity
import com.listshop.bff.repositories.SessionInfoRepository
import com.listshop.bff.services.ListSession
import com.listshop.bff.services.SessionService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlin.time.Duration.Companion.days

class SessionServiceImpl internal constructor(
    private val sessionRepo: SessionInfoRepository,
    val appInfo: AppInfo
) : SessionService {
    private var _userSession: UserSession? = null
    private var _listSession: ListSession? = null
    private var _dishSessionMemory: DishSessionMemory? = null
    private val mutex = Mutex()

    override suspend fun currentUserSession(): UserSession = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (_userSession != null) {
                return@withLock _userSession!!
            }
            refreshOrInitializeUserSession()
            _userSession!!
        }
    }

    override suspend fun currentListSession(): ListSession = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (_listSession != null) {
                return@withLock _listSession!!
            }
            refreshOrInitializeListSession()
            _listSession!!
        }
    }

    override suspend fun currentDishMemory(): DishSessionMemory = withContext(Dispatchers.Default) {
        mutex.withLock {
            getOrCreateDishMemoryInternal()
        }
    }

    override suspend fun updateSessionOnLogin(token: String, userName: String) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userInfo = getUserInfo()
            val now = Clock.System.now()
            userInfo.userToken = token
            userInfo.userLastSeen = now.toString()
            userInfo.userLastSignedIn = now.toString()
            userInfo.userName = userName
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun updateSessionOnLogout() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userName = getUserInfo().userName
            clearSessionDataLocked()
            val userInfo = getUserInfo()
            userInfo.userName = userName
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun updateSessionOnUserDeletion() = withContext(Dispatchers.Default) {
        mutex.withLock {
            clearSessionDataLocked()
            val userInfo = getUserInfo()
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    private fun getOrCreateDishMemoryInternal(): DishSessionMemory {
        if (_dishSessionMemory == null) {
            _dishSessionMemory = DishSessionMemory()
        }
        return _dishSessionMemory!!
    }


    override fun currentAppInfo(): AppInfo {
        return appInfo
    }

    override suspend fun setUserToken(token: String?) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userInfo = getUserInfo()
            userInfo.userToken = token
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun setUserName(name: String) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userInfo = getUserInfo()
            userInfo.userName = name
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun setUserLastSeenToNow() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userInfo = getUserInfo()
            val now = Clock.System.now()
            userInfo.userLastSeen = now.toString()
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun setUserLastSignedInToNow() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userInfo = getUserInfo()
            val now = Clock.System.now()
            userInfo.userLastSignedIn = now.toString()
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun setUserCreatedOnServerToNow() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val userInfo = getUserInfo()
            val now = Clock.System.now()
            userInfo.userCreatedOnServer = now.toString()
            updateUserInfo(userInfo)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun setLookupDataLastSyncedToNow() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val listInfo = getListInfo()
            val now = Clock.System.now()
            listInfo.lookupDataLastSynced = now.toString()
            updateListInfo(listInfo)
            refreshOrInitializeListSession()
        }
    }

    override suspend fun setCurrentListId(listId: String) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val listInfo = getListInfo()
            val resetLocalChanged = listInfo.serverListId != listId
            listInfo.serverListId = listId
            if (resetLocalChanged) {
                val tenYearsAgo = Clock.System.now().minus(3650.days)
                listInfo.localListUpdated = tenYearsAgo.toString()
            }
            updateListInfo(listInfo)
            refreshOrInitializeListSession()
        }
    }

    override suspend fun setLocalListUpdated(updateString: String) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val listInfo = getListInfo()
            listInfo.localListUpdated = updateString
            updateListInfo(listInfo)
            refreshOrInitializeListSession()
        }
    }

    override suspend fun setUserProperty(property: String, saveValue: String) = withContext(Dispatchers.Default) {
        mutex.withLock {
            sessionRepo.createOrReplaceUserProperty(property, saveValue)
            refreshOrInitializeUserSession()
        }
    }

    override suspend fun setUserProperties(propertyMap: Map<String, String>) = withContext(Dispatchers.Default) {
        mutex.withLock {
            sessionRepo.replaceUserProperties(propertyMap)
            refreshOrInitializeUserSession()
        }
    }


    override suspend fun setLocalListUpdated() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val listInfo = getListInfo()
            listInfo.localListUpdated = Clock.System.now().toString()
            updateListInfo(listInfo)
            refreshOrInitializeListSession()
        }
    }

    override suspend fun setLocalLastSynced() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val listInfo = getListInfo()
            listInfo.localLastSynced = Clock.System.now().toString()
            updateListInfo(listInfo)
            refreshOrInitializeListSession()
        }
    }

    override suspend fun setServerListLastSynced() = withContext(Dispatchers.Default) {
        mutex.withLock {
            val listInfo = getListInfo()
            listInfo.serverListLastSynced = Clock.System.now().toString()
            updateListInfo(listInfo)
            refreshOrInitializeListSession()
        }
    }

    override suspend fun clearSessionData() = withContext(Dispatchers.Default) {
        mutex.withLock {
            clearSessionDataLocked()
            refreshOrInitializeUserSession()
        }
    }


    private suspend fun clearSessionDataLocked() {
        clearUserInfo()
        clearListInfo()
        clearUserProperties()
    }

    private suspend fun clearUserProperties() {
        sessionRepo.deleteAllUserProperties()
    }

    private suspend fun clearListInfo() {
        sessionRepo.deleteListInfo()
        _listSession = null
    }


    private suspend fun getUserInfo(): UserInfo {
        val userInfoEntity = getOrCreateUserInfoEntity()
        return UserInfo.create(userInfoEntity)
    }

    private suspend fun getListInfo(): ListInfo {
        val listInfoEntity = getOrCreateListInfoEntity()
        return ListInfo.create(listInfoEntity)
    }

    private suspend fun updateUserInfo(userInfo: UserInfo): UserInfo {
        sessionRepo.updateUserInfo(userInfo)
        return getUserInfo()
    }

    private suspend fun updateListInfo(listInfo: ListInfo): ListInfo {
        sessionRepo.updateListInfo(listInfo)
        return getListInfo()
    }

    private suspend fun getOrCreateUserInfoEntity(): UserInfoEntity {
        var userInfo = sessionRepo.getUserInfo()
        if (userInfo != null) {
            return userInfo
        }
        userInfo = sessionRepo.createUserInfo()
        return userInfo!!
    }

    private suspend fun clearUserInfo() {
        sessionRepo.deleteUserInfo()
        _userSession = null
    }

    private suspend fun getOrCreateListInfoEntity(): ListInfoEntity {
        var listInfo = sessionRepo.getListInfo()
        if (listInfo != null) {
            return listInfo
        }
        listInfo = sessionRepo.createListInfo()
        return listInfo!!
    }


    private suspend fun getUserPropertiesAsMap(): Map<String, String> {
        val properties: List<UserPropertiesEntity> = sessionRepo.getUserProperties()
        if (properties.isNullOrEmpty()) {
            return emptyMap()
        }

        return properties
            .filter { it.key != null }
            .filter { it.property_value != null }
            .map { it.key!! to it.property_value!! }.toMap()
    }

    private suspend fun refreshOrInitializeUserSession() {
        val userInfo = getOrCreateUserInfoEntity()
        val listInfo = getOrCreateListInfoEntity()
        val dishMemory = getOrCreateDishMemoryInternal()
        val userProperties = getUserPropertiesAsMap()
        val sessionState = determineUserSessionState(userInfo, listInfo)
        _userSession = UserSession(
            userInfo.userName,
            userInfo.userToken,
            userInfo.userLastSeen,
            userInfo.userLastSignedIn,
            sessionState,
            userProperties,
            dishMemory,
            appInfo.clientVersion ?: "unknown",
            appInfo.buildNumber ?: "unknown",
            appInfo.baseUrl
        )

    }


    private suspend fun refreshOrInitializeListSession() {
        val listInfo = getOrCreateListInfoEntity()
        _listSession = ListSession(
            lastInternalUpdate = listInfo.lastInternalUpdate,
            localListUpdated = listInfo.localListUpdated,
            serverListId = listInfo.serverListId,
            lookupDataLastSynced = listInfo.lookupDataLastSynced,
            localLastSynced = listInfo.localLastSynced,
            serverListLastSynced = listInfo.serverListLastSynced
        )

    }

    private fun determineUserSessionState(userInfo: UserInfoEntity, listInfo: ListInfoEntity): UserSessionState {
        if (userInfo.userName != null && userInfo.userToken != null) {
            return UserSessionState.User
        }
        if (userInfo.userName != null) {
            return UserSessionState.UserLoggedOut
        }
        if (listInfo.localListUpdated != null) {
            return UserSessionState.Anon
        }
        return UserSessionState.AnonNoList
    }
}
