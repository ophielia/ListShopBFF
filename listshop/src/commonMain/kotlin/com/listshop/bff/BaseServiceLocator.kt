package com.listshop.bff

import app.cash.sqldelight.db.SqlDriver
import com.listshop.analytics.*
import com.listshop.bff.remote.*
import com.listshop.bff.remote.impl.*
import com.listshop.bff.repositories.LayoutRepository
import com.listshop.bff.repositories.ListShopDatabase
import com.listshop.bff.repositories.SessionInfoRepository
import com.listshop.bff.repositories.impl.LayoutRepositoryImpl
import com.listshop.bff.repositories.impl.ListRepositoryImpl
import com.listshop.bff.repositories.impl.SessionInfoRepositoryImpl
import com.listshop.bff.repositories.impl.TagRepositoryImpl
import com.listshop.bff.services.*
import com.listshop.bff.services.impl.*
import com.listshop.bff.ucp.*
import com.russhwolf.settings.Settings
import io.ktor.client.engine.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

internal const val SETTINGS_KEY = "KMMBridgeKickStartSettings"
internal const val DB_NAME = "ListshopDb"

internal abstract class BaseServiceLocator(
    private val analyticsHandle: AnalyticsHandle,
    private val appInfo: AppInfo
) :
    ServiceLocator, AutoCloseable {

    private val sdkScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val closed = kotlinx.coroutines.flow.MutableStateFlow(false)

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        sdkScope.cancel()
        if (readinessApi.isInitialized()) readinessApi.value.close()
    }

    protected val applicationStateStore = ApplicationStateStore()
    private val capabilityStateStore = CapabilityStateStore(applicationStateStore.currentApplicationState, sdkScope)
    private val eventStore = ApplicationEventStore()
    private val sessionScopeManager = SessionScopeManager(sdkScope)
    val capabilities: Capabilities = CapabilitiesImpl(capabilityStateStore.state)
    private val readinessApi = lazy { ReadinessApi(clientEngine, appInfo.baseUrl) }
    val synchronization: Synchronization = SynchronizationImpl()
    val environment = EnvironmentImpl(applicationStateStore, sdkScope) { readinessApi.value.isReady() }

    val application: Application by lazy {
        ApplicationImpl(
            applicationStateStore = applicationStateStore,
            eventStore = eventStore,
            environment = environment,
            sdkScope = sdkScope,
            syncService = syncService,
            listCoordinator = shoppingListStore.coordinator,
            sessionCoordinator = sessionCoordinator,
            analyticsHandle = analyticsHandle
        )
    }

    protected abstract val sqlDriver: SqlDriver
    protected abstract val clientEngine: HttpClientEngine
    protected abstract val settings: Settings

    private val shoppingListStore = ShoppingListStore()
    private val tagTreeStore = TagTreeStore()
    val observables: Observables = ObservablesImpl(shoppingListStore, tagTreeStore)
    val sessionCoordinator: SessionCoordinator by lazy {
        SessionCoordinatorImpl(
            sessionScopeManager = sessionScopeManager,
            appStateStore = applicationStateStore,
            userService = userService,
            sessionService = sessionService,
            syncService = syncService,
            tagService = tagService,
            tagTreeStore = tagTreeStore,
            listService = listService,
            listStore = shoppingListStore,
            analyticsHandle = analyticsHandle
        )
    }

    override val tagUCP: TagUCP by lazy {
        TagUCP(
            dataRepo = tagRepository,
            tagApi = tagApi,
            listShopAnalytics = listShopAnalytics
        )
    }

    override val listManagementUCP: ListManagementUCP by lazy {
        ListManagementUCP(
            sessionScopeManager = sessionScopeManager,
            listService = listService,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
    }


    override val listUCP: ListUCP by lazy {
        ListUCP(
            listService = listService,
            sessionService = sessionService,
            shoppingListStore = shoppingListStore,
            sessionScopeManager = sessionScopeManager,
            analyticsHandle = analyticsHandle
        )
    }

    override val onboardingUCP: OnboardingUCP by lazy {
        OnboardingUCP(
            sessionScopeManager = sessionScopeManager,
            sessionService = sessionService,
            listService = listService,
            userService = userService,
            syncService = syncService,
            shoppingListStore = shoppingListStore,
            sessionCoordinator = sessionCoordinator,
            analyticsHandle = analyticsHandle
        )
    }

    override val systemUCP: SystemUCP by lazy {
        SystemUCP(
            sessionService = sessionService,
            listService = listService,
            dishService = dishService,
            tagService = tagService,
            analyticsHandle = analyticsHandle
        )
    }

    override val dashboardUCP: DashboardUCP by lazy {
        DashboardUCP(
            sessionScopeManager = sessionScopeManager,
            sessionCoordinator = sessionCoordinator,
            userService = userService,
            tagService = tagService,
            syncService = syncService,
            tagTreeStore = tagTreeStore,
            analyticsHandle = analyticsHandle,
            listService = listService
        )
    }

    override val sessionService: SessionService by lazy {
        SessionServiceImpl(
            sessionRepo = sessionInfoRepository,
            appInfo = appInfo
        )
    }

    override val appAnalytics: AppAnalytics
        get() = analyticsHandle.appAnalytics


    override val listShopAnalytics: ListShopAnalytics
        get() = analyticsHandle.listShopAnalytics


    override val httpClientAnalytics: HttpClientAnalytics
        get() = analyticsHandle.httpClientAnalytics


    private val listService: ListService by lazy {
        ListServiceImpl(
            remoteApi = shoppingListApi,
            sessionService = sessionService,
            listRepo = listRepository,
            shoppingListStore = shoppingListStore,
            listShopAnalytics = listShopAnalytics
        )
    }

    private val dishService: DishService by lazy {
        DishServiceImpl(
            remoteApi = dishApi,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
    }

    private val userService: UserService by lazy {
        UserServiceImpl(
            remoteApi = userApi,
            sessionService = sessionService,
            listService = listService,
            applicationStateStore = applicationStateStore,
            tagService = tagService,
            analyticsHandle = analyticsHandle
        )
    }

    private val syncService: SyncService by lazy {
        SyncServiceImpl(
            sessionService = sessionService,
            applicationStateStore = applicationStateStore,
            userApi = userApi,
            tagService = tagService,
            listService = listService,
            layoutService = layoutService,
            appInfo = appInfo,
            listShopAnalytics = listShopAnalytics,
            analyticsHandle = analyticsHandle
        )
    }

    private val tagService: TagService by lazy {
        TagServiceImpl(
            tagApi = tagApi,
            tagRepo = tagRepository,
            layoutService = layoutService,
            sessionService = sessionService,
            tagTreeStore = tagTreeStore,
            appInfo = appInfo,
            listShopAnalytics = listShopAnalytics
        )
    }

    private val layoutService: LayoutService by lazy {
        LayoutServiceImpl(
            layoutApi = layoutApi,
            layoutRepo = layoutRepository,
            appInfo = appInfo,
            sessionService = sessionService,
            listShopAnalytics = listShopAnalytics
        )
    }

    private val layoutApi: LayoutApi by lazy {
        LayoutApiImpl(
            remoteApi = listShopRemoteApi
        )
    }
    private val dishApi: DishApi by lazy {
        DishApiImpl(
            remoteApi = listShopRemoteApi,
            analyticsHandle = analyticsHandle

        )
    }

    private val layoutRepository: LayoutRepository by lazy {
        LayoutRepositoryImpl(
            listShopDatabase = listShopDatabase
        )
    }

    private val tagRepository: TagRepositoryImpl by lazy {
        TagRepositoryImpl(
            listShopDatabase = listShopDatabase
        )
    }


    private val listRepository: ListRepositoryImpl by lazy {
        ListRepositoryImpl(
            listShopDatabase = listShopDatabase,
            sessionService = sessionService
        )
    }

    private val sessionInfoRepository: SessionInfoRepository by lazy {
        SessionInfoRepositoryImpl(
            listShopDatabase = listShopDatabase
        )
    }


    protected val listShopDatabase: ListShopDatabase by lazy {
        ListShopDatabase(
            sqlDriver = sqlDriver,
            analytics = listShopAnalytics
        )
    }

    private val listShopRemoteApi: ListShopRemoteApi by lazy {
        ListShopRemoteApiImpl(
            engine = clientEngine,
            sessionService = sessionService,
            appInfo = appInfo,
            httpClientAnalytics = httpClientAnalytics,
            listShopAnalytics = listShopAnalytics
        )
    }

    private val tagApi: TagApi by lazy {
        TagApiImpl(
            remoteApi = listShopRemoteApi
        )
    }

    private val userApi: UserApi by lazy {
        UserApiImpl(
            remoteApi = listShopRemoteApi
        )
    }

    private val shoppingListApi: ShoppingListApi by lazy {
        ShoppingListApiImpl(
            remoteApi = listShopRemoteApi,
            listShopAnalytics = listShopAnalytics
        )
    }


}
