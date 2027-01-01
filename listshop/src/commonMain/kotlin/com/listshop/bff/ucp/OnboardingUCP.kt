package com.listshop.bff.ucp

import com.listshop.bff.SessionScopeManager
import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.ListShopAnalytics
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.data.state.TransitionViewState
import com.listshop.bff.services.*
import com.listshop.bff.usecases.onboarding.CheckUserNameTaken
import com.listshop.bff.usecases.onboarding.RequestPasswordReset
import com.listshop.bff.usecases.onboarding.SignIn
import com.listshop.bff.usecases.onboarding.SignUp
import com.listshop.bff.usecases.system.LegacySystemGetLaunchScreen
import com.listshop.bff.usecases.system.SystemInitializeClient

class OnboardingUCP internal constructor(
    private val sessionScopeManager: SessionScopeManager,
    private val sessionService: SessionService,
    private val listService: ListService,
    private val userService: UserService,
    private val syncService: SyncService,
    private val shoppingListStore: ShoppingListStore,
    private val sessionCoordinator: SessionCoordinator,
    private val analyticsHandle: AnalyticsHandle
) {

    @Throws(Exception::class)
    suspend fun legacySystemGetLaunchScreen(connectionStatus: ConnectionStatus): LegacyBFFResult<TransitionViewState> {
        val useCase = LegacySystemGetLaunchScreen(connectionStatus, sessionService, userService, listService)
        return sessionScopeManager.execute { useCase.process() }
    }


    @Throws(Exception::class)
    suspend fun systemInitializeClient(connectionStatus: ConnectionStatus): LegacyBFFResult<TagTree> {
        val useCase = SystemInitializeClient(
            connectionStatus = connectionStatus,
            sessionService = sessionService,
            syncService = syncService,
            listService = listService,
            shoppingListStore = shoppingListStore,
            analyticsHandle = analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }

    @Throws(Exception::class)
    suspend fun signIn(
        userName: String,
        password: String
    ): BFFResult<Unit> {
        val useCase =
            SignIn(userName, password,  sessionCoordinator, analyticsHandle)
        return useCase.process()
    }

    @Throws(Exception::class)
    suspend fun signUp(
        userName: String,
        password: String,
        connectionStatus: ConnectionStatus
    ): LegacyBFFResult<Pair<TransitionViewState, TagTree>> {
        val useCase =
            SignUp(userName, password, connectionStatus, userService, syncService, listService, analyticsHandle)
        return useCase.process()
    }

    @Throws(Exception::class)
    suspend fun checkUserNameTaken(userName: String): LegacyBFFResult<Boolean> {
        val useCase = CheckUserNameTaken(userName, userService, analyticsHandle = analyticsHandle)
        return useCase.process()
    }


    @Throws(Exception::class)
    suspend fun requestPasswordReset(userName: String): LegacyBFFResult<Unit> {
        val useCase = RequestPasswordReset(userName, userService, analyticsHandle = analyticsHandle)
        return useCase.process()
    }
}


