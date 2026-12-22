package com.listshop.bff

import com.listshop.bff.services.Application
import com.listshop.bff.services.Capabilities
import com.listshop.bff.services.Environment
import com.listshop.bff.services.Observables
import com.listshop.bff.services.Synchronization
import com.listshop.bff.ucp.DashboardUCP
import com.listshop.bff.ucp.ListManagementUCP
import com.listshop.bff.ucp.ListUCP
import com.listshop.bff.ucp.OnboardingUCP
import com.listshop.bff.ucp.SystemUCP
import com.listshop.bff.ucp.TagUCP

interface ListShopBFF {
    val environment: Environment
    val application: Application
    val capabilities: Capabilities
    val observables: Observables
    val synchronization: Synchronization

    val listUCP: ListUCP
    val listManagementUCP: ListManagementUCP
    val onboardingUCP: OnboardingUCP
    val dashboardUCP: DashboardUCP
    val systemUCP: SystemUCP
    val tagUCP: TagUCP

    fun close()
}




