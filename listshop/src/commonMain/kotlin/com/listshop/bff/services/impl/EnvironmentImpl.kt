package com.listshop.bff.services.impl

import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.Environment
import com.listshop.bff.services.OfflineReason
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

private val retryDelays = listOf(3_000L, 5_000L, 10_000L, 20_000L, 25_000L)
private const val STABILITY_MS = 3_000L
private const val PROBE_TIMEOUT_MS = 5_000L

internal class EnvironmentImpl(
    private val store: ApplicationStateStore,
    private val scope: CoroutineScope,
    private val probe: suspend () -> Boolean
) : Environment {
    // Network callbacks and probe completions can arrive on different threads.
    // One coroutine processes them in order and owns the mutable recovery state.
    private sealed interface Event {
        data class Start(val result: CompletableDeferred<Boolean>) : Event
        data object Unreachable : Event
        data object Available : Event
        data object Lost : Event
        data object Changed : Event
        data object Foreground : Event
        data object Background : Event
        data class Checked(val generation: Long, val ready: Boolean) : Event
    }

    private val events = Channel<Event>(Channel.UNLIMITED)
    private var networkAvailable: Boolean? = null
    private var foreground = true
    private var started = false
    private var generation = 0L
    private var attempt = 0
    private var job: Job? = null
    private var startup: CompletableDeferred<Boolean>? = null

    init {
        scope.launch {
            for (event in events) handle(event)
        }.invokeOnCompletion { events.cancel() }
    }

    override fun networkAvailable() {
        events.trySend(Event.Available)
    }

    override fun networkLost() {
        events.trySend(Event.Lost)
    }

    override fun networkChanged() {
        events.trySend(Event.Changed)
    }

    override fun enterForeground() {
        events.trySend(Event.Foreground)
    }

    override fun enterBackground() {
        events.trySend(Event.Background)
    }

    fun reportUnreachable() {
        events.trySend(Event.Unreachable)
    }

    suspend fun checkAtStartup(): Boolean {
        val result = CompletableDeferred<Boolean>()
        events.send(Event.Start(result))
        return result.await()
    }

    private fun handle(event: Event) {
        when (event) {
            is Event.Start -> {
                started = true
                startup?.complete(false)
                startup = event.result
                restart(0)
            }

            Event.Unreachable -> {
                if (online() && foreground && networkAvailable != false) recordFailure()
            }

            Event.Lost -> {
                networkAvailable = false
                restart(0)
            }

            Event.Available, Event.Changed -> {
                if (event == Event.Available && networkAvailable == true) return
                val wasUnknown = networkAvailable == null
                networkAvailable = true
                if (event == Event.Available && wasUnknown && (job != null || online())) return
                restart(STABILITY_MS)
            }

            Event.Background -> {
                foreground = false
                cancelProbe()
                finishStartup(false)
            }

            Event.Foreground -> {
                if (foreground) return
                foreground = true
                restart(0)
            }

            is Event.Checked -> {
                if (event.generation != generation) return
                job = null
                if (event.ready) {
                    attempt = 0
                    store.updateConnectivity(ConnectivityState.Online)
                } else {
                    recordFailure()
                }
                finishStartup(event.ready)
            }
        }
    }

    private fun recordFailure() {
        store.updateConnectivity(ConnectivityState.Offline(OfflineReason.ServerUnreachable))
        schedule(retryDelays[attempt])
        attempt = (attempt + 1).coerceAtMost(retryDelays.lastIndex)
    }

    private fun online() = store.currentApplicationState.value.connectivity == ConnectivityState.Online

    private fun cancelProbe() {
        generation++
        job?.cancel()
        job = null
    }

    private fun finishStartup(ready: Boolean) {
        startup?.complete(ready)
        startup = null
    }

    private fun restart(delayMs: Long) {
        cancelProbe()
        attempt = 0
        if (networkAvailable == false) {
            store.updateConnectivity(ConnectivityState.Offline(OfflineReason.NoNetwork))
            finishStartup(false)
        } else if (started && foreground) {
            store.updateConnectivity(ConnectivityState.Verifying)
            schedule(delayMs)
        } else {
            store.updateConnectivity(ConnectivityState.Unknown)
            finishStartup(false)
        }
    }

    private fun schedule(delayMs: Long) {
        val current = generation
        job = scope.launch {
            delay(delayMs)
            val ready = try {
                withTimeoutOrNull(PROBE_TIMEOUT_MS) { probe() } == true
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
                false
            } catch (e: Exception) {
                false
            }
            ensureActive()
            events.send(Event.Checked(current, ready))
        }
    }
}
