package com.listshop.bff.ucp

import com.listshop.analytics.AnalyticsHandle
import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.SessionScopeManager
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.TagTreeStore
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ShoppingListTag
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.*
import com.listshop.bff.usecases.dashboard.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

class DashboardUCP internal constructor(
    private val userService: UserService,
    private val tagService: TagService,
    private val syncService: SyncService,
    private val shoppingListStore: ShoppingListStore,
    private val tagTreeStore: TagTreeStore,
    private val sessionScopeManager: SessionScopeManager,
    private val sdkScope: CoroutineScope,
    private val listService: ListService,
    private val analyticsHandle: AnalyticsHandle
) {
    @Throws(Exception::class)
    suspend fun logout(
        connectionStatus: ConnectionStatus
    ): LegacyBFFResult<TagTree> {
        val useCase = Logout(connectionStatus, userService, syncService, sessionScopeManager, shoppingListStore  ,tagTreeStore, analyticsHandle)
        return sdkScope.async { useCase.process() }.await()
    }

    @Throws(Exception::class)
    suspend fun createTag(
        tagName: String,
        tagType: String,
        groupId: String
    ): LegacyBFFResult<ShoppingListTag> {
        val useCase = CreateTag(
            tagName,
            tagType,
            groupId,
            tagService,
            analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }

    @Throws(Exception::class)
    suspend fun updateTag(
        tagId: String,
        tagName: String
    ): LegacyBFFResult<ShoppingListTag> {
        val useCase = UpdateTag(
            tagId,
            tagName,
            tagService,
            analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }

    @Throws(Exception::class)
    suspend fun updateUserProperty(
        key: String,
        value: String,
    ): LegacyBFFResult<Unit> {
        val useCase = UpdateUserProperty(
            key,
            value,
            userService,
            analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }


    @Throws(Exception::class)
    suspend fun deleteUser(connectionStatus: ConnectionStatus): LegacyBFFResult<Unit> {
        val useCase = DeleteUser(userService, listService, connectionStatus, syncService, analyticsHandle)
        return sessionScopeManager.execute { useCase.process() }
    }


    @Throws(Exception::class)
    suspend fun changePassword(oldPassword: String, newPassword: String): LegacyBFFResult<Unit> {
        val useCase = ChangePassword(oldPassword, newPassword, userService, analyticsHandle = analyticsHandle)
        return sessionScopeManager.execute { useCase.process() }
    }

}


