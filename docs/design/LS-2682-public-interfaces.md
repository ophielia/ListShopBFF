# LS-2682 — BFF public interfaces

Implementation guide · 20 December 2026 · Design only

The shared BFF owns business rules, availability and list freshness. Android and iOS report their environment, request
business operations and present the results. A screen can discover what the shopper may do without reconstructing the
account, connectivity or synchronization rules.

This guide defines the agreed behavior at the SDK boundary. Kotlin declarations illustrate the proposed API. LS-2682 is
a breaking SDK release. The native app owns one SDK instance across sessions. Its public contract uses idiomatic Kotlin,
with selective iOS adaptations and typed errors. The [system design](LS-2682-online-offline.md) defines timing,
persistence, the existing V2 merge rules
and [acceptance criteria](LS-2682-online-offline.md#approved-acceptance-criteria). See the [glossary](../GLOSSARY.md)
for shared terminology.

[Ownership](#sdk-lifetime-and-ownership) · [Typed errors](#typed-errors) · [Swift interoperability](#swift-interoperability) · [Migration](#breaking-release-and-migration) · [Verification](#contract-checks-for-implementation)

## Public surface

```kotlin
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
```

| Client need                          | Entry point                                                  | Contract                                          |
|--------------------------------------|--------------------------------------------------------------|---------------------------------------------------|
| Report network and lifecycle changes | [environment](#environment)                                  | One-way notifications                             |
| Start the app or retry setup         | [application.initialize()](#application)                     | Completion and failure through state              |
| Render the application shell         | [application.state](#application)                            | Latest immutable application snapshot             |
| Present a transient warning          | [application.events](#events)                                | Active subscribers only                           |
| Decide what to show or enable        | [capabilities](#capabilities)                                | One observable snapshot and synchronous lookups   |
| Display the current list             | [observables.currentShoppingList](#observable-business-data) | Latest published business object                  |
| Answer a mandatory decision          | [synchronization.resolve()](#synchronization)                | Original request, typed choice and direct outcome |
| Perform a business operation         | [Domain UCPs](#business-operations)                          | Existing use case providers and direct results    |
| Dispose of the SDK                   | [close()](#sdk-lifetime-and-ownership)                       | Terminal, idempotent cleanup                      |

## SDK lifetime and ownership

Each native application creates and retains one SDK handle. Android can use the existing Koin-managed `SdkManager` and
iOS can retain the handle in `AppModel`. Shared Kotlin imposes no global singleton. `startSDK(...)` constructs the
infrastructure. `application.initialize()` starts application work on that instance.

| Lifetime | Owner                                                                           | Work and cancellation                                                                                                                                                                         |
|----------|---------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| SDK      | Native application owns the handle. The BFF owns its root coroutine scope.      | Initialization, readiness checks, recovery scheduling and state publication survive navigation and account changes.                                                                           |
| Session  | The BFF owns a replaceable child scope for the active account or local session. | Accepted current-list modifications, coordinated refreshes, reconciliation and decision execution survive screen dismissal. Logout cancels the old scope and creates a fresh session context. |
| Caller   | Native application or screen that started the work                              | Screen-specific searches, detail queries and observation tasks end when the caller cancels them. Keep application-wide observers with the application owner.                                  |

**Leaving a screen.** A suspend function can wait for work owned by the session. If the caller disappears after an edit
is accepted, cancel its wait and let the BFF complete the edit and publication. A later subscriber sees the latest list.
A search for the previous screen can stop immediately.

**Logout.** Apply the pending-edit confirmation before ending the session. Invalidate previous requests, cancel session
work and clear user-specific data. Keep the initialized SDK and its application-level subscriptions. A late server
response cannot restore the old session.

**Backgrounding.** Follow the [lifecycle rules](LS-2682-online-offline.md#lifecycle-after-provisioning) without
disposing of the SDK. Preserve changes as they happen so recovery also works after abrupt process termination.

**Disposal.** Call `bff.close()` when replacing the handle, ending a test or performing orderly shutdown where
available. Cancel SDK and session work, stop scheduled retries, attempt to cancel outstanding requests and release
SDK-owned resources such as HTTP clients and database connections. Native owners detach their observers and callbacks.
Keep persisted data intact. Repeated calls are harmless. Further use requires a new instance.

## Environment

```kotlin
interface Environment {
    fun networkAvailable()
    fun networkLost()
    fun networkChanged()
    fun enterForeground()
    fun enterBackground()
}
```

- Report initial facts as they become known. Environment events and initialization can arrive in either order. The BFF
  can load local data while connectivity is unknown.
- The BFF tolerates duplicate reports. A genuine network switch still requires `networkChanged()`, including Wi-Fi to
  Wi-Fi or Wi-Fi to cellular without an intervening loss.
- The BFF owns verification, retry scheduling and
  the [one-hour foreground rule](LS-2682-online-offline.md#lifecycle-after-provisioning). The client never invokes a
  merge in response to a network callback.

## Application

```kotlin
interface Application {
    fun initialize()
    val state: StateFlow<ApplicationState>
    val events: SharedFlow<BFFEvent>
}

data class ApplicationState(
    val initialization: InitializationState,
    val connectivity: ConnectivityState,
    val authentication: AuthenticationState,
    val synchronization: SynchronizationState
)

sealed interface InitializationState {
    data object NotInitialized : InitializationState
    data object Initializing : InitializationState
    data object Ready : InitializationState
    data class Failed(val reason: InitializationFailure) : InitializationState
}

enum class InitializationFailure {
    ConnectionRequired, ReferenceDataUnavailable,
    LocalStorageUnavailable, UnexpectedError
}

sealed interface ConnectivityState {
    data object Unknown : ConnectivityState
    data object Verifying : ConnectivityState
    data object Online : ConnectivityState
    data class Offline(val reason: OfflineReason) : ConnectivityState
}

enum class OfflineReason { NoNetwork, ServerUnreachable }

enum class AuthenticationState {
    Anonymous, Authenticated, LoggedOut, SessionInvalidated
}

sealed interface SynchronizationState {
    data object Idle : SynchronizationState
    data object Pending : SynchronizationState
    data object Synchronizing : SynchronizationState
    data class ResolutionRequired(
        val resolution: ResolutionRequest
    ) : SynchronizationState
}
```

`initialize()` starts work from `NotInitialized`, retries from `Failed` and has no effect while `Initializing` or
`Ready`. It returns no `LegacyBFFResult`. Observe the state for completion and failure. The failure categories above are
examples for the first implementation.

`Ready` means the provisioned app is usable, including offline. Incomplete first-time provisioning can produce `Failed`.
An unavailable server alone does not prevent a provisioned app from opening its local list. An offline shopper can be
`Authenticated` and `Idle`. An authenticated shopper can also have a mandatory decision pending.

State values carry their associated information. In particular, `ResolutionRequired` contains the entire request. There
is no separate nullable decision or permissions field on `ApplicationState`. The BFF publishes permissions through
`capabilities`.

### Events

```kotlin
sealed interface BFFEvent {
    data object ShoppingListRefreshFailed : BFFEvent
}
```

Events describe what happened. Clients choose the localized wording and presentation. Deliver each event to active
subscribers, with zero replay and no persistence. An event emitted with no subscribers may be missed. Prefer one
application-level observer for user-facing messages to avoid duplicate notifications.

For example, after a confirmed write a refresh can fail with HTTP 500. The original operation stays successful. Publish
the saved list and issue one refresh warning. An explicit edit failure already returned through `LegacyBFFResult` must
not produce a duplicate event. Required decisions and persistent restrictions remain observable until resolved.

## Capabilities

```kotlin
sealed interface Capability

// Representative groups. Finalize the supported members per domain.
enum class ItemCapability : Capability { AddSimple, Remove, CheckOff }
enum class ListCapability : Capability { Create, Switch, Rename, Delete }
enum class TagCapability : Capability { Search, Create }

sealed interface Permission {
    data object Allowed : Permission
    data object Unavailable : Permission
    data class Restricted(val reason: RestrictionReason) : Permission
}

enum class RestrictionReason {
    AccountRequired, LoginRequired, SessionInvalidated,
    NoNetwork, ServerUnreachable, SynchronizationPending
}

interface CapabilityState {
    fun permissionFor(capability: Capability): Permission
    fun isVisible(capability: Capability): Boolean
    fun isAllowed(capability: Capability): Boolean
}

interface Capabilities {
    val state: StateFlow<CapabilityState>

    fun permissionFor(capability: Capability): Permission
    fun isVisible(capability: Capability): Boolean
    fun isAllowed(capability: Capability): Boolean
}
```

| Permission           | Visible | Executable | Client use                                                     |
|----------------------|---------|------------|----------------------------------------------------------------|
| `Allowed`            | Yes     | Yes        | Offer the operation.                                           |
| `Restricted(reason)` | Yes     | No         | Explain the restriction and offer a relevant next step.        |
| `Unavailable`        | No      | No         | Omit functionality the product does not offer to this shopper. |

Use the same immutable snapshot for all decisions in a single render. The synchronous convenience methods delegate to
the latest snapshot. For example, an anonymous shopper can see **Create list**. `Restricted(AccountRequired)` lets the
client present “Create an account to add a list” without checking user status. A temporary outage normally keeps the
feature visible.

The central access policy derives both capability decisions and application state from the same internal facts. The two
streams can reach observers at different times. Recheck access at execution even when the last rendered permission was
`Allowed`. Return one restriction reason, prioritizing account requirements, then connectivity, then synchronization.
Map Kotlin reason names to the [glossary terms](../GLOSSARY.md#authentication-and-authorization), such as
`AccountRequired` for `ACCOUNT_REQUIRED`.

**Scope.** Global capabilities are grouped by business domain. Distinguish a permitted search of cached tags from a
restricted request to create a tag. Routing chooses the search source. Future amount entry and free-text entry can have
independent permissions. Contextual checks for a particular list, paid entitlements and rollout configuration are
deferred. No `Limited` outcome is needed.

## Observable business data

```kotlin
interface Observables {
    val tagTree: StateFlow<TagTree?>
    val currentShoppingList: StateFlow<ShoppingList?>
}
```

`observables.tagTree` exposes the latest complete tree to all clients of the same SDK handle. Its initial value is
`null` until reference data is available. The BFF builds a fresh snapshot for each replacement and keeps mutation
internal. Late subscribers receive the current tree immediately. Switching shopping lists leaves the tree intact.

`null` means no list has been published for the current context. An empty list is a valid business object. Keep a
published list available during ordinary refresh and reconciliation. On logout, clear the former account’s data and
reject late results. New subscribers receive the latest value without an explicit retrieval call.

The observable list is the sole source of rendered rows. Android and iOS retain their existing immediate checkmark
feedback and delayed reordering. Adding an item can show progress while awaiting publication. The BFF adds no
presentation delay. Do not expose repository entities or intermediate working copies.

## Business operations

Use the existing domain UCPs. Remove `ConnectionStatus` from business signatures. Central enforcement and service
routing stay outside individual use cases. A representative target signature on `ListUCP` is shown below.

```kotlin
suspend fun checkOffItem(
    listId: String?,
    itemId: String?,
    tagId: String,
    checkedOff: Boolean
): BFFResult<Unit>
```

Add, remove, check and uncheck return `BFFResult<Unit>` when their own outcome is known. Other operations retain
appropriate typed results. The [refresh coordinator](LS-2682-online-offline.md#refresh-coordination) waits for
outstanding modifications, initiates one eligible retrieval immediately and discards stale responses. Neither a refresh
nor an individual write result starts a merge by itself.

| Outcome                                          | Result and publication                                                                          |
|--------------------------------------------------|-------------------------------------------------------------------------------------------------|
| Local persistence fails                          | Return failure and leave the published list unchanged. Send no write.                           |
| Local-only edit succeeds                         | Persist, publish and return success.                                                            |
| Online write succeeds                            | Return success independently. Publish the accepted server refresh when available.               |
| Write times out after local save                 | Publish local data and return success. Preserve the pending edit and enter recovery.            |
| Write returns HTTP 500                           | Revert only that edit, publish the correction and return failure.                               |
| Write returns HTTP 400 or 403                    | Return failure and request a coordinated authoritative refresh. Protect newer edits.            |
| Refresh returns HTTP 500 after a confirmed write | Publish local data, stay online and emit a transient refresh warning. Keep the write confirmed. |

## Typed errors

Retain `BFFResult<T>` for direct operation outcomes. Replace the former type, subtype and message fields with a sealed
`LegacyBFFError` family. A family accepts only its own reasons. Add reasons incrementally when callers can use a
distinction. The example reason names below illustrate that convention and do not prescribe a complete catalog.

```kotlin
sealed interface BFFResult<out T> {
    data class Success<T>(val value: T) : BFFResult<T>
    data class Failure(val error: BFFError) : BFFResult<Nothing>
}

sealed interface BFFError {
    data class AccessDenied(val reason: RestrictionReason) : BFFError
    data class Validation(val reasons: List<ValidationReason>) : BFFError {
        init { require(reasons.isNotEmpty()) }
    }
    data class Authentication(val reason: AuthenticationFailure) : BFFError
    data class Conflict(val reason: ConflictReason) : BFFError
    data class OperationFailed(val reason: FailureReason) : BFFError
    data object Unexpected : BFFError
}

// Illustrative reasons, introduced only as corresponding cases arise.
sealed interface ValidationReason {
    data object InvalidEmail : ValidationReason
    data class PasswordTooShort(val minimumLength: Int) : ValidationReason
}

enum class AuthenticationFailure { InvalidCredentials }
enum class ConflictReason { StaleResolution, ResolutionInProgress }
enum class FailureReason { LocalStorageUnavailable, ServerFailure }
```

**Validation.** Collect all applicable reasons in one failure. For example, an invalid email and a short password can be
presented together. The reason identifies the field implicitly. Each native resolver maps the reason to a localized
message and the client chooses where to display it. Structured values such as `minimumLength` supply message parameters.
There is no separate field identifier or public free-text error message.

**Mapping.** Android and iOS refactor their existing error resolvers to consume the typed cases. Keep exceptions, HTTP
response bodies, stack traces and diagnostic messages inside the BFF. Log technical detail internally and use
`Unexpected` for an unmapped failure. Never require either client to parse text or network codes.

| Situation                                               | Public outcome                                                                                                   |
|---------------------------------------------------------|------------------------------------------------------------------------------------------------------------------|
| Account access changes before submission                | `AccessDenied` carries the same `RestrictionReason` as the current restriction.                                  |
| Credentials rejected during sign-in                     | `Authentication` describes the failed authentication attempt.                                                    |
| An old dialog responds after reconnect                  | `Conflict` can identify a stale request. Preserve the current decision.                                          |
| A second submission arrives while the first is running  | `Conflict` can identify a resolution in progress. Execute once.                                                  |
| A local edit cannot be saved                            | `OperationFailed` identifies the storage failure. Leave the published list intact.                               |
| An online write times out after a successful local save | Return success, preserve the pending edit and start recovery. The timeout remains an internal technical failure. |

Keep failures in their proper channel. Initialization failure lives in `InitializationState.Failed`. A mandatory
decision lives in `ResolutionRequired`. A background refresh warning is a transient event. Do not duplicate these as a
second user-facing failure for the same operation.

## Synchronization

```kotlin
interface Synchronization {
    suspend fun resolve(
        request: ResolutionRequest,
        resolution: Resolution
    ): BFFResult<Unit>
}

class ResolutionRequest internal constructor(
    internal val requestId: String,
    val reason: ResolutionReason,
    val listName: String,
    val lastSynchronized: Instant?,
    val availableActions: List<ResolutionAction>
)

enum class ResolutionReason {
    SynchronizationOverdue, SynchronizationDateUnknown,
    OriginalListMissing, SynchronizationFailed, AnonymousListOnSignIn
}

enum class ResolutionAction { Synchronize, DiscardLocalChanges, SaveAsNewList }

sealed interface Resolution {
    data object Synchronize : Resolution
    data object DiscardLocalChanges : Resolution
    data class SaveAsNewList(val name: String) : Resolution
}
```

The request describes the choices. The response contains the selected action and any shopper input. Clients pass the
original request back unchanged. The opaque ID illustrates one internal identity mechanism. Clients never construct or
compare IDs. Only the BFF initiates automatic synchronization.

| Reason                                                            | Synchronize | Discard | Save as new |
|-------------------------------------------------------------------|-------------|---------|-------------|
| More than 15 days since last successful sync                      | Yes         | Yes     | Yes         |
| Unknown sync date, except a known first upload after registration | Yes         | Yes     | Yes         |
| Original list missing with pending edits                          | No          | Yes     | Yes         |
| Merge returned HTTP 500 with pending edits                        | No          | No      | Yes         |
| Populated anonymous list on sign-in to an existing account        | No          | Yes     | Yes         |

1. Observe `ResolutionRequired` and present only the supplied actions. Show `listName` and the last synchronization date
   where relevant. Construct the editable, localized “Offline copy” suggestion in the client. Pass the chosen name to
   `SaveAsNewList`.
2. Validate the request identity and selected action together. Accept only one submission. Reject stale, duplicate or
   unsupported responses without altering the current list or superseding a newer decision.
3. Publish `Synchronizing` and prevent edits and repeat submissions during execution. On success publish the resulting
   list and return to `Idle`. Keep local contents until a replacement is ready, including for discard.
4. If connectivity fails, invalidate the old prompt, preserve unresolved work, publish `Pending` and allow offline
   edits. On recovery reassess the choices before automatic reconciliation. A response to the old prompt cannot apply to
   the new request. An online failure requiring intervention returns to `ResolutionRequired`.

A successful sign-in can therefore produce `Authenticated` and `ResolutionRequired` together. New account creation
automatically preserves the anonymous list. See
the [account transition rules](LS-2682-online-offline.md#initialization-and-authentication).

## Swift interoperability

Keep SKIE in the iOS framework build and consume the shared BFF directly from Swift wherever practical. Preserve
idiomatic Kotlin declarations. If a generated API proves awkward, use a small adapter in `allshared` or a Swift
extension at the client boundary. Keep business decisions, access checks and synchronization in the shared BFF. Avoid
duplicating the entire SDK in Swift.

**Early proof of concept.** Follow the [iOS shopping list observation experiment](LS-2682-ios-observability-poc.md). Use
the existing initialization and list selection paths to test one nullable shopping list flow. Record the Swift
consumption and cancellation findings, then stop. Validate the remaining public types during their respective
implementation work.

## Breaking release and migration

Publish the new SDK contract as a breaking change. Migrate Android and iOS to it without compatibility wrappers,
deprecated overloads or dual initialization paths. Existing builds can remain on the previously published SDK until
migrated. Keep the V2 server merge contract unchanged.

| Previous client dependency                                            | Target                                                                                                                                   |
|-----------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------|
| Launch-screen use cases and initialization result                     | Report environment events, explicitly initialize and observe application state. Read the tree through `observables.tagTree` when needed. |
| Passing connectivity to each operation                                | Notify `environment` when the native network or lifecycle changes.                                                                       |
| Client-derived access rules                                           | Observe `capabilities.state` and use the shared access policy.                                                                           |
| Fetching a list to render or extracting it from a modification result | Subscribe to `observables.currentShoppingList` and use `BFFResult<Unit>` for the individual outcome.                                     |
| Error type, subtype and message                                       | Update both native resolvers to translate typed reasons, including multiple validation failures.                                         |

### Integration checkpoints

| Existing entry point                                                                                                                                                                    | Implementation work                                                                                                                                                                                                       |
|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [Shared service locator](../../listshop/src/commonMain/kotlin/com/listshop/bff/ServiceLocator.kt)                                                                                       | Provide the five public interfaces from a consistent internal state and policy. Preserve the domain UCPs.                                                                                                                 |
| [OnboardingUCP](../../listshop/src/commonMain/kotlin/com/listshop/bff/ucp/OnboardingUCP.kt)                                                                                             | Move initialization responsibility from `systemInitializeClient(connectionStatus)` and `SystemInitializeClient` to `application.initialize()`. Publish the tree through the handle’s TagTree store during initialization. |
| [ListUCP](../../listshop/src/commonMain/kotlin/com/listshop/bff/ucp/ListUCP.kt)                                                                                                         | Migrate list rendering away from `getCurrentList(connectionStatus)` and modification payloads. Register edits with the coordinator internally.                                                                            |
| [Android SDKHandle](../../listshop/src/androidMain/kotlin/com/listshop/bff/SDKHandle.kt)                                                                                                | Expose the agreed surface. Check parity for `systemUCP`, currently absent from this handle.                                                                                                                               |
| [iOS ProviderCollection](../../listshop/src/iosMain/kotlin/com/listshop/bff/ProviderCollection.kt) and [SDKHandle](../../allshared/src/iosMain/kotlin/com/listshop/bffpoc/SDKHandle.kt) | Verify the exported Swift surface across both layers. Inventory existing session and analytics consumers before changing their exposure.                                                                                  |

### Contract checks for implementation

- Initialize before and after the first environment reports. Duplicate initialization starts no extra work. A failed
  initialization can retry.
- Subscribe after a screen recreation. Current state, permissions and list are available. An unresolved decision
  reappears. A prior transient event does not.
- Change permissions between rendering and executing an action. Enforcement uses the current policy. An anonymous
  shopper sees the account invitation, and a hidden feature cannot execute.
- Overlap online edits and a retrieval. Return individual results without waiting for refresh. Verify invalid responses
  never replace newer changes, including when the newer write finishes first.
- Submit a decision twice, submit an unavailable action and answer an obsolete dialog after reconnect. Verify that only
  the valid submission can affect the list.
- Navigate away after submitting a modification. Verify it finishes, while the cancelled caller stops waiting. Confirm
  that a screen-owned search can be cancelled independently.
- Log out with a request in flight. Verify the SDK and application observers survive, and the previous session cannot
  update the new list.
- Close a handle twice and create a replacement. Verify persisted data survives and the old instance no longer schedules
  work.
- Exercise both native resolvers with multiple validation reasons, a changed permission and an unmapped failure. Check
  localized messages and the absence of duplicate notifications.

These checks supplement the approved scenarios. They have not been executed.

## Details to verify during implementation

Use the Swift proof of concept to evaluate the shopping list observable. Verify other exported signatures during
implementation. Confirm how the clients present initial account and capability values before session loading finishes.
Check the existing uses of session and analytics services before finalizing what each platform exports. These details do
not change the breaking-release decision.
