package com.listshop.bff.client.usecases.dashboard

import com.listshop.analytics.*
import com.listshop.bff.TestDatabaseHelper
import com.listshop.bff.TestServiceLocator
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.model.Tag
import com.listshop.bff.data.remote.ApiLayout
import com.listshop.bff.data.remote.ApiTagList
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.OfflineReason
import com.listshop.bff.services.TestSampleProvider
import com.listshop.bff.test.server.TestDispatcherBuilder
import com.listshop.bff.ucp.DashboardUCP
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class LogoutTest {

    private lateinit var locator: TestServiceLocator

    var useCaseProvider: DashboardUCP? = null

    val mockWebServer = MockWebServer()

    var analyticsHandle: AnalyticsHandle? = null

    var databaseTestHelper: TestDatabaseHelper? = null

    var baseUrl: String = ""

    val sampleProvider = TestSampleProvider("src/androidHostTest/resources/mock/json/standards")

    @BeforeTest
    fun setUp() {
        mockWebServer.start()
        baseUrl = mockWebServer.url("").toString()
        baseUrl = baseUrl.substring(0, baseUrl.length - 1)

        val standardDispatcher = TestDispatcherBuilder("signIn")
            .build()

        mockWebServer.dispatcher = standardDispatcher

        if (analyticsHandle == null) {
            val analytics = object : Analytics {
                override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) {
                    println("eventName: ${eventName}, eventArgs: ${eventArgs.keys.joinToString(",") { key -> "[$key, ${eventArgs[key]}]" }}")
                }
            }
            analyticsHandle = initDummyAnalytics(analytics)
        }

        initializeContext()


    }

    private fun initializeContext() {
        val appInfo = AppInfo(
            baseUrl = baseUrl,
            name = "name",
            model = "model",
            os = "os",
            osVersion = "osVersion",
            clientType = ClientType.IOS,
            clientVersion = "clientVersion",
            buildNumber = "buildNumber",
            deviceId = "deviceId"
        )

        locator = TestServiceLocator(analyticsHandle!!, appInfo)
        locator.setConnectivity(ConnectivityState.Online)
        databaseTestHelper = locator.testDBHelper

        useCaseProvider = locator.dashboardUCP
    }


    @Test
    fun `when i logout a user, the api calls are made`(): Unit = runBlocking {
        // setup database / context

        val loggedInUser = databaseTestHelper?.standardUser()
        databaseTestHelper?.setUser(loggedInUser)

        // configure api calls
        val testDispatcher = TestDispatcherBuilder("dashboard/logoutUser")
            .withConfigFile("postLogoutUser.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()

        mockWebServer.dispatcher = testDispatcher
        val result = useCaseProvider?.logout()
        assertNotNull(result)
        assertTrue(result is BFFResult.Success<*>)
    }

    @Test
    fun `when i logout a user while offline, the call succeeds`(): Unit = runBlocking {
        // setup database / context

        val loggedInUser = databaseTestHelper?.standardUser()
        databaseTestHelper?.setUser(loggedInUser)
        saveLocalTags()
        saveLocalLayout()

        locator.setConnectivity(ConnectivityState.Offline(OfflineReason.NoNetwork))
        val result = useCaseProvider?.logout()
        assertTrue(result is BFFResult.Success<Unit>)
        assertEquals(0, mockWebServer.requestCount)
        val user = assertNotNull(databaseTestHelper?.currentUserInfo()?.firstOrNull())
        assertEquals(loggedInUser?.userName, user.userName)
        assertNull(user.userToken)
        assertTrue(assertNotNull(locator.observables.tagTree.value).isFilled())
    }


    @Test
    fun `when i logout a user, the session is cleared`(): Unit = runBlocking {
        // setup database / context

        val loggedInUser = databaseTestHelper?.standardUser()
        databaseTestHelper?.setUser(loggedInUser)
        val standardListInfo = databaseTestHelper?.standardListInfo()
        databaseTestHelper?.setListInfo(standardListInfo)

        // configure api calls
        val testDispatcher = TestDispatcherBuilder("dashboard/logoutUser")
            .withConfigFile("postLogoutUser.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()
        mockWebServer.dispatcher = testDispatcher


        val result = useCaseProvider?.logout()
        assertNotNull(result)
        assertTrue(result is BFFResult.Success<Unit>)
        // assert session is cleared
        val listInfo = databaseTestHelper?.currentListInfo()?.first()
        val userInfo = databaseTestHelper?.currentUserInfo()?.first()
        assertEquals(loggedInUser?.userName, assertNotNull(userInfo).userName)
        assertNull(userInfo.userToken)
        assertNull(listInfo?.serverListId)
    }

    private fun saveLocalTags() {
        val apiEmbedded: ApiTagList = sampleProvider.fillSample<ApiTagList>("standardTags")
        val apiTagList = apiEmbedded.tagList
        val tags = apiTagList.map { at -> Tag.create(at) }

        databaseTestHelper?.setTags(tags)
    }


    private fun saveLocalLayout() {
        val layout: ApiLayout = sampleProvider.fillSample<ApiLayout>("standardLayout")
        databaseTestHelper?.setLayout(layout)
    }

    @AfterTest
    fun shutDown() {
        locator.close()
        mockWebServer.shutdown()
    }
}
