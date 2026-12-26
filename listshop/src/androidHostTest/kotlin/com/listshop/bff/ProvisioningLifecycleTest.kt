package com.listshop.bff

import com.listshop.analytics.*
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.Tag
import com.listshop.bff.data.remote.ApiLayout
import com.listshop.bff.data.remote.ApiLayoutCategory
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.InitializationFailure
import com.listshop.bff.services.InitializationState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ProvisioningLifecycleTest {
    private val server = MockWebServer()
    private val analytics = initDummyAnalytics(object : Analytics {
        override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) = Unit
    })
    private val info = AppInfo(
        baseUrl = server.url("").toString().trimEnd('/'),
        name = "test", model = "test", os = "test", osVersion = "1",
        clientType = ClientType.IOS, clientVersion = "1", buildNumber = "1", deviceId = "test"
    )
    private var sdk = TestServiceLocator(analytics, info)
    private val db get() = sdk.testDBHelper
    private val layout = ApiLayout(
        "Default", "12", isDefault = true,
        categories = listOf(ApiLayoutCategory("Produce", "10"))
    )

    @AfterTest
    fun tearDown() {
        sdk.close()
        sdk.sqlDriver.close()
        sdk.databaseFile.delete()
        server.shutdown()
    }

    private fun saveTags() {
        db.setTags(listOf(Tag("42", "Apples", "0", "Ingredient", false)))
    }

    private suspend fun startOffline(): InitializationState = withTimeout(5_000) {
        sdk.environment.networkLost()
        sdk.application.initialize()
        sdk.application.state.first {
            it.initialization is InitializationState.Failed || it.initialization == InitializationState.Ready
        }.initialization
    }

    private suspend fun assertIncomplete() {
        assertEquals(InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable), startOffline())
        assertNull(sdk.observables.tagTree.value)
        assertNull(sdk.observables.currentShoppingList.value)
    }

    private fun reopen() {
        val file = sdk.databaseFile
        sdk.close()
        sdk.close()
        sdk.sqlDriver.close()
        sdk = TestServiceLocator(analytics, info, file)
    }

    @Test
    fun categoriesWithoutTagsRequireSetup() = runBlocking {
        db.setLayout(layout)
        assertIncomplete()
        saveTags()
        assertEquals(InitializationState.Ready, startOffline())
    }

    @Test
    fun interruptedSetupSurvivesRestartAndRecoversOnceCategoriesAreSaved() = runBlocking {
        saveTags()
        reopen()
        assertIncomplete()
        db.setLayout(layout.copy(categories = emptyList()))
        assertIncomplete()
        db.setLayout(layout)
        assertEquals(InitializationState.Ready, startOffline())
        assertNotNull(sdk.observables.currentShoppingList.value)
        reopen()
        assertEquals(InitializationState.Ready, startOffline())
        assertEquals("Apples", sdk.observables.tagTree.value!!.contentList("0").single().name)
        assertEquals(0, server.requestCount)
    }

    private fun prepareAccount() {
        db.setUser(db.standardUser())
        saveTags()
        db.setLayout(layout)
    }

    private fun listResponse() = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(File("src/androidHostTest/resources/mock/json/standards/standardSingleList.json").readText())

    @Test
    fun observerSeesListClearOnLogoutAndNextSelectionOnSameHandle() = runBlocking {
        prepareAccount()
        server.enqueue(listResponse())
        server.enqueue(listResponse())
        val changes = Channel<String?>(Channel.UNLIMITED)
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            sdk.observables.currentShoppingList.collect { changes.send(it?.externalId) }
        }
        try {
            assertNull(changes.receive())
            sdk.listUCP.setCurrentList("51210")
            assertEquals("51210", withTimeout(5_000) { changes.receive() })
            assertIs<LegacyBFFResult.Success<*>>(sdk.dashboardUCP.logout(ConnectionStatus.Offline))
            assertNull(sdk.observables.currentShoppingList.value?.externalId, "Logout must clear the published list")
            assertNull(withTimeout(5_000) { changes.receive() })
            sdk.sessionService.setUserToken("new-session")
            sdk.listUCP.setCurrentList("51210")
            assertEquals("51210", withTimeout(5_000) { changes.receive() })
        } finally {
            observer.cancelAndJoin()
        }
    }

    @Test
    fun selectionReturningAfterLogoutCannotRestoreOldList() = runBlocking {
        prepareAccount()
        val requested = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requested.complete(Unit)
                return if (release.await(10, TimeUnit.SECONDS)) listResponse()
                else MockResponse().setResponseCode(504)
            }
        }
        val selection = async { sdk.listUCP.setCurrentList("51210") }
        try {
            withTimeout(5_000) { requested.await() }
            assertIs<LegacyBFFResult.Success<*>>(sdk.dashboardUCP.logout(ConnectionStatus.Offline))
            assertNull(db.currentListInfo().firstOrNull()?.serverListId)
        } finally {
            release.countDown()
        }
        withTimeout(5_000) { selection.join() }
        val stored = db.currentListInfo().firstOrNull()?.serverListId
        val published = sdk.observables.currentShoppingList.value?.externalId
        assertTrue(stored == null && published == null, "Late selection restored stored=$stored, published=$published")
    }
}
