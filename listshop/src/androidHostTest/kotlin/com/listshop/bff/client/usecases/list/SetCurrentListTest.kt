package com.listshop.bff.client.usecases.list

import com.listshop.analytics.*
import com.listshop.bff.TestDatabaseHelper
import com.listshop.bff.TestServiceLocator
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.Observables
import com.listshop.bff.services.TestSampleProvider
import com.listshop.bff.test.server.TestDispatcherBuilder
import com.listshop.bff.ucp.ListUCP
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class SetCurrentListTest {

    var useCaseProvider: ListUCP? = null

    val mockWebServer = MockWebServer()

    var analyticsHandle: AnalyticsHandle? = null

    var databaseTestHelper: TestDatabaseHelper? = null

    var observables: Observables? = null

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

        val locator: TestServiceLocator = TestServiceLocator(analyticsHandle!!, appInfo)
        databaseTestHelper = locator.testDBHelper

        useCaseProvider = locator.listUCP
        observables = locator.observables
    }

    @Test
    fun `poc - when i set the current list id, the list is published`(): Unit = runBlocking {

        val loggedInUser = databaseTestHelper?.standardUser()
            ?.copy(userName = "george", userToken = "abcdefg", userLastSeen = Clock.System.now().toString())
        databaseTestHelper?.setUser(loggedInUser)
        databaseTestHelper?.setServerListId("12345")

        val connectionStatus = ConnectionStatus.Online

        // create list succeeds
        val testDispatcher = TestDispatcherBuilder("list")
            .withConfigFile("getCurrentListSuccess.json")
            .build()

        mockWebServer.dispatcher = testDispatcher
        val result = useCaseProvider?.setCurrentList(listId = "51210")
        assertNotNull(result)
        assertTrue(result is LegacyBFFResult.Success<*>)

        // list 51210 should be available in observable
        observables?.currentShoppingList.let {
            assertTrue(it?.value?.externalId == "51210")
        }

    }


    private fun serveLists(responseId: (String) -> String) {
        val db = requireNotNull(databaseTestHelper)
        db.setUser(db.standardUser().copy(userLastSeen = Clock.System.now().toString()))
        db.setServerListId("12345")
        val body = File("src/androidHostTest/resources/mock/json/standards/standardSingleList.json").readText()
        mockWebServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val id = request.requestUrl!!.pathSegments.last()
                return MockResponse().setHeader("Content-Type", "application/json")
                    .setBody(body.replaceFirst("51210", responseId(id)))
            }
        }
    }

    private fun assertSelected(id: String) {
        assertEquals(id, databaseTestHelper!!.currentListInfo().single().serverListId)
        assertEquals(id, databaseTestHelper!!.localListId())
        assertEquals(id, observables!!.currentShoppingList.value?.externalId)
    }

    @Test
    fun `mismatched response leaves the selected list unchanged`() = runBlocking {
        serveLists { if (it == "111") "333" else it }
        val lists = requireNotNull(useCaseProvider)
        assertIs<LegacyBFFResult.Success<*>>(lists.setCurrentList("222"))
        assertIs<LegacyBFFResult.Failure>(lists.setCurrentList("111"))
        assertSelected("222")
    }

    @Test
    fun `delayed response cannot overwrite a newer selection`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        serveLists { id ->
            if (id == "111") {
                started.complete(Unit)
                check(release.await(15, TimeUnit.SECONDS))
            }
            id
        }
        val lists = requireNotNull(useCaseProvider)
        val first = async { lists.setCurrentList("111") }
        try {
            withTimeout(10_000) {
                started.await()
                assertIs<LegacyBFFResult.Success<*>>(lists.setCurrentList("222"))
                assertSelected("222")
            }
        } finally {
            release.countDown()
        }
        assertIs<LegacyBFFResult.Failure>(first.await())
        assertSelected("222")
    }

    @AfterTest
    fun shutDown() {
        mockWebServer.shutdown()
    }

}
