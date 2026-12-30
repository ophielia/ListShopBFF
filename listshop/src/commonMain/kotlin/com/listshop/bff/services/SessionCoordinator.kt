package com.listshop.bff.services

import com.listshop.bff.CurrentListCoordinator

internal interface SessionCoordinator {
    suspend fun restoreSession(snapshot: CurrentListCoordinator.Snapshot, online: Boolean)
    suspend fun signIn(userName: String, password: String)
    suspend fun signUp(userName: String, password: String)
    suspend fun logout()
    suspend fun deleteAccount()
}
