package com.listshop.bff.client.usecases.dashboard

import com.listshop.analytics.Analytics
import com.listshop.analytics.AppInfo
import com.listshop.analytics.ClientType
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.TestServiceLocator
import com.listshop.bff.data.bff.AuthenticationFailure
import com.listshop.bff.data.bff.BFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.AuthenticationState
import com.listshop.bff.services.RestrictionReason
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.OfflineReason
import com.listshop.bff.test.server.TestDispatcherBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import java.util.concurrent.TimeUnit
import kotlin.test.*

class DeleteUserTest {

    private val mockWebServer = MockWebServer()

    private val locatorDelegate = lazy {
        val analytics = initDummyAnalytics(object : Analytics {
            override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) = Unit
        })
        val appInfo = AppInfo(
            baseUrl = mockWebServer.url("").toString().trimEnd('/'),
            name = "name",
            model = "model",
            os = "os",
            osVersion = "osVersion",
            clientType = ClientType.IOS,
            clientVersion = "clientVersion",
            buildNumber = "buildNumber",
            deviceId = "deviceId"
        )

        TestServiceLocator(analytics, appInfo).apply {
            setConnectivity(ConnectivityState.Online)
        }
    }
    private val locator by locatorDelegate

    @BeforeTest
    fun setUp() {
        mockWebServer.start()
        mockWebServer.dispatcher = TestDispatcherBuilder("dashboard/deleteUser")
            .withConfigFile("postDeleteUser.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()
    }

    @AfterTest
    fun shutDown() {
        try {
            if (locatorDelegate.isInitialized()) {
                locator.close()
                locator.sqlDriver.close()
                locator.databaseFile.delete()
            }
        } finally {
            mockWebServer.shutdown()
        }
    }

    private val db get() = locator.testDBHelper

    @Test
    fun `deleting a user calls the API and refreshes shared data`(): Unit = runBlocking {
        db.setUser(db.standardUser())

        assertEquals(BFFResult.Success(Unit), locator.dashboardUCP.deleteUser(ConnectionStatus.Online))

        val requests = List(mockWebServer.requestCount) {
            val request = assertNotNull(mockWebServer.takeRequest(1, TimeUnit.SECONDS))
            "${request.method} ${request.path}"
        }
        assertEquals(listOf("DELETE /user", "GET /v2/tag", "GET /v2/layout/default"), requests)
    }

    @Test
    fun `deleting a user requires a login`(): Unit = runBlocking {
        val result = locator.dashboardUCP.deleteUser(ConnectionStatus.Online)

        assertEquals(BFFResult.Failure(BFFError.AccessDenied(RestrictionReason.LoginRequired)), result)
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `offline deletion preserves the signed in user`(): Unit = runBlocking {
        val user = db.standardUser()
        db.setUser(user)
        locator.setConnectivity(ConnectivityState.Offline(OfflineReason.NoNetwork))

        val result = locator.dashboardUCP.deleteUser(ConnectionStatus.Offline)

        assertEquals(BFFResult.Failure(BFFError.Authentication(AuthenticationFailure.Offline)), result)
        assertEquals(0, mockWebServer.requestCount)
        assertEquals(user.userToken, db.currentUserInfo().single().userToken)
    }

    @Test
    fun `deleting a user clears the session`(): Unit = runBlocking {
        db.setUser(db.standardUser())
        db.setListInfo(db.standardListInfo())

        assertEquals(BFFResult.Success(Unit), locator.dashboardUCP.deleteUser(ConnectionStatus.Online))

        assertEquals(AuthenticationState.Anonymous, locator.application.state.value.authentication)
        val user = db.currentUserInfo().single()
        assertNull(user.userName)
        assertNull(user.userToken)
        assertNull(db.currentListInfo().single().serverListId)
    }
}
