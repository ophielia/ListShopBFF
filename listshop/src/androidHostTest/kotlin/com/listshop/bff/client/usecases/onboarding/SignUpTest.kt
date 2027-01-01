package com.listshop.bff.client.usecases.onboarding

import com.listshop.analytics.Analytics
import com.listshop.analytics.AppInfo
import com.listshop.analytics.ClientType
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.TestServiceLocator
import com.listshop.bff.data.bff.AuthenticationFailure
import com.listshop.bff.data.bff.BFFError
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.bff.ValidationReason
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.remote.ApiShoppingList
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.OfflineReason
import com.listshop.bff.services.TestSampleProvider
import com.listshop.bff.test.server.TestDispatcherBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class SignUpTest {

    private val mockWebServer = MockWebServer()
    private val sampleProvider = TestSampleProvider("src/androidHostTest/resources/mock/json/standards")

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

    @Test
    fun `i can signup with valid credentials, and list is merged`(): Unit = runBlocking {
        saveLocalList()

        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .withConfigFile("createShoppingListConfig.json")
            .withConfigFile("signUpSuccessConfig.json")
            .withConfigFile("mergeListConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()

        mockWebServer.dispatcher = originalDispatcher

        val result = locator.onboardingUCP.signUp(userName, password)
        assertEquals(BFFResult.Success(Unit), result)
    }

    @Test
    fun `signup succeeds - no local list present`(): Unit = runBlocking {
        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .withConfigFile("createShoppingListConfig.json")
            .withConfigFile("signUpSuccessConfig.json")
            .withConfigFile("mergeListConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()

        mockWebServer.dispatcher = originalDispatcher

        val result = locator.onboardingUCP.signUp(userName, password)
        assertEquals(BFFResult.Success(Unit), result)
    }

    @Test
    fun `i can't signup while offline`(): Unit = runBlocking {
        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .build()

        mockWebServer.dispatcher = originalDispatcher
        locator.setConnectivity(ConnectivityState.Offline(OfflineReason.NoNetwork))
        val result = locator.onboardingUCP.signUp(userName, password)
        assertEquals(BFFResult.Failure(BFFError.Authentication(AuthenticationFailure.Offline)), result)
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `i can't signup with empty credentials`(): Unit = runBlocking {
        val userName = ""
        val password = ""

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .build()

        mockWebServer.dispatcher = originalDispatcher

        val result = locator.onboardingUCP.signUp(userName, password)
        val error = assertIs<BFFError.Validation>(assertIs<BFFResult.Failure>(result).error)
        assertContains(error.reasons, ValidationReason.InvalidEmail)
        assertTrue(error.reasons.any { it is ValidationReason.PasswordTooShort })
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `i can't signup with really long credentials`(): Unit = runBlocking {
        val userName =
            "nnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnn"
        val password =
            "nnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnnn"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .build()

        mockWebServer.dispatcher = originalDispatcher

        val result = locator.onboardingUCP.signUp(userName, password)
        val error = assertIs<BFFError.Validation>(assertIs<BFFResult.Failure>(result).error)
        assertContains(error.reasons, ValidationReason.InvalidEmail)
        assertTrue(error.reasons.any { it is ValidationReason.PasswordTooLong })
        assertEquals(0, mockWebServer.requestCount)
    }

    @Test
    fun `signup succeeds, but merge list fails - go to list screen with local lists`(): Unit = runBlocking {
        saveLocalList()

        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .withConfigFile("createShoppingListFailureConfig.json")
            .withConfigFile("signUpSuccessConfig.json")
            .withConfigFile("mergeListFailureConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()

        mockWebServer.dispatcher = originalDispatcher

        val result = locator.onboardingUCP.signUp(userName, password)
        assertEquals(BFFResult.Success(Unit), result)
    }

    @Test
    fun `signup succeeds, but retrieve list of lists fails - go to list screen with empty lists`(): Unit = runBlocking {
        saveLocalList()

        val userName = "meg@the-list-shop.com"
        val password = "sarrieb1357"

        // restore original dispatcher
        val originalDispatcher = TestDispatcherBuilder("onboarding/signUp")
            .withConfigFile("createShoppingListConfig.json")
            .withConfigFile("signUpSuccessConfig.json")
            .withConfigFile("mergeListConfig.json")
            .withConfigFile("getAllShoppingListsFailureConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("userLayoutConfig.json")
            .withConfigFile("defaultLayoutConfig.json")
            .withConfigFile("standardTagConfig.json")
            .build()

        mockWebServer.dispatcher = originalDispatcher

        val result = locator.onboardingUCP.signUp(userName, password)
        assertEquals(BFFResult.Success(Unit), result)
    }


    private fun saveLocalList() {
        val apiEmbedded = sampleProvider.fillSample<ApiShoppingList>("standardSingleList")
        apiEmbedded.name = "LOCAL LIST"
        val shoppingList = ShoppingList.Factory.create(apiEmbedded)

        locator.testDBHelper.setShoppingList(shoppingList)
    }
}
