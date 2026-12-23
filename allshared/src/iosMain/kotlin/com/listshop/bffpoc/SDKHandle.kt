package com.listshop.bffpoc

import com.listshop.analytics.AppAnalytics
import com.listshop.bff.services.Application
import com.listshop.bff.services.Environment
import com.listshop.bff.ListShopBFF
import com.listshop.bff.services.Observables
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.Capabilities
import com.listshop.bff.services.SessionService
import com.listshop.bff.services.Synchronization
import com.listshop.bff.ucp.DashboardUCP
import com.listshop.bff.ucp.ListManagementUCP
import com.listshop.bff.ucp.ListUCP
import com.listshop.bff.ucp.OnboardingUCP
import com.listshop.bff.ucp.SystemUCP
import com.listshop.bff.ucp.TagUCP

data class SDKHandle(
    override val environment: Environment,
    private val lifetime: AutoCloseable,
    override val application: Application,
    override val observables: Observables,
    override val capabilities: Capabilities,
    override val synchronization: Synchronization,
    override val listUCP: ListUCP,
    override val listManagementUCP: ListManagementUCP,
    override val onboardingUCP: OnboardingUCP,
    override val dashboardUCP: DashboardUCP,
    override val systemUCP: SystemUCP,
    override val tagUCP: TagUCP,


    val sessionService: SessionService,
    val appAnalytics: AppAnalytics,
) : ListShopBFF {
    override fun close() = lifetime.close()

}
