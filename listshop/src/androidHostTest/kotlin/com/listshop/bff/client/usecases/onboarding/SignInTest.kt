package com.listshop.bff.client.usecases.onboarding

import com.listshop.analytics.*
import com.listshop.bff.TestDatabaseHelper
import com.listshop.bff.TestServiceLocator
import com.listshop.bff.data.bff.AuthenticationFailure
import com.listshop.bff.data.bff.BFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.remote.ApiShoppingList
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.OfflineReason
import com.listshop.bff.services.TestSampleProvider
import com.listshop.bff.test.server.TestDispatcherBuilder
import com.listshop.bff.ucp.OnboardingUCP
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class SignInTest {

    private lateinit var locator: TestServiceLocator

    var useCaseProvider: OnboardingUCP? = null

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

        useCaseProvider = locator.onboardingUCP
    }


    @AfterTest
    fun shutDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `i cant login with bad credentials`(): Unit = runBlocking {

        val userName = "meg@the-list-shop.com"
        val password = "badPassword"

        val dispatcher = TestDispatcherBuilder("onboarding/signIn")
            .withConfigFile("loginSuccessConfig.json")
            .withConfigFile("loginBadCredentialsConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .build()
        mockWebServer.dispatcher = dispatcher

        var result = useCaseProvider?.signIn(userName, password)
        assertNotNull(result)
        assertTrue(result is BFFResult.Failure)
        // verify the error result
        val error = result.error!!
        assertTrue(error is BFFError.Authentication)
        assertEquals(AuthenticationFailure.InvalidCredentials, error.reason)
    }

    @Test
    fun `i cannot login while offline`(): Unit = runBlocking {
        locator.setConnectivity(ConnectivityState.Offline(OfflineReason.NoNetwork))
        mockWebServer.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(500))

        val result = useCaseProvider?.signIn("meg@the-list-shop.com", "password")

        assertEquals(BFFResult.Failure(BFFError.Authentication(AuthenticationFailure.Offline)), result)
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `login works and no error if local list present`(): Unit = runBlocking {
        saveLocalList()
        setLocalListUpdated()

        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signIn")
            .withConfigFile("loginSuccessConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("standardTagConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userPropertySuccess.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("mergeListConfig.json")
            .withConfigFile("serverListMostRecentConfig.json")
            .build()

        mockWebServer.dispatcher = originalDispatcher
        var result = useCaseProvider?.signIn(userName, password)
        // verify the result
        assertNotNull(result)
        assertFalse(result is BFFResult.Failure)
        assertTrue(result is BFFResult.Success<Unit>)
    }


    @Test
    fun `login works but error on retrieving lists - empty lists, tag tree`(): Unit = runBlocking {
        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // swap out shopping list success with failure
        val errorDispatcher = TestDispatcherBuilder("onboarding/signIn")
            .withConfigFile("loginSuccessConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("standardTagConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userPropertySuccess.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("serverListMostRecentFailureConfig.json")
            .build()

        mockWebServer.dispatcher = errorDispatcher


        var result = useCaseProvider?.signIn(userName, password)
        assertNotNull(result)
        assertTrue(result is BFFResult.Success<Unit>)
    }


    @Test
    fun `login works but error on syncing data - empty lists, tag tree`(): Unit = runBlocking {
        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // swap out shopping list success with failure
        val errorDispatcher = TestDispatcherBuilder("onboarding/signIn")
            .withConfigFile("loginSuccessConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("tagFailureConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userPropertySuccess.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("serverListMostRecentConfig.json")
            .build()

        mockWebServer.dispatcher = errorDispatcher

        var result = useCaseProvider?.signIn(userName, password)
        assertNotNull(result)
        assertTrue(result is BFFResult.Success<Unit>)
    }

    @Test
    fun `login works but error on merging list - empty lists, tag tree`(): Unit = runBlocking {
        saveLocalList()
        setLocalListUpdated()

        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // swap out shopping list success with failure
        val errorDispatcher = TestDispatcherBuilder("onboarding/signIn")
            .withConfigFile("loginSuccessConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("standardTagConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userPropertySuccess.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("mergeListFailureConfig.json")
            .withConfigFile("serverListMostRecentConfig.json")
            .build()

        mockWebServer.dispatcher = errorDispatcher


        var result = useCaseProvider?.signIn(userName, password)
        assertNotNull(result)
        assertTrue(result is BFFResult.Success<Unit>)
    }

    private fun saveLocalList() {
        var apiEmbedded = sampleProvider.fillSample<ApiShoppingList>("standardSingleList")
        apiEmbedded.name = "LOCAL LIST"
        val shoppingList = ShoppingList.Factory.create(apiEmbedded)

        databaseTestHelper?.setShoppingList(shoppingList)
    }


    private fun setLocalListUpdated() {
        val listInfo =
            databaseTestHelper?.standardListInfo()?.copy(localListUpdated = "2021-08-23T15:25:43.511Z")
        databaseTestHelper?.setListInfo(listInfo)

    }

}
