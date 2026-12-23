package com.listshop.bff

import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.OfflineReason
import com.listshop.bff.services.impl.EnvironmentImpl
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class EnvironmentImplTest {
    private val store = ApplicationStateStore()
    private val connectivity get() = store.currentApplicationState.value.connectivity

    @Test
    fun startupAndRetriesUseCappedBackoff() = runTest {
        val attempts = mutableListOf<Long>()
        val env = EnvironmentImpl(store, backgroundScope) {
            attempts.add(currentTime)
            attempts.size == 7
        }
        env.networkAvailable()
        assertFalse(env.checkAtStartup())
        assertEquals(ConnectivityState.Offline(OfflineReason.ServerUnreachable), connectivity)
        advanceTimeBy(100_000)
        assertEquals(listOf(0L, 3000L, 8000L, 18000L, 38000L, 63000L, 88000L), attempts)
        assertEquals(ConnectivityState.Online, connectivity)
    }

    @Test
    fun noProbeUntilNetworkIsStableAndDuplicatesDoNotRestartTimer() = runTest {
        var calls = 0
        val env = EnvironmentImpl(store, backgroundScope) { calls++; true }
        env.networkLost()
        assertFalse(env.checkAtStartup())
        assertEquals(ConnectivityState.Offline(OfflineReason.NoNetwork), connectivity)
        env.networkAvailable()
        advanceTimeBy(2000)
        env.networkLost()
        advanceTimeBy(5000)
        env.networkAvailable()
        advanceTimeBy(2000)
        env.networkAvailable()
        advanceTimeBy(1000)
        assertEquals(0, calls)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(ConnectivityState.Online, connectivity)
    }

    @Test
    fun switchReplacesBackoffAndForegroundResumesImmediately() = runTest {
        val attempts = mutableListOf<Long>()
        val env = EnvironmentImpl(store, backgroundScope) {
            attempts.add(currentTime)
            false
        }
        assertFalse(env.checkAtStartup())
        advanceTimeBy(4000)
        env.networkChanged()
        advanceTimeBy(3000)
        runCurrent()
        assertEquals(listOf(0L, 3000L, 7000L), attempts)
        env.enterBackground()
        advanceTimeBy(60_000)
        assertEquals(3, attempts.size)
        env.enterForeground()
        env.enterForeground()
        runCurrent()
        assertEquals(listOf(0L, 3000L, 7000L, 67000L), attempts)
    }

    @Test
    fun probeTimesOutAndLossCancelsRetry() = runTest {
        var calls = 0
        val env = EnvironmentImpl(store, backgroundScope) { calls++; awaitCancellation() }
        assertFalse(env.checkAtStartup())
        assertEquals(5000L, currentTime)
        env.networkLost()
        advanceTimeBy(60_000)
        assertEquals(1, calls)
        assertEquals(ConnectivityState.Offline(OfflineReason.NoNetwork), connectivity)
    }

    @Test
    fun lossDuringStartupReleasesCallerAndRejectsLateSuccess() = runTest {
        val env = EnvironmentImpl(store, backgroundScope) {
            withContext(NonCancellable) { delay(1000) }
            true
        }
        val started = async { env.checkAtStartup() }
        runCurrent()
        assertEquals(ConnectivityState.Verifying, connectivity)
        env.networkLost()
        assertFalse(started.await())
        advanceTimeBy(2000)
        assertEquals(ConnectivityState.Offline(OfflineReason.NoNetwork), connectivity)
    }
}
