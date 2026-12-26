package com.listshop.bff

import com.listshop.bff.data.model.ShoppingList
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A [list] and the local writes needed to save it. The coordinator runs [persist]
 * only if the result is still current. Already stored lists need no writes.
 */
internal class PendingList(val list: ShoppingList, val persist: suspend () -> Unit = {})

/**
 * Coordinates explicit list selections with startup and background refreshes for one [ShoppingListStore].
 *
 * Each [select] invalidates earlier requests, even when selecting the same list again.
 * Background work captures a [snapshot] before fetching and passes it to [commit] or [publish].
 * Fetches can overlap. The mutex keeps the identity check and the resulting action together
 * so a new selection cannot register between persistence and publication.
 */
internal class CurrentListCoordinator(private val store: ShoppingListStore) {
    /** Identifies a selection generation by object identity, independent of the list ID. */
    class Snapshot

    private val mutex = Mutex()
    private var generation = Snapshot()
    private var selecting = false

    /**
     * Registers an explicit selection before calling [fetch] outside the mutex.
     * The fetch must defer local writes to [PendingList.persist].
     *
     * Returns true after saving and publishing the list, or false if the response ID
     * differs from [id] or the request was superseded. Exceptions propagate.
     * A failed selection does not reinstate earlier requests.
     */
    suspend fun select(id: String, fetch: suspend () -> PendingList): Boolean {
        val request = Snapshot()
        mutex.withLock {
            generation = request
            selecting = true
        }
        try {
            val result = fetch()
            if (result.list.externalId != id) return false
            return publish(request, result)
        } finally {
            // A cancelled or superseded selection must never release a newer selection.
            withContext(NonCancellable) {
                mutex.withLock {
                    if (generation === request) selecting = false
                }
            }
        }
    }

    /**
     * Returns the current generation for background work, or null during an explicit selection.
     *
     * [generation] always holds a [Snapshot]. While [selecting] is true, the stored list ID
     * may still belong to the previous selection. Returning null prevents work started in
     * that interval from committing, even if it finishes after the selection completes.
     */
    suspend fun snapshot(): Snapshot? = mutex.withLock { if (selecting) null else generation }

    /**
     * Runs [action] under the mutex if [snapshot] is still current. For example, an action
     * can read the local list and create one only if none exists.
     * Returns false without running [action] for a null or superseded snapshot.
     * Keep network calls outside [action] and avoid re-entering this coordinator from it.
     */
    suspend fun commit(snapshot: Snapshot?, action: suspend () -> Unit): Boolean = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (snapshot !== generation) return@withLock false
        action()
        true
    }

    /**
     * Persists [pending] before publishing its list to observers in the same [commit].
     * Returns false if the snapshot was rejected, skipping both operations.
     */
    suspend fun publish(snapshot: Snapshot?, pending: PendingList) = commit(snapshot) {
        pending.persist()
        store.publish(pending.list)
    }

    /** Invalidates outstanding requests and publishes null. Leaves local storage unchanged. */
    suspend fun clear() = mutex.withLock {
        generation = Snapshot()
        selecting = false
        store.publish(null)
    }
}
