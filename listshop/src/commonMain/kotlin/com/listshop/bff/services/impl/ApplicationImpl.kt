package com.listshop.bff.services.impl

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.ApplicationEventStore
import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.CurrentListCoordinator
import com.listshop.bff.data.bff.BFFEvent
import com.listshop.bff.exceptions.HttpClientException
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.services.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration.Companion.milliseconds

internal class ApplicationImpl(
    private val applicationStateStore: ApplicationStateStore,
    private val eventStore: ApplicationEventStore,
    private val sdkScope: CoroutineScope,
    private val syncService: SyncService,
    private val environment: EnvironmentImpl,
    private val listCoordinator: CurrentListCoordinator,
    private val sessionCoordinator: SessionCoordinator,
    private val analyticsHandle: AnalyticsHandle
) : Application {

    override fun initialize() {
        if (!sdkScope.isActive || !applicationStateStore.tryStartInitialization()) return

        sdkScope.launch {
            val result = try {
                initializeApplication()
            } catch (e: CancellationException) {
                // A replaced session can cancel startup while the SDK remains active.
                ensureActive()
                InitializationState.NotInitialized
            } catch (e: NonProvisionedException) {
                InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable)
            } catch (e: Exception) {
                InitializationState.Failed(InitializationFailure.UnexpectedError)
            }
            ensureActive()
            applicationStateStore.updateInitializationState(result)
        }
    }

    private suspend fun initializeApplication(): InitializationState {
        analyticsHandle.debug("Initializing application")
        val snapshot = listCoordinator.committedSnapshot()
        val online = when (checkStartupCompatibility()) {
            CompatibilityCheckResult.Compatible -> true
            CompatibilityCheckResult.Unknown -> false
            CompatibilityCheckResult.Incompatible ->
                return InitializationState.Failed(InitializationFailure.UpgradeRequired)
        }

        sessionCoordinator.restoreSession(snapshot, online)
        return InitializationState.Ready
    }

    private suspend fun checkStartupCompatibility(): CompatibilityCheckResult {
        val result = try {
            withTimeoutOrNull(5_000.milliseconds) {
                if (!environment.checkAtStartup()) return@withTimeoutOrNull CompatibilityCheckResult.Unknown
                syncService.checkClientApiCompatibility()
            }
        } catch (e: HttpClientException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (e: ServerErrorException) {
            null
        }
        if (result == null) environment.reportUnreachable()
        return result.takeIf { state.value.connectivity == ConnectivityState.Online }
            ?: CompatibilityCheckResult.Unknown
    }

    override val state: StateFlow<ApplicationState>
        get() = applicationStateStore.currentApplicationState
    override val events: SharedFlow<BFFEvent>
        get() = eventStore.events

}
