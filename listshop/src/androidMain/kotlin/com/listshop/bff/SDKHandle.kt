package com.listshop.bff

import com.listshop.analytics.AppAnalytics
import com.listshop.bff.services.*
import com.listshop.bff.ucp.*

data class SDKHandle(
    val application: Application,
    val capabilities: Capabilities,
    val environment: Environment,
    private val lifetime: AutoCloseable,
    val observables: Observables,
    val onboardingUCP: OnboardingUCP,
    val dashboardUCP: DashboardUCP,
    val tagUCP: TagUCP,
    val listManagementUCP: ListManagementUCP,
    val listUCP: ListUCP,
    val sessionService: SessionService,
    val synchronization: Synchronization,
    val systemUCP: SystemUCP,
    val appAnalytics: AppAnalytics,
) : AutoCloseable by lifetime
