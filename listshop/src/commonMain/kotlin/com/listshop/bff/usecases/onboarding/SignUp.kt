package com.listshop.bff.usecases.onboarding

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.data.bff.BFFErrorSubtype
import com.listshop.bff.data.bff.BFFErrorType
import com.listshop.bff.data.bff.LegacyBFFError
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ListShoppingList
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.data.state.TransitionViewState
import com.listshop.bff.exceptions.BadParameterException
import com.listshop.bff.exceptions.OfflineException
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.TagTree
import com.listshop.bff.services.UserService

class SignUp internal constructor(
    private val userName: String,
    private val password: String,
    private val connectionStatus: ConnectionStatus,
    private val userService: UserService,
    private val syncService: SyncService,
    private val listService: ListService,
    private val analyticsHandle: AnalyticsHandle
) {

    suspend fun process(): LegacyBFFResult<Pair<TransitionViewState, TagTree>> {
        // validate input
        analyticsHandle.debug("SignUp - begin use case")
        try {
            checkOnlineStatus()
            checkParameters()
        } catch (e: Exception) {
            analyticsHandle.listShopAnalytics.error("parameters invalid or offline")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }

        // signup user - (setting all session stuff in method)
        try {
            userService.signUpUser(userName, password)
        } catch (exception: Exception) {
            analyticsHandle.listShopAnalytics.error("call to signup failed")
            return LegacyBFFResult.Failure(rawErrorFromException(exception))
        }

        // (skipping statistics - for now)

        var shoppingList: ShoppingList?
        try {
            // merge local list with server
            // the server list was created with the user - now we'll "upload" the
            // local list (if there is one)
            shoppingList = listService.mergeLocalWithServerList()
        } catch (e: Exception) {
            // if we fail here, it's because the merge with the server failed, but
            // we know that the list was created on the server, so we can continue with the local list
            analyticsHandle.listShopAnalytics.error("merging the list failed")
            shoppingList = listService.retrieveLocalList()
            if (shoppingList == null || shoppingList.externalId == null) {
                // this is an error - the user has to have a list
                val bfferror = LegacyBFFError(
                    BFFErrorType.DATABASE,
                    BFFErrorSubtype.DATA_NOT_FOUND,
                    "error after signing up, list retrieval failed"
                )
                return LegacyBFFResult.Failure(bfferror)
            }
        }
        var tagTree: TagTree = TagTree()
        var listOfLists = listOf<ShoppingList>()
        try {
            // get list of lists
            listOfLists = listService.retrieveListOfLists()


            // sync local data
            val tagTree = syncService.syncLookupData(connectionStatus)

            // return tag tree, list, and list of lists
            val wrappedLists = ListShoppingList(listOfLists)
            val viewState = TransitionViewState.ListScreen(shoppingList ?: ShoppingList.empty(), wrappedLists)
            analyticsHandle.debug("SignUp - end use case")
            return LegacyBFFResult.Success(Pair(viewState, tagTree))
        } catch (e: Exception) {
            // we're swallowing errors here - the main thing is that the
            // user was created
            analyticsHandle.listShopAnalytics.error("processing post sign up failed, returning empty lists")
            val wrappedLists = ListShoppingList(listOfLists)
            val viewState = TransitionViewState.ListScreen(shoppingList ?: ShoppingList.empty(), wrappedLists)
            return LegacyBFFResult.Success(Pair(viewState, tagTree))

        }
    }

    private fun checkParameters() {
        if (userName.isBlank() || password.isBlank()) {
            throw BadParameterException("userName or password is blank")
        }
        if (userName.length > 255) {
            throw BadParameterException("userName too long")
        }
        if (password.length > 255) {
            throw BadParameterException("password too long")
        }
    }

    private fun checkOnlineStatus() {
        if (connectionStatus != ConnectionStatus.Online) {
            throw OfflineException("User cannot signup while offline")
        }
    }
}
