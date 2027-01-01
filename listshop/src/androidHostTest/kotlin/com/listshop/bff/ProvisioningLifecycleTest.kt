package com.listshop.bff

import com.listshop.analytics.*
import com.listshop.bff.data.bff.BFFErrorSubtype
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.Tag
import com.listshop.bff.data.remote.ApiLayout
import com.listshop.bff.data.remote.ApiLayoutCategory
import com.listshop.bff.data.remote.ApiShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.db.TagEntity
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.OfflineReason
import com.listshop.bff.services.AuthenticationState
import com.listshop.bff.services.InitializationFailure
import com.listshop.bff.services.InitializationState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.Json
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

    private suspend fun startOffline(): InitializationState {
        sdk.environment.networkLost()
        return initialize()
    }

    private suspend fun initialize(): InitializationState = withTimeout(5_000) {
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

    private fun json(body: String) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun versionResponse(minimumVersion: String = "1") =
        json("""{"ios_min_version":"$minimumVersion","android_min_version":"1"}""")

    private fun enqueueStartup(minimumVersion: String = "1") {
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(versionResponse(minimumVersion))
    }

    private fun tagsResponse() = json(
        """{"tag_list":[{"tag_id":"42","name":"Pears","tag_type":"Ingredient","parent_id":"0"}]}"""
    )

    private fun layoutResponse() = json(
        """{"name":"Default","layout_id":"12","categories":[{"name":"Produce","category_id":"10"}]}"""
    )

    @Test
    fun missingSelectedListAtStartupPublishesAndPersistsMostRecentList(): Unit = runBlocking {
        db.setUser(db.standardUser())
        db.setServerListId("111")
        val listRequests = java.util.concurrent.ConcurrentLinkedQueue<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl!!.encodedPath
                if (path.startsWith("/v2/shoppinglist/")) listRequests.add(path)
                return when (path) {
                    "/health/ready" -> MockResponse()
                    "/user/client/version" -> versionResponse()
                    "/v2/tag" -> tagsResponse()
                    "/v2/layout/default" -> layoutResponse()
                    "/v2/shoppinglist/111" -> MockResponse().setResponseCode(404)
                    "/v2/shoppinglist/mostrecent" -> listResponse("222")
                    else -> MockResponse().setResponseCode(500)
                }
            }
        }

        assertEquals(InitializationState.Ready, initialize())
        assertEquals(listOf("/v2/shoppinglist/111", "/v2/shoppinglist/mostrecent"), listRequests.toList())
        assertEquals("222", db.currentListInfo().single().serverListId)
        assertEquals("222", db.localListId())
        assertEquals("222", sdk.observables.currentShoppingList.value?.externalId)
        assertNotNull(sdk.observables.tagTree.value)
    }

    @Test
    fun serviceUnavailableDoesNotReplaceCurrentListWithMostRecent() = runBlocking {
        assertRefreshFailurePreservesSelection(503, BFFErrorSubtype.SERVER_ERROR)
    }

    @Test
    fun badRequestDoesNotTreatCurrentListAsMissing() = runBlocking {
        assertRefreshFailurePreservesSelection(400, BFFErrorSubtype.BAD_REQUEST)
    }

    private suspend fun assertRefreshFailurePreservesSelection(status: Int, expected: BFFErrorSubtype) {
        prepareAccount()
        server.enqueue(listResponse("111"))
        server.enqueue(MockResponse().setResponseCode(status))
        // A mistaken fallback would receive a valid replacement instead of timing out.
        server.enqueue(listResponse("222"))
        assertIs<LegacyBFFResult.Success<*>>(sdk.listUCP.setCurrentList("111"))
        val before = assertNotNull(sdk.observables.currentShoppingList.value)

        val result = sdk.listUCP.getCurrentList(ConnectionStatus.Online)

        assertRequests("/v2/shoppinglist/111", "/v2/shoppinglist/111")
        assertEquals(2, server.requestCount, "Refresh must not request the most recent list")
        assertEquals(expected, assertIs<LegacyBFFResult.Failure>(result).error.subType)
        assertEquals("111", db.currentListInfo().single().serverListId)
        assertEquals("111", db.localListId())
        assertSame(before, sdk.observables.currentShoppingList.value)
    }

    @Test
    fun explicitSelectionOfMissingListReportsNotFoundWithoutFallback() = runBlocking {
        prepareAccount()
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(listResponse("222"))
        val result = sdk.listUCP.setCurrentList("111")
        assertEquals(BFFErrorSubtype.DATA_NOT_FOUND, assertIs<LegacyBFFResult.Failure>(result).error.subType)
        assertEquals(1, server.requestCount)
        assertNull(sdk.observables.currentShoppingList.value)
    }

    private fun assertRequests(vararg paths: String) {
        for (path in paths) assertEquals(path, server.takeRequest(1, TimeUnit.SECONDS)?.path)
    }

    @Test
    fun upgradeRequiredStopsInitializationBeforeProvisioning() = runBlocking {
        enqueueStartup(minimumVersion = "2")
        assertEquals(InitializationState.Failed(InitializationFailure.UpgradeRequired), initialize())
        assertRequests("/health/ready", "/user/client/version")
        assertEquals(2, server.requestCount)
        assertNull(sdk.observables.tagTree.value)
        assertNull(sdk.observables.currentShoppingList.value)
    }

    @Test
    fun failedFirstTagDownloadKeepsSetupIncompleteAndAllowsRetry() = runBlocking {
        enqueueStartup()
        server.enqueue(MockResponse().setResponseCode(503))
        assertIs<InitializationState.Failed>(initialize())
        assertRequests("/health/ready", "/user/client/version", "/v2/tag")
        assertNull(sdk.observables.tagTree.value)
        assertNull(sdk.observables.currentShoppingList.value)

        enqueueStartup()
        server.enqueue(tagsResponse())
        server.enqueue(layoutResponse())
        assertEquals(InitializationState.Ready, initialize())
        assertEquals("Pears", sdk.observables.tagTree.value!!.contentList("0").single().name)
        assertNotNull(sdk.observables.currentShoppingList.value)
        reopen()
        assertEquals(InitializationState.Ready, startOffline())
        assertEquals("Pears", sdk.observables.tagTree.value!!.contentList("0").single().name)
    }

    @Test
    fun interruptedLayoutRefreshPreservesProvisioningAcrossOfflineRestart() = runBlocking {
        saveTags()
        db.setLayout(layout)
        enqueueStartup()
        server.enqueue(tagsResponse())
        server.enqueue(MockResponse().setResponseCode(503))
        initialize()
        assertRequests("/health/ready", "/user/client/version", "/v2/tag", "/v2/layout/default")

        reopen()
        assertEquals(InitializationState.Ready, startOffline())
        assertEquals("Pears", sdk.observables.tagTree.value!!.contentList("0").single().name)
        assertNotNull(sdk.observables.currentShoppingList.value)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun failedSelectionPreservesStoredAndPublishedListAndAllowsRetry() = runBlocking {
        prepareAccount()
        server.enqueue(listResponse())
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(listResponse("111"))
        assertIs<LegacyBFFResult.Success<*>>(sdk.listUCP.setCurrentList("51210"))
        val before = assertNotNull(sdk.observables.currentShoppingList.value)
        val failure = assertIs<LegacyBFFResult.Failure>(sdk.listUCP.setCurrentList("111"))
        assertEquals(BFFErrorSubtype.SERVER_ERROR, failure.error.subType)
        assertEquals("51210", db.currentListInfo().single().serverListId)
        assertEquals("51210", db.localListId())
        assertSame(before, sdk.observables.currentShoppingList.value)

        assertIs<LegacyBFFResult.Success<*>>(sdk.listUCP.setCurrentList("111"))
        assertEquals("111", db.localListId())
        assertEquals("111", sdk.observables.currentShoppingList.value?.externalId)
    }

    private fun prepareAccount() {
        db.setUser(db.standardUser())
        saveTags()
        db.setLayout(layout)
    }

    private suspend fun assertSharedTagsAfterLogout(status: ConnectivityState) {
        prepareAccount()
        db.setTag(TagEntity("43", false, "Private tag", "0", "1", "Ingredient", "123"))
        sdk.setConnectivity(status)
        if (status == ConnectivityState.Online) {
            server.enqueue(MockResponse().setResponseCode(200))
            server.enqueue(MockResponse().setResponseCode(503))
        }

        assertEquals(BFFResult.Success(Unit), sdk.dashboardUCP.logout())
        assertEquals(AuthenticationState.LoggedOut, sdk.application.state.value.authentication)
        if (status == ConnectivityState.Online) {
            assertRequests("/auth/logout", "/v2/tag")
        } else {
            assertEquals(0, server.requestCount)
        }

        reopen()
        assertEquals(InitializationState.Ready, startOffline())
        assertEquals(AuthenticationState.LoggedOut, sdk.application.state.value.authentication)
        val tree = assertNotNull(sdk.observables.tagTree.value)
        assertEquals(listOf("Apples"), tree.contentList("0").map { it.name })
    }

    @Test
    fun offlineLogoutRemovesOnlyUserTags() = runBlocking {
        assertSharedTagsAfterLogout(ConnectivityState.Offline(OfflineReason.NoNetwork))
    }

    @Test
    fun onlineLogoutRemovesOnlyUserTagsEvenWhenRefreshFails() = runBlocking {
        assertSharedTagsAfterLogout(ConnectivityState.Online)
    }

    private val standardListJson by lazy {
        File("src/androidHostTest/resources/mock/json/standards/standardSingleList.json").readText()
    }

    private fun listResponse(id: String = "51210") = json(standardListJson.replaceFirst("51210", id))

    @Test
    fun anonymousShopperKeepsCheckedItemsAcrossOfflineRestart() = runBlocking {
        assertOfflineEditSurvivesRestart(AuthenticationState.Anonymous)
    }

    @Test
    fun invalidatedSessionKeepsCheckedItemsAcrossOfflineRestart() = runBlocking {
        db.setUser(db.standardUser().copy(userToken = null))
        assertOfflineEditSurvivesRestart(AuthenticationState.LoggedOut)
    }

    private suspend fun assertOfflineEditSurvivesRestart(expected: AuthenticationState) {
        saveTags()
        db.setLayout(layout)
        val json = Json { ignoreUnknownKeys = true }
        db.loadStandardListLocally(json.decodeFromString<ApiShoppingList>(standardListJson))
        assertEquals(InitializationState.Ready, startOffline())
        val list = assertNotNull(sdk.observables.currentShoppingList.value)
        val item = list.categories.flatMap { it.items }.first { it.crossedOff == null }
        val result = sdk.listUCP.checkOffItem(
            list.externalId, item.externalId, item.tag.externalId, true, ConnectionStatus.Offline
        )
        assertIs<LegacyBFFResult.Success<*>>(result)

        reopen()
        assertEquals(InitializationState.Ready, startOffline())
        assertEquals(expected, sdk.application.state.value.authentication)
        val restored = assertNotNull(sdk.observables.currentShoppingList.value)
        assertEquals(list.externalId, restored.externalId)
        val edited = restored.categories.flatMap { it.items }.single { it.externalId == item.externalId }
        assertNotNull(edited.crossedOff)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun observerSeesListClearOnLogoutAndNextSelectionOnSameHandle() = runBlocking {
        prepareAccount()
        server.enqueue(listResponse())
        server.enqueue(listResponse("111"))
        val changes = Channel<String?>(Channel.UNLIMITED)
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            sdk.observables.currentShoppingList
                .map { it?.externalId?.takeIf(String::isNotBlank) }
                .distinctUntilChanged()
                .collect { changes.send(it) }
        }
        try {
            assertNull(changes.receive())
            sdk.listUCP.setCurrentList("51210")
            assertEquals("51210", withTimeout(5_000) { changes.receive() })
            assertEquals(BFFResult.Success(Unit), sdk.dashboardUCP.logout())
            assertEquals("", sdk.observables.currentShoppingList.value?.externalId, "Expected a new local list")
            assertNull(withTimeout(5_000) { changes.receive() })
            sdk.sessionService.setUserToken("new-session")
            sdk.listUCP.setCurrentList("111")
            assertEquals("111", withTimeout(5_000) { changes.receive() })
        } finally {
            observer.cancelAndJoin()
        }
    }

    @Test
    fun doubleCloseCancelsSelectionAndReopenRestoresCommittedList() = runBlocking {
        prepareAccount()
        server.enqueue(listResponse())
        sdk.listUCP.setCurrentList("51210")
        assertEquals("51210", db.localListId())
        val requested = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requested.complete(Unit)
                release.await(10, TimeUnit.SECONDS)
                return listResponse("111")
            }
        }
        val selection = async { sdk.listUCP.setCurrentList("111") }
        try {
            withTimeout(5_000) { requested.await() }
            sdk.close()
            sdk.close()
        } finally {
            release.countDown()
        }
        withTimeout(5_000) { selection.join() }
        assertTrue(selection.isCancelled)
        reopen()
        assertEquals(InitializationState.Ready, startOffline())
        assertEquals("51210", db.localListId())
        assertEquals("51210", sdk.observables.currentShoppingList.value?.externalId)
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
            assertEquals(BFFResult.Success(Unit), sdk.dashboardUCP.logout())
            assertNull(db.currentListInfo().firstOrNull()?.serverListId)
        } finally {
            release.countDown()
        }
        withTimeout(5_000) { selection.join() }
        val stored = db.currentListInfo().firstOrNull()?.serverListId
        val published = sdk.observables.currentShoppingList.value?.externalId
        assertTrue(stored == null && published == "", "Late selection restored stored=$stored, published=$published")
    }
}
