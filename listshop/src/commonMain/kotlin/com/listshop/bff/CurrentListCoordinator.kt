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
 * Each [select] supersedes earlier explicit selections, even for the same list ID.
 * Only a successful selection or [clear] invalidates the committed generation.
 * Background work captures a [snapshot] before fetching and passes it to [commit] or [publish].
 * Fetches can overlap. The mutex keeps the identity check and the resulting action together
 * so a new selection cannot register between persistence and publication.
 */
internal class CurrentListCoordinator(private val store: ShoppingListStore) {
    /** Identifies a selection generation by object identity, independent of the list ID. */
    class Snapshot

    private val mutex = Mutex()
    // Always acquire the session lock before the list lock, including during logout.
    private suspend fun <T> guarded(action: suspend () -> T): T = sessionCommit {
        mutex.withLock { action() }
    }

    private var generation = Snapshot()
    private var pendingSelection: Snapshot? = null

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
        guarded { pendingSelection = request }
        try {
            val result = fetch()
            if (result.list.externalId != id) return false
            return guarded {
                currentCoroutineContext().ensureActive()
                if (pendingSelection !== request) return@guarded false

                result.persist()
                store.publish(result.list)

                generation = request
                pendingSelection = null
                true
            }
        } finally {
            // A cancelled or superseded selection must never release a newer selection.
            withContext(NonCancellable) {
                mutex.withLock {
                    if (pendingSelection === request) pendingSelection = null
                }
            }
        }
    }

    /** Ordinary refreshes skip fetching while a selection is pending. */
    suspend fun snapshot(): Snapshot? = mutex.withLock { if (pendingSelection == null) generation else null }

    /** Startup and local reads can use the committed generation while a selection is fetching. */
    suspend fun committedSnapshot(): Snapshot = mutex.withLock { generation }

    /**
     * Runs [action] under the mutex if [snapshot] still identifies the committed generation.
     * Startup can publish while a selection is fetching. If the selection commits first,
     * its new generation makes the startup snapshot stale and the action is skipped.
     */
    suspend fun commit(snapshot: Snapshot?, action: suspend () -> Unit): Boolean = guarded {
        currentCoroutineContext().ensureActive()
        if (snapshot !== generation) return@guarded false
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

    suspend fun invalidateRequests() = guarded {
        generation = Snapshot()
        pendingSelection = null
    }

    /** Invalidates requests, clears persisted data when supplied and publishes null under the commit lock. */
    suspend fun clear(clearPersisted: suspend () -> Unit = {}) = guarded {
        generation = Snapshot()
        pendingSelection = null
        clearPersisted()
        store.publish(null)
    }
}
