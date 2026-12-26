package com.listshop.bff.client.usecases.onboarding

import com.listshop.analytics.Analytics
import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.AppInfo
import com.listshop.analytics.ClientType
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.onboardingUCPStartup
import com.listshop.bff.test.server.TestDispatcherBuilder
import com.listshop.bff.ucp.OnboardingUCP
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CheckUserNameTakenTest {

    var useCaseProvider: OnboardingUCP? = null

    val mockWebServer = MockWebServer()

    var analyticsHandle: AnalyticsHandle? = null

    var testInitialized = false;

    @BeforeTest
    fun setUp() {
        if (testInitialized) {
            return
        }

        mockWebServer.start()
        var baseUrl = mockWebServer.url("").toString()
        baseUrl = baseUrl.substring(0, baseUrl.length - 1)

        val newAndBetterDispatcher = TestDispatcherBuilder("onboarding/signIn")
            .withConfigFile("loginSuccessConfig.json")
            .withConfigFile("loginBadCredentialsConfig.json")
            .withConfigFile("getAllShoppingListsConfig.json")
            .build()

        mockWebServer.dispatcher = newAndBetterDispatcher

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



        if (analyticsHandle == null) {
            val analytics = object : Analytics {
                override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) {
                    println("eventName: ${eventName}, eventArgs: ${eventArgs.keys.joinToString(",") { key -> "[$key, ${eventArgs[key]}]" }}")
                }
            }
            analyticsHandle = initDummyAnalytics(analytics)
        }
        useCaseProvider = onboardingUCPStartup(analyticsHandle!!, appInfo)
        testInitialized = true;
    }

    @AfterTest
    fun shutDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun `user name already taken returns true`(): Unit = runBlocking {
        val userName = "meg@the-list-shop.com"

        // swap out shopping list success with failure
        val testDispatcher = TestDispatcherBuilder("onboarding/checkUserName")
            .withConfigFile("userNameIsTaken.json")
            .build()

        mockWebServer.dispatcher = testDispatcher
        var result = useCaseProvider?.checkUserNameTaken(userName)
        assertNotNull(result)
        assertTrue(result is LegacyBFFResult.Success<*>)


    }

    @Test
    fun `user name NOT already taken returns false`(): Unit = runBlocking {
        val userName = "meg@the-list-shop.com"

        // swap out shopping list success with failure
        val testDispatcher = TestDispatcherBuilder("onboarding/checkUserName")
            .withConfigFile("userNameIsNotTaken.json")
            .build()

        mockWebServer.dispatcher = testDispatcher
        var result = useCaseProvider?.checkUserNameTaken(userName)
        assertNotNull(result)
        assertTrue(result is LegacyBFFResult.Success<Boolean>)
        assertFalse(result.value ?: true)

    }

    @Test
    fun `empty user name returns error`(): Unit = runBlocking {
        val userName = ""

        // swap out shopping list success with failure
        val testDispatcher = TestDispatcherBuilder("onboarding/checkUserName")
            .withConfigFile("userNameIsNotTaken.json")
            .build()

        mockWebServer.dispatcher = testDispatcher
        var result = useCaseProvider?.checkUserNameTaken(userName)
        assertNotNull(result)
        assertFalse(result is LegacyBFFResult.Success<*>)

    }

}
