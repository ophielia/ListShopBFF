# How the BFF coordinates the current shopping list

Two decisions determine which list the shopper sees.

| Question | Owner |
| --- | --- |
| Which list should we use at authenticated online startup, and how should we obtain it? | [`SynchronizationCoordinator`](../../listshop/src/commonMain/kotlin/com/listshop/bff/services/impl/SynchronizationCoordinator.kt) chooses retrieval, merge or local fallback. |
| Is this result still current, and can we safely save and publish it? | [`CurrentListCoordinator`](../../listshop/src/commonMain/kotlin/com/listshop/bff/CurrentListCoordinator.kt) tracks explicit selections and guards changes to the current list. |

The coordinators overlap at **startup publication**. A network response can be correct for the requested list
and still be stale because the shopper has since selected another list. The synchronization coordinator supplies
a candidate. The current list coordinator checks whether it can still become visible.

## Authenticated online startup

```mermaid
sequenceDiagram
    participant App as ApplicationImpl
    participant Current as CurrentListCoordinator
    participant Sync as SynchronizationCoordinator
    participant Lists as ListServiceImpl
    App->>Current: committedSnapshot()
    Current-->>App: Generation A
    App->>Sync: loadOnlineList()
    Sync->>Lists: Read local list and fetch or merge as needed
    Lists-->>Sync: List result
    Sync-->>App: PendingList, if available
    App->>Current: publish(A, pending) after provisioning
    alt Generation A is still current
        Current->>Current: Run deferred persistence and publish
    else A selection committed or the store was cleared
        Current-->>App: Reject stale result
    end
```

[`ApplicationImpl`](../../listshop/src/commonMain/kotlin/com/listshop/bff/services/impl/ApplicationImpl.kt)
captures the generation before checking connectivity and compatibility. It can fetch a list while refreshing
reference data. Once provisioning succeeds, it can commit the list while the TagTree is still building.
Initialization reaches `Ready` after both startup tasks finish. Offline and unauthenticated startup use
`retrieveOrCreateLocalList()` directly and apply the same generation check before publication.

### How startup chooses a candidate

- **Matching local and selected server IDs.** Attempt a merge to protect possible offline edits. A ten-second
  timeout, a rejected merge result or a network or server failure leaves the local list available.
- **Missing selection or different IDs.** Fetch the selected list. Use the most recent server list when there
  is no selected ID or the selected list returns HTTP 404. Reject a response whose ID differs from the request.
- **Network or server failure during retrieval.** Prefer the saved local list. If none exists, try to create
  and save one. A 503 gives no evidence that the selected list was deleted.

[`ListServiceImpl`](../../listshop/src/commonMain/kotlin/com/listshop/bff/services/impl/ListServiceImpl.kt)
packages a fetched or merged list and its deferred local writes in a `PendingList`. For an already stored list,
the persistence callback does nothing. This lets the coordinator reject stale remote results before they
change storage or reach observers.

## Explicit selection

`ListUCP.setCurrentList(id)` calls `SetCurrentList`, which delegates to `ListServiceImpl.selectCurrentList(id)`.
This path goes directly through `CurrentListCoordinator.select()`.

1. Register a unique request as `pendingSelection`. A second request supersedes the first, even for the same ID.
2. Fetch outside the mutex and verify the response ID.
3. Under the mutex, check that this request is still the latest. If so, persist the list, publish it through
   `ShoppingListStore` and advance `generation`.
4. On failure or cancellation, remove the request only if it is still pending. The committed generation
   stays valid. An earlier explicit request remains superseded.

The mutex keeps the validity check, persistence and publication together relative to other coordinated actions.
It does not provide database rollback. Network calls run outside it.

## When startup and selection overlap

Suppose startup is loading list **111** using generation **A**. The shopper selects **222**.
Startup can finish while the selection is fetching.

| What finishes first? | What the shopper sees |
| --- | --- |
| Startup commits 111, then selection succeeds | 111 appears first. The selection publishes 222 and advances the generation. |
| Selection commits 222, then startup returns | 222 remains visible. Startup's generation A is stale, so its writes and publication are skipped. |
| Selection fails or is cancelled | Generation A remains valid. Startup can publish 111 or keep it visible if already published. |

This distinction explains the two snapshot methods. **`committedSnapshot()`** lets startup and local reads
capture the current generation during a selection. **`snapshot()`** returns null during a selection, so an
ordinary refresh can skip starting work against the previous list. **`clear()`** invalidates both outstanding
snapshots and pending selections, then publishes null. During logout, `clearCurrentList()` passes a deletion
callback to `clear` so the coordinator deletes the stored list before publishing null. It holds the same mutex
as list commits throughout cleanup. Calling `clear()` without a callback leaves storage unchanged.

## Where to make changes

Put retrieval, merge and fallback decisions in `SynchronizationCoordinator`. Put selection ordering and
stale-result checks in `CurrentListCoordinator`. Keep API and repository operations in `ListServiceImpl`.

The matching-ID merge is temporary. [LS-2698](https://listshop.myjetbrains.com/youtrack/issue/LS-2698)
covers direct retrieval when there are no pending edits and the five-second startup deadline.
See [increment 3 of the implementation plan](LS-2682-implementation-plan.md#3-coordinate-online-writes-reads-and-network-changes).

For executable examples, see [CurrentListCoordinatorTest](../../listshop/src/commonTest/kotlin/com/listshop/bff/CurrentListCoordinatorTest.kt)
and [ApplicationImplTest](../../listshop/src/commonTest/kotlin/com/listshop/bff/ApplicationImplTest.kt).
