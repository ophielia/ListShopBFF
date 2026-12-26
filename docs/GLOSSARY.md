# ListShop glossary

These terms describe the [LS-2682 online and offline design](design/LS-2682-online-offline.md) shared by Android, iOS
and the ListShop BFF (Backend for Frontend). The BFF is the shared Kotlin Multiplatform layer that manages local data,
server communication and access decisions.

[Operations](#operations) · [Connectivity](#connectivity) · [Authentication and authorization](#authentication-and-authorization) · [Synchronization](#synchronization) · [List data](#list-data) · [Client communication](#client-communication) · [SDK ownership](#sdk-ownership) · [Typed errors](#typed-errors)

## Operations

| Term                      | Meaning                                                                                                                                                                                                       | Example                                                                                        |
|---------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------|
| **Modification**          | A shopper’s change to the current list. The BFF saves it locally before attempting a server write.                                                                                                            | Check off bread.                                                                               |
| **Retrieval**             | A request to read list data from the server.                                                                                                                                                                  | Load the current list at startup.                                                              |
| **Refresh**               | Retrieve the latest server list, then save and publish it if the response is still valid. Editing remains available.                                                                                          | After bread is checked off, the refreshed list also shows milk added by another shopper.       |
| **Merge**                 | The server operation that processes a submitted list using the existing V2 conflict rules and returns the resulting server list.                                                                              | Submit the list containing an offline check-off. The server decides which changes apply.       |
| **Reconciliation**        | The BFF process of bringing a server-backed local list into agreement with the server. It checks whether a decision is needed, coordinates the merge and applies the result. Editing pauses during the merge. | After reconnecting, reconcile even if only another shopper made changes.                       |
| **Connectivity recovery** | The process of restoring access to ListShop after an interruption. The BFF checks network stability and server readiness, retries when appropriate and initiates reconciliation for eligible lists.           | Wi-Fi drops, cellular becomes available and the BFF verifies that ListShop can serve requests. |

**Refresh coordinator** — The BFF component that waits for outstanding modifications to finish, then starts one
requested retrieval immediately. Overlapping edits can share a refresh. The client owns the roughly one-second
presentation delay.

**Stale response** — A result that can no longer safely replace the current list. Starting an edit invalidates an
earlier read, even if the edit finishes before that read returns. The coordinator discards the stale result. If the
writes succeeded, a fresh read is sufficient.

**Synchronization manager** — The BFF component responsible for reconciliation, pending changes and decisions that
require shopper intervention.

## Connectivity

**Network availability** is the device’s report that a network connection exists. **Reachability** means the BFF can
reach a ready ListShop server. **Effective connectivity** is the BFF’s assessment of whether ordinary server calls can
proceed.

| State       | Meaning                                                                                                                                       |
|-------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `Unknown`   | The BFF has not yet assessed connectivity, typically during initialization.                                                                   |
| `Offline`   | The device has no network or ListShop is unreachable. Ordinary server calls are suspended. A provisioned device can still use the local list. |
| `Verifying` | The BFF is checking stability or readiness. Local editing remains available during verification.                                              |
| `Online`    | Ordinary server calls can proceed, subject to account and operation restrictions.                                                             |

**Stability window** — Three uninterrupted seconds of network availability after restoration or a network switch. A new
loss resets the window.

**Readiness probe** — A lightweight, unauthenticated request that checks whether ListShop and its essential dependencies
are ready. A successful probe confirms reachability. An authenticated list may still need reconciliation before online
features resume.

**Confirmed reconnect** — The BFF has verified reachability after a loss or network change. A switch from Wi-Fi to
cellular triggers verification even if the device reports continuous access.

**Retry backoff** — The increasing delay between failed readiness probes. A network change interrupts the wait. Probes
pause in the background or when no network is available.

**Offline indicator** — A client message shown after a sustained interruption. The BFF can suspend calls before the
indicator appears.

## Authentication and authorization

**Authentication** describes the shopper’s account and session. **Authorization** determines which operations that
account may perform. The BFF combines these permissions with connectivity and synchronization restrictions to determine
current availability.

| Account state         | Meaning                                                                                                                                             |
|-----------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------|
| `Anonymous`           | The shopper uses ListShop without an account. Their list stays local.                                                                               |
| `Authenticated`       | The shopper has a valid signed-in session. Protected operations are available when other conditions allow.                                          |
| `Logged out`          | The shopper explicitly signed out. Previous user-specific data was cleared. Any subsequent local list is independent.                               |
| `Session invalidated` | The server no longer accepts the session. Preserve the list and edits, allow local editing and suspend authenticated synchronization until sign-in. |

**Capability** — A business action or feature such as creating a list. Capabilities are grouped by domain and evaluated
globally in the MVP. A single screen can use several capabilities.

**Permission** — The current decision for a capability. `Allowed` means visible and executable. `Restricted` means
visible but blocked, with one reason. `Unavailable` means hidden and blocked.

**Capability snapshot** — The complete immutable set of current permissions exposed by `capabilities.state`. Synchronous
lookups use the latest snapshot. The application and capability snapshots share the same underlying facts.

**Access policy** — The BFF checks each operation centrally and publishes whether it is available. If several
restrictions apply, the client receives one reason in priority order.

| Priority           | Restriction reasons                                                                                                                      |
|--------------------|------------------------------------------------------------------------------------------------------------------------------------------|
| 1. Account         | `LOGIN_REQUIRED` requires sign-in. `ACCOUNT_REQUIRED` requires an account. `SESSION_INVALIDATED` requires reauthentication.              |
| 2. Connectivity    | `NO_NETWORK` means the device lacks a connection. `SERVER_UNREACHABLE` means ListShop cannot be reached despite reported network access. |
| 3. Synchronization | `SYNC_PENDING` means the operation must wait for pending changes, an active merge or a required decision to be resolved.                 |

**Routing policy** — Once an operation is permitted, the service uses this policy to determine whether to execute
locally or communicate with the server.

## Synchronization

**Synchronization** covers keeping a server-backed list consistent with the server, including pending edits,
reconciliation and the execution of shopper decisions.

| State                | Meaning                                                                                                                     |
|----------------------|-----------------------------------------------------------------------------------------------------------------------------|
| `Idle`               | No synchronization work is outstanding. An ordinary refresh can run in this state.                                          |
| `Pending`            | Locally saved changes await synchronization. This includes unresolved changes while a decision cannot be completed offline. |
| `Synchronizing`      | A merge or a selected resolution is in progress. Editing is temporarily disabled.                                           |
| `ResolutionRequired` | The shopper must choose how to proceed. The BFF supplies the reason and permitted choices.                                  |

**Resolution** — A choice to synchronize, discard local changes or save a separate list. Available choices depend on the
situation. Discard takes effect only when a replacement is ready. If connectivity is lost, the BFF preserves the
decision, switches to `Pending` and allows offline editing.

**Last successful synchronization** — The point when the BFF successfully applied the synchronized server list. Pending
edits more than 15 days after that point require a decision, regardless of when the edits were made. A missing date also
requires a decision, except for a known pending first upload after registration.

**Outstanding modification** — An individual edit whose operation has yet to finish. Once the server confirms the write,
waiting for a refresh alone does not make the edit pending synchronization.

**Unconfirmed write** — A request whose outcome is unknown, for example after a timeout. Preserve the edit and reconcile
on recovery. Replaying a write the server already processed can duplicate an addition.

### How the states fit together

| Situation                                                   | Connectivity | Account         | Synchronization |
|-------------------------------------------------------------|--------------|-----------------|-----------------|
| Shopper opens a saved list offline with no unsent edits     | `Offline`    | `Authenticated` | `Idle`          |
| Shopper checks off bread while offline                      | `Offline`    | `Authenticated` | `Pending`       |
| Network returns and the BFF checks readiness                | `Verifying`  | `Authenticated` | `Pending`       |
| Server confirms an online edit and a refresh is outstanding | `Online`     | `Authenticated` | `Idle`          |
| Shopper uses a local list without an account                | `Online`     | `Anonymous`     | `Idle`          |

## List data

- **Provisioning** — Initial download and local storage of required reference data, including tags and categories. A
  complete, usable set enables offline operation.
- **Current list** — The active shopping list. The MVP persists one current list on the device.
- **Server-backed list** — A local list associated with a specific list on the server. Its server identity survives
  periods offline.
- **Local persistence** — Saving data on the device so it survives restarting the app. A save can occur before the BFF
  publishes a change.
- **Retained removal** — A removed server item hidden from the shopper but kept locally with its ID and removal
  timestamp for reconciliation. Re-adding the same tag restores the item and clears the removal.
- **`lastChanged`** — The timestamp of an individual item’s latest modification. V2 compares it with the same server
  item’s timestamp, including time of day. The list’s last successful synchronization serves a separate purpose.

## Client communication

See the [BFF public interface implementation guide](design/LS-2682-public-interfaces.md) for Kotlin examples.

| Term                             | What the client receives                                                                                                                                                                     |
|----------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Observable application state** | A consistent snapshot of initialization, connectivity, account status and synchronization, including the current resolution request when required.                                           |
| **Capability state**             | The observable permission snapshot, published independently of application state.                                                                                                            |
| **Observable shopping list**     | The latest published list contents. Android and iOS use this separate stream to render the list.                                                                                             |
| **Publication**                  | The BFF makes a value available to observers. The client controls when to render or reorder visible items.                                                                                   |
| **Operation result**             | `BFFResult<Unit>` reports the success or failure of one modification. The caller does not wait for the subsequent refresh.                                                                   |
| **Event stream**                 | Transient notifications for active subscribers only, without replay or persistence. One example is a refresh failure after a successful write. Mandatory decisions stay in observable state. |
| **Optimistic feedback**          | Temporary client feedback before the operation finishes, such as immediately displaying a checkmark. New items appear when the BFF publishes them.                                           |

## SDK ownership

- **SDK handle** — The native application’s entry point to the shared BFF. One instance serves the application across
  multiple user sessions.
- **SDK scope** — The lifetime of BFF-owned application work such as initialization and connectivity recovery. It
  survives logout.
- **Session scope** — The lifetime of BFF work associated with the current shopper or local session. Accepted edits and
  refreshes survive navigation. Logout cancels this scope and replaces it.
- **Caller-owned work** — Work that can stop when the caller disappears, such as a search or a screen’s observation
  task. Cancelling a wait for an accepted edit leaves that edit running.
- **Disposal** — Calling `close()` releases SDK-owned resources and ends that instance’s lifetime. Repeated calls are
  harmless. Persisted data survives.
- **Use case provider (UCP)** — A public interface grouping business operations by domain, such as `ListUCP`.
- **SKIE** — The interoperability tool used when building the iOS framework. Small platform adapters can handle awkward
  Swift representations while the shared business API stays in Kotlin.

## Typed errors

**`LegacyBFFError`** — The structured error in `BFFResult.Failure`. The error family determines which reason types are
valid. The BFF keeps raw exceptions and diagnostic messages internal.

| Family            | Meaning                                                                                                                |
|-------------------|------------------------------------------------------------------------------------------------------------------------|
| `AccessDenied`    | Execution is blocked by a current restriction, such as `AccountRequired`.                                              |
| `Validation`      | A collection of typed input problems. Each reason implies its field and may carry parameters such as a minimum length. |
| `Authentication`  | An authentication attempt failed, for example because credentials were rejected.                                       |
| `Conflict`        | The request no longer fits the current situation, for example a response to an obsolete resolution dialog.             |
| `OperationFailed` | An allowed operation could not complete, for example because local persistence failed.                                 |
| `Unexpected`      | Fallback when no more specific case applies.                                                                           |

**Error message resolver** — Android or iOS code that translates typed reasons and parameters into localized messages.
Each client chooses where to present them. The public error supplies no free-text message.
