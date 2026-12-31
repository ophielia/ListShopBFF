package com.listshop.bff

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.AppInfo
import com.listshop.bff.client.MySettingsImpl
import com.listshop.bff.db.ListshopDb
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.SessionService
import com.listshop.bff.ucp.DashboardUCP
import com.listshop.bff.ucp.ListManagementUCP
import com.listshop.bff.ucp.ListUCP
import com.listshop.bff.ucp.OnboardingUCP
import com.listshop.bff.ucp.TagUCP
import com.russhwolf.settings.Settings
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import java.nio.file.Files

internal fun tagUCPStartup(analyticsHandle: AnalyticsHandle, appInfo: AppInfo): TagUCP {
    val locator = TestServiceLocator(analyticsHandle, appInfo)
    return locator.tagUCP
}

internal fun listUCPStartup(analyticsHandle: AnalyticsHandle, appInfo: AppInfo): ListUCP {
    val locator = TestServiceLocator(analyticsHandle, appInfo)
    return locator.listUCP
}

internal fun listManagementUCPStartup(analyticsHandle: AnalyticsHandle, appInfo: AppInfo): ListManagementUCP {
    val locator = TestServiceLocator(analyticsHandle, appInfo)
    return locator.listManagementUCP
}

internal fun onboardingUCPStartup(analyticsHandle: AnalyticsHandle, appInfo: AppInfo): OnboardingUCP {
    val locator = TestServiceLocator(analyticsHandle, appInfo)
    return locator.onboardingUCP
}

internal fun dashboardUCPStartup(
    analyticsHandle: AnalyticsHandle,
    appInfo: AppInfo
): DashboardUCP {
    val locator = TestServiceLocator(analyticsHandle, appInfo)
    return locator.dashboardUCP
}

internal fun sessionServiceStartup(analyticsHandle: AnalyticsHandle, appInfo: AppInfo): SessionService {
    val locator = TestServiceLocator(analyticsHandle, appInfo)
    return locator.sessionService
}

internal class TestServiceLocator(
    analyticsHandle: AnalyticsHandle,
    appInfo: AppInfo,
    val databaseFile: java.io.File = Files.createTempFile("bff-e2e-", ".db").toFile()
) : BaseServiceLocator(analyticsHandle, appInfo) {


    init {
        println("Test database: ${databaseFile.absolutePath}")
    }


    override public val sqlDriver: SqlDriver by lazy {
        val createSchema = databaseFile.length() == 0L
        JdbcSqliteDriver("jdbc:sqlite:${databaseFile.absolutePath}")
            .also { if (createSchema) ListshopDb.Schema.create(it) }
    }

    override val settings: Settings by lazy {
        MySettingsImpl()
    }

    override val clientEngine: HttpClientEngine by lazy { OkHttp.create() }

    fun setConnectivity(connectivity: ConnectivityState) {
        applicationStateStore.updateConnectivity(connectivity)
    }

    val testDBHelper: TestDatabaseHelper by lazy {
        TestDatabaseHelper(
            listShopDatabase = listShopDatabase
        )
    }
}
