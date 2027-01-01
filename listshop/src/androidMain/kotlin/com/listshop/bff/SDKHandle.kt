package com.listshop.bff

import com.listshop.analytics.AppAnalytics
import com.listshop.bff.services.*
import com.listshop.bff.ucp.*

data class SDKHandle(
    override val application: Application,
    override val capabilities: Capabilities,
    override val environment: Environment,
    private val lifetime: AutoCloseable,
    override val observables: Observables,
    override val onboardingUCP: OnboardingUCP,
    override val dashboardUCP: DashboardUCP,
    override val tagUCP: TagUCP,
    override val listManagementUCP: ListManagementUCP,
    override val listUCP: ListUCP,
    val sessionService: SessionService,
    override val synchronization: Synchronization,
    override val systemUCP: SystemUCP,
    val appAnalytics: AppAnalytics,
) : ListShopBFF, AutoCloseable {
    override fun close() = lifetime.close()
}
