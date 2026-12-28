# LS-2682 implementation plan

Phase 1 tickets created · 21 December 2026

Deliver one breaking SDK release in five demonstrable increments. Keep existing clients on their published SDK while
Android and iOS integrate development builds from the first increment. Keep the V2 server contract unchanged.
The [system design](LS-2682-online-offline.md) governs behavior and the [interface guide](LS-2682-public-interfaces.md)
governs exports and migration. See [current list coordination](current-list-coordination.md) for how startup,
synchronization and explicit selection interact in the BFF.

## What the experiment settles

Use direct SKIE collection of nullable shopping lists on
iOS. [LS-2691](https://listshop.myjetbrains.com/youtrack/issue/LS-2691) demonstrated live selection across tabs,
cancellation and replay with a shared handle. The PoC used `MainView.task` to exercise cancellation while
`ListViewModel.observeCurrentList()` ran the collection loop.

In production, `ListViewModel` owns the observation task. Start one collector per model, keep it active across tab
changes and cancel it when the model is retired. Avoid a task retaining the model indefinitely. A replacement model
receives the latest snapshot on subscription. `MainView` no longer starts or cancels collection.

A nil list clears presentation and keeps collection alive. An empty list renders normally. Application state tells the
user when startup has failed.

The [experiment](LS-2682-ios-observability-poc.md) retained edit fetches and skipped identical object replays. Retire
both once edits publish complete snapshots. Verify exact A → B → A, nil and empty on device because those cases only
passed in a simulated harness. Verify other Swift exports separately.

## Delivery sequence

### 1. Launch and select a list on both platforms

First prove a compatible signed-in installation can start, display a list, change selection and recover from failed
startup.

Build one app-owned handle with the five shared interfaces and domain UCPs. Inventory session, analytics and systemUCP
consumers before replacing initialization. Establish typed failures, session isolation and a single owner for publishing
list snapshots. Integrate both native startup paths and selection without rendering fetches.

Add one in-memory TagTree store per SDK handle. Expose `observables.tagTree: StateFlow<TagTree?>` on both platforms.
During initialization, publish a complete tree from provisioned or locally restored tags. Keep the existing persisted
tags as the source for offline startup. The current `TagTree` exposes mutable data and `append`. Restrict mutation to
the builder and publish fresh read-only snapshots. No screen needs to consume the tree in Phase 1.

**Exit** — Demonstrate complete and interrupted provisioning, offline restart, initialization retry, selection by
verified ID and observer recreation. Duplicate initialization and repeated close are safe. Cover AC-01, AC-02 and AC-09.
Increment 3 owns AC-03. Pending startup paths follow in increments 3 and 4.

### 2. Make local edits durable and enforce access

Persist each current-list change and pending status before publishing success. Preserve removal information across
restarts. Apply shared capabilities at execution as well as presentation. Connect both clients to snapshots and
individual operation results. Migrate offline navigation, account invitations and local tag search together.

**Exit** — Edit offline, terminate, reopen and inspect all four edit types. Inject a storage failure and change
permissions between rendering and submission. Demonstrate List Management through loss and recovery using controlled
connectivity. Cover AC-18–26.

### 3. Coordinate online writes, reads and network changes

After increment 1, connectivity work can proceed alongside increment 2. Use a controllable clock for readiness, retry,
network changes and foreground transitions. Join both streams before enabling online writes. Register writes before
dispatch and invalidate obsolete reads before persistence. Keep refresh independent of individual results. A timeout
preserves pending state without replaying the request. A rejection requests a protected read. HTTP 500 rolls back only
the failed edit.

[LS-2698](https://listshop.myjetbrains.com/youtrack/issue/LS-2698) owns [AC-03](LS-2682-online-offline.md#group-1--provisioning-and-startup),
transferred from LS-2695. Use increment 2’s pending-edit status to distinguish ordinary retrieval from a protected
merge. On authenticated online launch with no pending edits, probe immediately and retrieve the selected server list
without merging, even when local and server IDs match. Publish a successful response within five seconds. If the
selected list is missing, use the most recently updated available list. Verify the five-second local fallback and
late-response protection alongside AC-04.

**Exit** — Run overlapping writes in both completion orders, the bread/milk/eggs case, a late read after the five-second
startup fallback and loss between acknowledgement and refresh. Verify background suspension and the one-hour boundary.
Cover AC-03, AC-04, 10–14, 17, 53–60 and 62–64. Use a controlled merge boundary until increment 4.

### 4. Reconcile and resolve interruptions

Route startup, reconnect and foreground recovery through the same V2 coordinator. Protect pending data and timestamps
against late responses, termination and network changes. Block editing during reconciliation. Implement mandatory
decisions as persistent state with validated submissions. Integrate save, discard and missing-list paths on both
clients.

**Exit** — Start a merge at second 4 and exercise success at second 8 and timeout at second 14. Test timeout and HTTP
500 with and without edits, exactly 15 days versus older data, unknown timestamps, interrupted copy creation and
obsolete dialogs. Repeat earlier recovery tests with real coordination. Cover AC-05–08, 15–16, 27–31, 33–42, 61 and
65–66.

### 5. Complete account transitions and release

Reuse decision handling for anonymous sign-in, registration, invalidation and logout. Verify account ownership before
applying any response. Finish native localized error mapping and remove remaining legacy entry points. Keep the handle
and application observers alive across logout.

**Exit** — Demonstrate interrupted registration, same-account recovery, logout with pending edits and a late response
from the previous account. Cover AC-43–52. Require evidence for all 65 approved scenarios on Android and iOS plus
the [contract checks](LS-2682-public-interfaces.md#contract-checks-for-implementation). AC-32 was removed. Record
accepted V2 removal and duplicate-add risks in release notes.

## Phase 1 tickets

Implementation parent is [LS-2692](https://listshop.myjetbrains.com/youtrack/issue/LS-2692). LS-2686–2691 remain the
experiment record. Each ticket includes its own tests.

| Key                                                                  | Deliverable                                                     | Requires                               | Evidence for closing                                                                                                                                                |
|----------------------------------------------------------------------|-----------------------------------------------------------------|----------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| A [LS-2693](https://listshop.myjetbrains.com/youtrack/issue/LS-2693) | BFF handle, lifecycle and exported contracts                    | Consumer inventory within A            | Both clients compile against development exports, close cancels work and replacement retains storage                                                                |
| E [LS-2694](https://listshop.myjetbrains.com/youtrack/issue/LS-2694) | BFF client-wide TagTree store and observable                    | A                                      | Both native exports compile. Verify initial null, publication, late subscription, replacement without mutating earlier snapshots and stability across list switches |
| B [LS-2695](https://listshop.myjetbrains.com/youtrack/issue/LS-2695) | BFF provisioning, initialization and current-list publication   | A, E                                   | Verify tree publication on fresh provisioning and offline restart. Cover AC-01, AC-02 and AC-09, retry, duplicate calls, verified selection and stale-session tests        |
| C [LS-2696](https://listshop.myjetbrains.com/youtrack/issue/LS-2696) | iOS startup and direct SKIE collection owned by `ListViewModel` | A for compilation, B for demonstration | One collector across tabs, cancellation on model teardown, replay on replacement, live round trip, nil, empty and startup failure verified                          |
| D [LS-2697](https://listshop.myjetbrains.com/youtrack/issue/LS-2697) | Android startup and lifecycle-aware collection                  | A for compilation, B for demonstration | Live round trip, nil, empty, startup failure, cancellation and replay across activity recreation without duplicate work                                             |

Split later increments into shared behavior and native integration tickets at each review. Assign every AC to a
verification ticket or implementation ticket and record platform evidence before closing the increment. Defer post-MVP
items listed in the system design.
