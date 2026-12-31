# LS-2682 — Online and offline operation

[YouTrack LS-2682](https://listshop.myjetbrains.com/youtrack/issue/LS-2682) · Full design review · 20 December 2026

The goal is to keep the current shopping list usable through network interruptions, avoid visible connectivity flapping
and automatically reconcile changes when ListShop becomes reachable. The MVP retains the existing V2 server merge rules.
Implementation is deferred.

## Review guide

See the [BFF public interface implementation guide](LS-2682-public-interfaces.md) for the proposed Kotlin surface,
client contracts and migration checkpoints.

Start with the [end-to-end flow](#end-to-end-flow-after-provisioning). The MVP pauses current-list edits during
reconciliation. Editing during a merge is a future enhancement.

| Status                  | Current position                                                                                                                                                       |
|-------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Agreed behavior         | Save edits locally before sending them. Protect newer edits from late responses. Keep the list usable during recovery.                                                 |
| Agreed responsibilities | The BFF controls retrieval, permissions, routing and synchronization. Clients observe the list and control presentation timing.                                        |
| MVP recovery            | Keep the list visible and read-only during a merge. On timeout resume local editing immediately. On merge HTTP 500 with pending changes, require saving as a new list. |
| Request timeouts        | Readiness probe 5 seconds, reconciliation 10 seconds, ordinary API requests 30 seconds.                                                                                |
| Review status           | Eight groups cover 65 criteria. Group 7 includes the agreed separation of modification results and refresh.                                                            |

- [Refresh coordination](#refresh-coordination) · [Late responses](#late-retrieval-after-local-editing) · [Online edit outcomes](#connectivity-loss-during-an-online-edit)
- [Recovery and timing](#connectivity-and-recovery) · [Startup sequence](#cold-startup-sequence-after-provisioning)
- [Observable state and access](#observable-state-and-access-enforcement) · [Rapid check-offs](#rapid-check-offs) · [Offline navigation](#offline-functionality-and-navigation)
- [Authentication and account transitions](#initialization-and-authentication) · [Older changes and missing lists](#older-changes-and-missing-lists)
- [Reconciliation outcomes](#reconciliation-outcomes) · [Existing server behavior](#server-merge-review)
- [Approved acceptance criteria](#approved-acceptance-criteria) · [Data integrity and accepted risks](#data-integrity-and-accepted-risks) · [Remaining design work](#remaining-design-work)

## System responsibilities and communication

| Component                          | Responsibilities                                                                                                                                                                                                   |
|------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Android and iOS                    | Observe native network and foreground/background changes. Report them to the shared BFF. Observe effective connectivity, access restrictions and list data. Render localized messages and refresh visible screens. |
| ListShopBFF (Kotlin Multiplatform) | Own effective connectivity, stability checks, probes, retry scheduling, API access, offline rules, local persistence and synchronization. Preserve edits during recovery.                                          |
| ListShop server                    | Expose readiness, reference data and authenticated list operations. Keep the existing V2 merge behavior and conflict rules for the MVP.                                                                            |

Remove `ConnectionStatus` from public business use case signatures. The clients report environmental events
independently of business calls. There is no manual offline override. A Wi-Fi to cellular change must reach the BFF even
when both networks report availability.

The native clients report changes through `bff.environment` and explicitly call `bff.application.initialize()`. Either
can arrive first. Initialization is idempotent and reports its outcome through application state. Clients observe
business data through `bff.observables` and invoke domain operations through the existing UCPs.

### SDK ownership and migration

Each native app owns one SDK instance across screens, foreground transitions and user sessions. The BFF owns application
work and a separate session scope. Accepted edits, refreshes and reconciliation continue when a screen stops waiting.
Callers own their observation tasks and presentation queries. Logout replaces the session scope and invalidates old
results while the SDK and its application observers remain active.

Use `close()` for terminal SDK disposal. It is idempotent and preserves persisted data. Neither backgrounding nor logout
closes the handle. See [SDK lifetime and ownership](LS-2682-public-interfaces.md#sdk-lifetime-and-ownership).

LS-2682 is a [breaking SDK release](LS-2682-public-interfaces.md#breaking-release-and-migration) for both native
clients. Replace superseded entry points directly. Keep SKIE, prefer direct Swift consumption and isolate necessary
adapters at the iOS boundary. Validate the public contracts in an
early [Swift proof of concept](LS-2682-public-interfaces.md#swift-interoperability). Keep the existing V2 merge rules
unchanged.

### Refresh coordination

| Responsibility                                                                   | Owner                             |
|----------------------------------------------------------------------------------|-----------------------------------|
| Immediate feedback and the roughly one-second delay before reordering check-offs | Android and iOS                   |
| Validate and execute each add, remove, check or uncheck                          | Modification use case and service |
| Persist each change locally before its server write and apply the routing policy | Service                           |
| Decide when to read, persist and publish the current server list                 | Shared BFF refresh coordinator    |
| Submit pending changes through V2 and handle mandatory decisions                 | Synchronization manager           |

Each current-list modification returns `BFFResult<Unit>` when its own outcome is known. A successful online write can
return before other writes finish. A local-only edit publishes after persistence. The observable list supplies the
contents to render. A later refresh cannot change a completed operation’s result.

**Ordinary online refresh.** The coordinator tracks outstanding edits, any active retrieval and whether a fresh read is
needed. This information stays internal to the BFF. Refresh does not put the application into `Synchronizing` or block
editing.

1. Register each accepted edit before it can race with application of a response. Invalidate an active read immediately.
   Once invalid, that response stays invalid even if the outstanding count returns to zero.
2. Finish tracking each operation on every exit path. Successful online writes request a refresh. Explicit rejections
   that require an authoritative read use the same coordinator. Combine outstanding requests for the same list into one
   refresh.
3. When a refresh is needed and the list is eligible for online reads, start immediately once all edits have finished
   and no retrieval is running. Consume the refresh request at launch. No BFF timer, batching window or serialization of
   individual writes is introduced.
4. Accept a response only for the current session, list and network while the read remains valid. Make validation and
   application atomic with respect to registering edits. A stale response cannot update storage, the observable list or
   sync metadata. Once the stale read finishes, check whether a replacement read is needed.
5. On network loss, invalidate ordinary reads and preserve local work. Leave recovery to the synchronization manager. On
   list or session change, drop requests belonging to the previous context. Do not retry a failed refresh in a loop.

A refresh reads the latest server contents. A merge submits local changes and obtains the server result. A stale read
alone never triggers a merge. Confirmed reconnects retain their separate reconciliation rule.

## End-to-end flow after provisioning

| Shopper situation                                              | What the shopper sees                                                                                      | What the BFF does                                                                                         |
|----------------------------------------------------------------|------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| Cold launch                                                    | Show the local list immediately offline. Online, keep the loading screen through any active startup merge. | Allow five seconds for readiness and ordinary retrieval. An active merge gets its own ten-second timeout. |
| Ordinary online edit                                           | Receive the operation outcome independently of the visible list.                                           | Persist locally, submit the write and request a coordinated server refresh on success.                    |
| Network loss or switch                                         | Editing continues. A brief switch can pass unnoticed.                                                      | Suspend ordinary calls, persist edits and verify recovery.                                                |
| Reachability restored                                          | View the list. Editing pauses only when a merge starts.                                                    | Check for required decisions first. Anonymous lists stay local.                                           |
| Old or undated pending changes, or missing original with edits | Mandatory choice while reachable                                                                           | Offer only applicable actions. Preserve unresolved edits on interruption.                                 |
| Merge succeeds                                                 | List refreshes silently and editing resumes.                                                               | Apply the result, advance the synchronization timestamp and restore eligible features.                    |
| Merge times out or network fails                               | Resume local editing immediately.                                                                          | Preserve local changes and restart connectivity recovery.                                                 |
| Merge returns HTTP 500                                         | With pending edits, save as a new list. Otherwise show a refresh error and resume online use.              | Preserve local contents and the previous synchronization timestamp.                                       |

## Connectivity and recovery

- On network loss, suspend ordinary API calls immediately. Continue saving edits locally. Show an offline indicator only
  if the interruption persists.
- On every network switch, even with uninterrupted reported availability, immediately suspend ordinary calls and keep
  local editing available. Keep the offline indicator hidden unless a failure is detected. After verification, follow
  the normal reconnect reconciliation rules.
- Network loss or a switch invalidates any in-flight reconciliation immediately. Ignore its result even on success.
  Preserve local edits, leave the synchronization timestamp unchanged and keep restrictions in place until fresh
  recovery succeeds. Do not cancel the old request. Start stability checks in parallel, then wait for both successful
  verification and termination of the old request (completion or timeout) before a fresh merge. The previous request may
  have committed on the server.
- On network restoration or a network switch, interrupt scheduled backoff. Require three uninterrupted seconds of
  network availability followed by a successful ListShop probe. A new loss invalidates the stability window.
- On a failed probe, keep ordinary calls suspended. While foregrounded with reported network access, retry automatically
  even if the shopper is idle. Aim to detect silent recovery within 30 seconds. A network event must trigger the faster
  verification path.
- Suspend recovery attempts in the background. On foreground entry, reassess connectivity and attempt recovery promptly,
  even without a new network event.
- Explain persistent restrictions to the shopper. Distinguish a reported network loss from inability to reach ListShop
  where possible.

### Recovery decisions

For authenticated shoppers with a server-backed current list, keep offline restrictions during verification. Local
editing remains available until the BFF starts reconciliation. Apply
the [reconciliation outcomes](#reconciliation-outcomes) below. Anonymous shoppers have no server merge prerequisite.

### Timing and failures

Allow 10 seconds per reconciliation request from submission. On timeout, immediately restore local editing and preserve
pending changes. Ordinary API requests retain their 30-second timeout. The five-second fallback for readiness and
ordinary retrieval runs from launch. If reconciliation starts during that window, keep the loading screen until that
attempt succeeds, fails or times out.

Show the offline indicator after three seconds of sustained interruption. Use an unauthenticated `GET /health/ready`
relative to the API base URL. The server checks essential dependencies and returns HTTP 200 when ready or HTTP 503
otherwise. Send `Cache-Control: no-store`. No response body is required. Omit sensitive details. The BFF
uses [READINESS_PATH](../../listshop/src/commonMain/kotlin/com/listshop/bff/remote/impl/ReadinessApi.kt) and treats only
HTTP 200 as ready. Allow five seconds per probe. After failed probes wait 3, 5, 10, 20 and then 25 seconds repeatedly.

Timeouts, DNS failures, refused connections and HTTP 502/503/504 suspend ordinary calls and trigger verification. A
timeout may follow a committed write. HTTP 401 triggers authentication recovery. Treat 400/403/404/409/422 and 500 as
operation failures. For HTTP 500 on an ordinary online edit, revert the failed change and report the operation failure.
For HTTP 500 during reconciliation with pending edits, follow AC-31.

### Lifecycle after provisioning

- Offline cold start opens the local list immediately. Online, probe immediately. At five seconds publish the editable
  local list if ordinary retrieval is still pending. If a merge is running, continue loading instead. Fall back sooner
  if unreachable.
- Background entry stops new probes, retries and synchronization. Allow in-flight work to finish if the OS permits.
  Recover persisted changes after termination.
- On foreground entry reassess connectivity and resume interrupted work. After at least one hour away, reconcile even
  without a network change. Shorter absences alone do not trigger reconciliation. Confirmed reconnects still qualify.
  Skip the stability delay for an already available network at startup or foreground entry.
- Outside startup keep the list visible. Show a subtle sync indicator after three seconds. Apply updates silently,
  preserving scroll position and active input where possible.

### Cold startup sequence after provisioning

The BFF controls first publication. It holds the local list internally during online startup. A merge starting four
seconds after launch can keep the loading screen visible until second 14. End loading on the first outcome. Subsequent
recovery runs with the list visible. The client observes application state from the start so it can present a mandatory
decision even before the first list arrives.

```mermaid
sequenceDiagram
    participant C as Android or iOS
    participant B as BFF
    participant S as ListShop
    C->>B: Subscribe to state and current list, start initialization
    B->>B: Load local list, session and pending changes
    alt Offline or local-only list
        B-->>C: Publish local list immediately
    else Online startup with a server-backed list
        B->>S: Probe readiness immediately
        alt Unreachable or readiness deadline reached
            B-->>C: Publish editable local list
        else Shopper decision required
            B-->>C: Replace loading screen with decision
        else Ready and reconciliation starts during startup
            B->>S: Submit merge with ten-second timeout
            Note over C,B: Keep loading past five seconds if needed
            alt Merge succeeds
                B-->>C: Publish merged list and finish loading
            else Timeout or network loss
                B-->>C: Publish editable local list and finish loading
            else Merge error
                B-->>C: End loading and present applicable recovery options
            end
        else Ready and ordinary retrieval needed
            B->>S: Retrieve current list
            B-->>C: Publish retrieved list or local fallback by five seconds
        end
    end
```

### Late retrieval after local editing

The coordinator protects both startup reads and ordinary refreshes. An edit that starts during a read invalidates it.
This design requires no list revision counter. A read may be replaced even when every write has already succeeded.

```mermaid
sequenceDiagram
    participant C as Client
    participant B as BFF
    participant S as ListShop
    B->>S: Read A after bread was confirmed
    C->>B: Check milk
    B->>B: Invalidate A and persist the edit
    B->>S: Submit milk check-off
    S-->>B: Milk confirmed
    B-->>C: Return success for milk
    S-->>B: Read A returns without the milk change
    B->>B: Discard A without saving or publishing
    B->>S: Read B immediately now that writes and A have finished
    S-->>B: Bread and milk checked
    B-->>C: Persist and publish the current server list
```

If A finishes first, discard it and wait for the milk write to settle. If the startup fallback has already exposed the
local list, protect edits made after the five-second deadline in the same way. An edit that remains local and
unsynchronized follows normal recovery rules.

### Observable state and access enforcement

Publish initialization, connectivity, authentication and synchronization through one read-only application snapshot.
Publish an independent capability snapshot through `bff.capabilities.state`. Both derive from the same internal facts.
The BFF publishes the current shopping list as a separate observable value. Android and iOS use this value as the
authoritative source for list contents. Publish local-only edits after persistence. For ordinary online edits publish
the refreshed server list on success. Publish accepted reconciliation results when applied. Events and modification
results never supply rows to render.

The BFF owns current-list retrieval. It populates the observable list during initialization and manages subsequent
refreshes and reconciliation. New subscribers receive the latest available list. Entering or returning to the list
screen does not trigger a client call to `GetCurrentList` or a refresh by itself. Manual pull-to-refresh is a future
enhancement outside LS-2682.

Retain `LegacyBFFResult` for direct success or failure responses to explicit operations. Reserve the event stream for
transient notifications from background activity. Do not repeat an operation error returned through `LegacyBFFResult` as
an event. Mandatory decisions, restrictions and persistent errors must remain observable until resolved, even if an
event is missed.

Direct operation failures use [typed errors](LS-2682-public-interfaces.md#typed-errors). Each native error resolver
translates structured reasons into localized messages. Validation returns all applicable reasons together. The client
infers the relevant field from each reason. Access failures reuse the restriction reason from the access policy.
Technical details remain internal. A timeout after a successful local edit can still yield a successful shopper
operation.

Keep the consolidated snapshot at the client boundary. Enforce access centrally before executing a business use case,
using the same policy that supplies the published permissions. Evaluate current permissions at execution time.
Individual use cases neither receive the snapshot nor enforce access independently.

For permitted operations, the use case calls one service method. The service consults a dedicated routing policy to
choose local or server-backed execution. The policy accounts for connectivity, authentication and synchronization. The
central access policy blocks current-list changes during reconciliation before routing. Keep routing decisions and the
consolidated snapshot out of business use cases.

Expose connectivity (Unknown, Offline, Verifying, Online), synchronization (`Idle`, `Pending`, `Synchronizing`,
`ResolutionRequired`), authentication (Anonymous, Authenticated, Logged out, Session invalidated) and operation
availability. Use `Unavailable` for hidden capabilities. For each visible but restricted operation return one reason,
prioritizing account restrictions (LOGIN_REQUIRED, ACCOUNT_REQUIRED, SESSION_INVALIDATED), then connectivity
(NO_NETWORK, SERVER_UNREACHABLE), then synchronization (SYNC_PENDING, including active reconciliation and unresolved
decisions). Clients localize messages. Block replacing the current list while pending, but allow otherwise eligible
navigation and list browsing.

**Approved synchronization states**

```mermaid
stateDiagram-v2
    Idle --> Pending: Local changes await synchronization
    Idle --> Synchronizing: Reconcile without pending edits
    Pending --> Synchronizing: Ready to reconcile
    Pending --> ResolutionRequired: Shopper decision needed
    Synchronizing --> Idle: Success or HTTP 500 without pending edits
    Synchronizing --> Pending: Connectivity failure with pending edits
    Synchronizing --> Idle: Connectivity failure without pending edits
    Synchronizing --> ResolutionRequired: Shopper intervention required
    ResolutionRequired --> Synchronizing: Shopper submits a choice
    ResolutionRequired --> Pending: Connectivity lost
```

Connectivity and synchronization are independent. An active merge may have started with or without local edits. Preserve
that distinction when choosing the recovery path.

**Synchronization decisions.** Use `ResolutionRequired` when reconciliation needs a shopper decision. The state carries
a `ResolutionRequest` with the reason, list name, last successful synchronization date if known and permitted choices.
Clients pass the original request and typed choice to `bff.synchronization.resolve()`. The BFF rejects obsolete
requests, duplicate submissions and disallowed choices. Clients render the choices without recalculating them. A
one-time event cannot replace this state.

| Reason                                                                                                                           | Permitted choices                                      |
|----------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------|
| Pending edits with more than 15 days since last successful synchronization or an unknown date outside the first-upload exception | Synchronize, discard local changes, save as a new list |
| Original list missing with pending edits, regardless of age                                                                      | Discard local changes, save as a new list              |
| Merge returned HTTP 500 with pending edits                                                                                       | Save as a new list                                     |
| Populated anonymous list at sign-in to an existing account                                                                       | Discard local list, save as a new list                 |

**Executing a decision.** When the shopper submits Synchronize, Save as a new list or Discard local changes, publish
`Synchronizing` for the duration of the selected operation. Disable editing and repeated submission. Replace the prompt
with a progress indicator. On success publish the resulting list, clear the decision and return to `Idle`. On
connectivity failure preserve local contents, enter `Pending` and resume offline editing. If further shopper action is
required while online, return to `ResolutionRequired` with the applicable choices.

HTTP 500 without pending edits returns to `Idle` and produces a transient refresh warning. If connectivity is lost while
awaiting a decision, transition from `ResolutionRequired` to `Pending`. Preserve the unresolved decision internally
across restarts, except for the [anonymous sign-in decision](#signing-in-with-an-anonymous-list).
Clear the active prompt and restore local editing through the corresponding capability update. The
client dismisses the dialog. After confirmed recovery, reassess the applicable choices before any automatic merge.
Return to `ResolutionRequired` with the updated prompt while a decision is still required.

For local-only edits, successful persistence establishes success. If an online write times out after the local save,
publish the locally modified list, return success without a list payload, retain the pending change, expose
synchronization status and start connectivity recovery. Persist each offline-capable edit locally before sending it to
the server, even when online. If persistence fails, return `BFFResult.Failure` and explain the storage error to the
shopper. Do not send the edit or change the published list, connectivity or synchronization state. Clear the failed
edit’s temporary visual feedback. Server-only operations still require server success.

If the write itself returns HTTP 500 during an ordinary online edit, undo only that edit locally, clear its pending
status and publish the corrected list. Preserve unrelated and newer changes. Return `BFFResult.Failure` so the client
explains which action failed. For example, “Couldn’t check off bread. Please try again.” Stay online. Do not retry
automatically, initiate a merge or prompt to save a copy. A local rollback cannot undo a write already committed by the
server.

For an explicit rejection such as HTTP 400 or 403 during an ordinary online edit, return `BFFResult.Failure` for the
rejected operation and request a coordinated authoritative refresh. Apply the refresh only if it cannot overwrite other
pending edits, including edits made during the refresh.

### Rapid check-offs

Apply the behavior below only when editing is permitted. Disable optimistic feedback while reconciling. If a tap races
with the start of a merge and the BFF declines it, clear its temporary checkmark.

Android and iOS retain control of presentation timing. Preserve optimistic feedback only where it already exists, such
as quick check-offs. Do not extend it to other operations in LS-2682. When adding an item, the client may show a spinner
or brief toast while the request is in progress. Display the new row only after the BFF publishes it. The check-off
timing below is specific to rapid interactions.

Preserve the existing client experience. Show the checkmark immediately before invoking the use case. Dispatch
successive edits without waiting for earlier calls. The BFF persists each edit immediately. Online, the temporary
checkmark remains client feedback while the server write and refresh run. The client defers reordering until roughly one
second has elapsed and all outstanding edit calls have returned. If the fresh list arrives later, keep successful
checkmarks visible until that publication. If it arrives sooner, retain the latest value for rendering when the
presentation delay ends. Clear failed feedback promptly. This presentation delay does not batch or serialize server
requests.

### Connectivity loss during an online edit

For online edits, save locally without publishing the intermediate list. Return the modification outcome independently
of the refresh. Apply this to additions, removals, checks and unchecks.

```mermaid
sequenceDiagram
    participant C as Client
    participant B as BFF
    participant S as ListShop
    C->>C: Show temporary checkmark
    C->>B: Check off bread
    B->>B: Register edit and persist locally
    B->>S: Submit check-off
    alt Write acknowledged
        S-->>B: Accepted
        B->>B: Finish write and request refresh
        B-->>C: Return success without waiting for retrieval
    else Network failure before acknowledgement
        B-->>C: Publish local list and return success
        B->>B: Preserve pending edit and start recovery
    else Write returns HTTP 500
        B->>B: Revert only the failed check-off
        B-->>C: Publish correction and return failure
    else Explicit rejection such as HTTP 403
        B-->>C: Return failure
        B->>B: Request authoritative refresh
    end
```

### Independent server refresh

The example shows two overlapping successful writes. Separately completed writes can each trigger a retrieval when no
other operation is outstanding.

```mermaid
sequenceDiagram
    participant C as Client
    participant B as BFF
    participant S as ListShop
    C->>B: Check bread
    B->>S: Write bread
    C->>B: Check milk
    B->>S: Write milk
    S-->>B: Bread confirmed
    B-->>C: Bread succeeds while milk remains outstanding
    S-->>B: Milk confirmed
    B-->>C: Milk succeeds
    B->>S: One immediate list retrieval
    alt Current response
        S-->>B: Updated server list including other shoppers’ changes
        B->>B: Validate and persist
        B-->>C: Publish list independently of operation results
    else Refresh returns HTTP 500
        B-->>C: Publish saved local list and notify once
    else Connectivity lost during retrieval
        B-->>C: Publish saved local list
        B->>B: Start connectivity recovery
    end
```

If an eligible refresh after confirmed writes returns HTTP 500, stay online. Notify the shopper once through the event
stream that the changes were saved but the list could not be refreshed. Remain `Idle` unless other edits are pending.
The next successful edit requests another refresh. Neither a refresh failure nor connectivity loss after acknowledgement
rolls back or replays a confirmed write.

## Offline functionality and navigation

The device stores the current list, tags and categories. It does not store the list of lists or dishes. Expanding that
boundary is future work.

| Available offline                                                                                                                          | Requires connectivity                                                                                                             |
|--------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| View the current list, search cached tags, add items using existing local tags, remove items, check or uncheck items, use local categories | Create new tags, retrieve or switch lists, create/edit/delete lists, use dish functionality and other server-dependent operations |

The BFF enforces access rules. The clients keep menu icons available so shoppers can discover why a destination is
restricted. Account restrictions take precedence over offline messages. Explain login requirements to logged-out users
and account requirements to anonymous users.

| Situation                                               | Client behavior                                                                                         |
|---------------------------------------------------------|---------------------------------------------------------------------------------------------------------|
| Enter List Management offline with an eligible account  | Show an empty screen with an explanation.                                                               |
| Lose connectivity while already viewing List Management | Retain loaded information in memory and disable unavailable actions.                                    |
| Recover while viewing either screen                     | Automatically populate or refresh the screen and restore eligible actions without requiring navigation. |

## Initialization and authentication

Determine initialization, account access and connectivity independently. First launch requires a connection to obtain
tags and other required reference data. No account is needed to start using the app. If provisioning cannot complete,
explain the need for connectivity.

Once provisioned, open the current local list even when the shopper is anonymous, logged out or has an invalidated
session. Create a local list if none exists. Authentication gates protected server operations only. Logout clears the
list and user-specific data. Keep the next local list independent of the previous account.

First-time setup is complete only when all required reference data, including tags and categories, is persisted and
usable. Check this on restart. If setup was interrupted, explain that connectivity is needed to finish before offline
use.

### Signing in with an anonymous list

If the anonymous list is empty, skip the dialog and load the existing account’s current list directly.

When an anonymous shopper with a populated local list signs in to an existing account, ask “Save your shopping list?”
before replacing any local data. Preserve the contents while the decision is pending. Never merge the anonymous list
into the account’s current list. Offer exactly two choices.

- **Save as a new list** creates a separate server-backed list using the existing save-as-new flow. Preserve local
  contents until creation succeeds and make the new list current.
- **Discard local list** discards the anonymous contents and loads the account’s current list.

**Accepted MVP limitation.** If the shopper closes the app or the OS terminates it before the shopper chooses
either option, the app does not restore the prompt on restart. Normal signed-in startup may replace the anonymous
contents with the account’s current list, losing the local changes. Never merge those contents into the account’s
current list, even after restart. Losing connectivity alone does not end the decision.

### Creating an account with an anonymous list

Automatically preserve the anonymous list as the new account’s first server-backed current list, including checked
states. Skip the save/discard dialog. Keep the local contents until server persistence is confirmed.

If connectivity fails after account creation but before the initial upload is confirmed, keep the shopper signed in and
the local list editable. Preserve the pending initial upload across restarts and retry automatically on confirmed
recovery. A known pending first upload for this newly created account bypasses the missing-date prompt. A missing
timestamp alone still requires a decision for other server-backed lists with pending changes.

### Explicit logout with pending changes

Whenever pending changes exist, including offline, during reconciliation or after a synchronization failure, require
confirmation before clearing local data. Warn that logging out permanently discards changes that have not synchronized.

- **Cancel** keeps the session and local changes intact.
- **Log out anyway** completes logout and clears user-specific local data. Late responses from the previous session must
  never repopulate the list or affect the next session. Logout cannot undo a write already committed on the server.

### Invalidated sessions

Preserve the current list and pending edits indefinitely. Allow continued local editing, explain that sign-in is needed
to synchronize and suspend automatic authenticated sync retries until authentication is restored. Reconcile
automatically after successful reauthentication with the same account. Explicit logout still clears user-specific data.
Tokens have no scheduled expiry. Defer special handling of different-account sign-in after session invalidation. The V2
ownership check returns 404 for another owner. Local changes could still be lost in this case.

## Synchronization

On every confirmed reconnect, check for unresolved decisions before starting automatic reconciliation. Reconcile
eligible authenticated lists even if no local edits are pending. A shopper who made no changes must see milk added by
another shopper. Anonymous lists remain local.

### Reconciliation outcomes

1. Allow local edits during network verification. Check whether a shopper decision is required before merging.
2. When starting a merge, the BFF blocks new current-list mutations and list switching before taking the snapshot.
   Include all previously accepted edits. Keep the list visible and allow scrolling. Disable adding, removing, checking
   and unchecking immediately, including optimistic checkmarks. Explain the temporary restriction if the shopper tries
   to edit. Do not queue taps for replay.
3. Submit one merge using existing V2 semantics. On completion, update permissions according to the outcome below. Allow
   one merge request at a time.

| Outcome                          | Shopper experience and BFF behavior                                                                                                                                                                                                                                                                           |
|----------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Success on the current network   | Apply and publish the result, advance the synchronization timestamp and restore editing and eligible online operations.                                                                                                                                                                                       |
| Timeout or connectivity failure  | Immediately return to editable local mode. Set connectivity to Offline. Use `Pending` only with unsynchronized edits and `Idle` otherwise. Preserve the list and last successful timestamp. Follow normal verification and retry rules. Ignore late responses. A timed-out write may have reached the server. |
| Network switch                   | Invalidate the old merge and resume local editing immediately. Verify the new network and wait for the old request to finish or time out before starting a fresh merge.                                                                                                                                       |
| HTTP 500 without pending changes | Keep the local list and previous synchronization timestamp. Restore normal online access, including editing and list switching. Send a one-time refresh error through the event stream. No mandatory dialog, pending sync or special retry.                                                                   |
| HTTP 500 with pending changes    | Preserve the local contents. While online, keep editing and list switching blocked and prompt the shopper to save as a new list.                                                                                                                                                                              |
| Invalid session or missing list  | End the merge and follow the existing authentication or missing-list rules.                                                                                                                                                                                                                                   |

**HTTP 500 during reconciliation with pending changes**

> Synchronization failed. Save your changes as a new list to continue.

With pending changes, show **Save as a new list** as the sole recovery action. Require explicit confirmation before
creating the copy. If creation fails while online, preserve the original contents and allow another save attempt. Keep
the decision visible until resolved. If connectivity is lost, restore offline editing and present the unresolved
decision on reconnect. Never repeat an uncertain creation automatically.

### Recovery sequence

```mermaid
sequenceDiagram
    participant C as Client
    participant B as BFF
    participant S as ListShop
    C->>B: Network restored
    B->>B: Verify stability while edits remain available
    B->>S: Probe readiness
    S-->>B: Ready
    B->>B: Check eligibility, pause edits and capture list
    B-->>C: Disable current-list edits
    B->>S: Submit V2 merge
    alt Current response succeeds
        S-->>B: Merged list
        B-->>C: Publish result and restore editing
    else Merge times out after 10 seconds or network is lost
        B-->>C: Resume local editing with Pending if edits remain, otherwise Idle
        B->>B: Restart connectivity recovery
    else HTTP 500 without pending edits
        S-->>B: Refresh failed
        B-->>C: Keep list, restore online access and notify once
    else HTTP 500 with pending edits
        S-->>B: Synchronization failed
        B-->>C: Keep pending edits read-only and prompt to save a new list
    end
```

### Scope and response handling

- Keep ordinary online operations server-authoritative. The coordinator orders reads relative to writes. Serializing
  individual online writes remains outside the MVP.
- Requests issued before offline operation must never overwrite the recovering list. Invalidate responses from a
  previous network or account. Recover persisted changes on restart.
- The refresh coordinator handles late ordinary reads. Active merges pause edits. Revisit uninterrupted editing during
  reconciliation in a later release.

### Older changes and missing lists

On online startup without pending edits, load the current server list, falling back to the most recently updated list if
unavailable. With pending edits, reconcile the original list automatically through 15 days since last successful
synchronization. Beyond 15 days or when the timestamp is missing, require a choice before continuing, even if the edits
are recent. The [pending first upload after account creation](#creating-an-account-with-an-anonymous-list) is exempt
from the missing-date rule.

- Synchronize using existing V2 rules if the original list exists.
- Discard local changes starts retrieval without a second confirmation. Keep the local list and pending edits until the
  server version or applicable fallback is ready to replace them. If connectivity fails, resume local editing and ask
  again on recovery. Never replay the earlier discard choice against subsequent edits.
- Save as a new list. The client uses the original name from the request and a localized “ (Offline copy)” suffix to
  suggest an editable name. Preserve items and checked states, leave the original untouched and make the copy current on
  success. Retain edits until successful and allow retry on failure.

If the original is gone, offer only discard and save as new at any age when edits are pending. Apply the same rules on
recovery and foreground reconciliation. No postponement in the MVP. Preserve unresolved edits on exit except for the
[anonymous sign-in decision](#signing-in-with-an-anonymous-list). On connectivity
loss resume offline editing and ask again upon recovery. If the server may have created a new list before the response
was lost, preserve local contents and present the decision again on reconnect. Never retry creation automatically. A
shopper who chooses Save as a new list again may create a duplicate. This is an accepted MVP limitation. Defer
server-side idempotency for list creation to future work.

The server normally prevents deletion of the last list. If the fallback lookup confirms the authenticated shopper has no
remaining server lists, create and publish an empty local list without automatically creating a server list or signing
the shopper out. Apply this fallback only when there are no pending edits or the shopper has explicitly selected
Discard. A failed lookup does not establish that no lists remain.

Keep existing reference data refresh behavior and usable cached data. Defer the 24-hour freshness policy, optional
postponement and update notifications.

### Mandatory decision sequence

Show a brief explanation, the local list name and the date of the last successful synchronization. If the date is
missing, show “Last synchronization date unknown.” Explain when the original list is gone. Omit change counts and list
comparisons.

**Future improvement outside LS-2682.** Help shoppers decide by summarizing pending additions, removals and check-offs.
When the original server list still exists, offer a side-by-side comparison of the local and server lists before the
shopper chooses how to proceed.

```mermaid
sequenceDiagram
    participant C as Client
    participant B as BFF
    participant S as ListShop
    B ->> S: Check original list after readiness succeeds
    S -->> B: List available or missing
    B -->> C: Publish mandatory decision with applicable choices
    C ->> B: Submit shopper choice
    B -->> C: Synchronizing — disable edits and show progress
    alt Synchronize existing list
        B ->> S: Submit V2 merge
    else Discard local changes
        B ->> S: Retrieve replacement while retaining local edits
    else Save as new
        B ->> S: Create named copy with local contents
    end
    alt Successful resolution
        B -->> C: Idle — publish resulting list and clear decision
    else Merge returns HTTP 500
        B -->> C: Keep pending edits read-only and prompt to save a new list
    else Other failure requiring shopper action
        B -->> C: ResolutionRequired — show applicable choices
    else Connectivity lost or operation times out
        B -->> C: Pending — preserve edits and resume offline operation
        B -->> C: Restore ResolutionRequired with reassessed choices after recovery
    end
```

## Implementation observations

At initial inspection Android's connectivity observer always emitted online and iOS passed online directly. The BFF
already defines `Unknown`, `Offline` and `Online`. Legacy connectivity parameters do not reliably indicate whether a use
case needs network access.

### BFF paths inspected

- `ListServiceImpl.mergeLocalWithServerList` reads a snapshot, sends the merge, updates sync metadata and saves the
  returned list. The save can overwrite newer local edits. Check-off already saves locally before calling the API.
  Verify add and remove persistence, especially how a removal survives restart.
- For an online authenticated user, `SystemInitializeClient` calls `SyncServiceImpl.loadMergedShoppingList` without
  checking for local edits. The merge requires a local list with a server ID.
- `SignIn` refreshes reference data, calls `SyncServiceImpl.mergeLocalListWithServer`, then fetches and saves the most
  recent list and retrieves the list of lists. The sign-in merge is gated by `localListUpdated`. Check that the second
  fetch cannot replace newer edits or switch away from the recovering list unexpectedly.
- `SignInTest` covers local list merging and a failure path where sign-in succeeds but the returned list and reference
  data are empty. Recovery should keep usable local data visible if post-login synchronization fails. No account
  ownership check was apparent before the merge.

### Server merge review

The BFF calls `PUT /v2/shoppinglist/shared`. In the sibling `listshop-api` repository, the active
`ShoppingListServiceImpl.mergeFromClient` path bypasses the legacy `MergeItemCollector`. The V2 controller returns the
current server list even when the merge is skipped. Explicit conflict reporting is unimplemented.

| Case                                       | Observed V2 behavior                                                                                                                                                                                                                                   |
|--------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Check, uncheck or remove an existing item  | V2 `clientItemMoreFresh` compares the client and server timestamps for that same item using `Date.after`. Both `last_changed` values must exist and the client value must be strictly later. Same-day changes qualify.                                 |
| Server no longer has the submitted item ID | A separate filter compares client `added` and server list `lastUpdate` as calendar dates in the server’s default time zone when selecting tags for removal. Review and changes to this server branch are tracked separately and excluded from LS-2682. |
| Independent additions of the same tag      | Items without server IDs enter the addition path. Duplicate handling was not established by the merge review.                                                                                                                                          |

The date-only checks for existing items are in `legacyMergeFromClient`. The current BFF check-off queries update
`crossedOff` but leave the item’s `lastChanged` unchanged. The merge request copies that item timestamp. For LS-2682,
the BFF must persist a fresh item-level `lastChanged` timestamp with every local item modification, including unchecks
and removals. A list-level update alone cannot satisfy the item comparison.

V2 `ShoppingListRestControllerTest` covers single and combined operations, stale, skipped and empty merges. The
inspected tests did not establish competing-shopper semantics. Tests were read, not run. Keep existing server behavior
for LS-2682. Defer changes to server conflict policy, server timestamp handling and the merge contract.

## Approved acceptance criteria

All eight groups are approved for Android and iOS. There are 65 criteria. AC-32 was removed and the remaining IDs were
retained. Approval records design decisions. These scenarios have not been executed.

1. Provisioning and startup
2. Connectivity and recovery
3. Offline editing and navigation
4. Reconciliation and recovery from failure
5. Older changes and missing lists
6. Authentication and account transitions
7. Ordinary online edits
8. Application lifecycle

### Group 1 — Provisioning and startup

Apply these criteria to both Android and iOS. Measure the five-second fallback from launch and the ten-second merge
timeout from request submission.

| ID    | Given and when                                                                           | Expected outcome                                                                                                                                                                |
|-------|------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| AC-01 | First launch cannot obtain required reference data                                       | Explain that setup requires connectivity. Keep setup incomplete. Once data is available, allow local use without requiring an account.                                          |
| AC-02 | A provisioned device launches offline                                                    | Immediately show the editable local list, creating an empty one if necessary. Preserve saved changes across restart, including for anonymous shoppers and invalidated sessions. |
| AC-03 | Authenticated online launch with no pending edits                                        | Probe immediately. If retrieval succeeds within five seconds, publish the current server list. If it is missing, use the most recently updated available list.                  |
| AC-04 | Ordinary startup retrieval is still pending at five seconds                              | Publish the editable local list. An edit invalidates the late read. Never save or publish its stale response.                                                                   |
| AC-05 | Eligible pending edits, merge starts at second 4 and succeeds at second 8                | Keep loading past second 5. At second 8 publish the applied result, restore editing and advance the synchronization timestamp.                                                  |
| AC-06 | The same merge receives no response and the network reports no change                    | At second 14 end loading, restore local editing, retain pending changes and leave the timestamp unchanged. Ignore late results.                                                 |
| AC-07 | Startup merge with pending edits returns HTTP 500                                        | End loading immediately and present the same required save prompt as AC-31.                                                                                                     |
| AC-08 | Pending edits require a mandatory decision at startup                                    | Replace loading with the applicable choices. Do not submit a merge before the shopper decides.                                                                                  |
| AC-09 | First setup saves tags but loses connectivity before saving categories. Restart offline. | Explain that setup is incomplete. Require connectivity to finish. Once all required data is saved, the next offline launch opens the editable list.                             |

### Group 2 — Connectivity and recovery

| ID    | Given and when                                                                                           | Expected outcome                                                                                                                                                                              |
|-------|----------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| AC-10 | Network loss                                                                                             | Immediately suspend ordinary calls. Allow local edits. Show the offline indicator only after three seconds of sustained loss.                                                                 |
| AC-11 | Network returns, drops after two seconds, then returns                                                   | Restart the stability window. Probe only after three continuous seconds.                                                                                                                      |
| AC-12 | Wi-Fi switches to cellular without reported loss                                                         | Suspend ordinary calls, verify stability and readiness, then reconcile eligible lists. The switch alone does not display an offline warning.                                                  |
| AC-13 | Network available but readiness fails                                                                    | Keep local editing available. Distinguish server unreachability from network loss. Allow five seconds per probe. While foregrounded, retry after 3, 5, 10, 20 and then 25 seconds repeatedly. |
| AC-14 | Network changes during retry backoff                                                                     | Interrupt the wait and start a fresh stability check. Do not probe without network access.                                                                                                    |
| AC-15 | Readiness succeeds on reconnect without pending edits                                                    | Reconcile an authenticated server-backed list and show another shopper’s addition automatically. Anonymous lists remain local.                                                                |
| AC-16 | Network changes during a merge                                                                           | Resume local editing immediately. Verify the new network while waiting for the old request to finish or time out. Ignore its result. Start a fresh merge only when both conditions are met.   |
| AC-17 | During a two-second outage the shopper checks off bread. Connectivity returns and verification succeeds. | Show no offline indicator. Persist the check-off and include it in the merge. Pause editing only during reconciliation and restore it automatically on success.                               |

### Group 3 — Offline editing and navigation

| ID    | Given and when                                                      | Expected outcome                                                                                                                  |
|-------|---------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| AC-18 | Offline shopper adds, removes, checks and unchecks items            | Use cached tags and categories. Persist each change and publish the updated list without server calls.                            |
| AC-19 | Restart offline after successful edits                              | Restore the edited list, including checked states. Removed items stay absent and pending changes survive.                         |
| AC-20 | Local persistence fails, even with network access                   | Return failure, explain the storage error and clear any temporary checkmark. Preserve the previous list and send no server write. |
| AC-21 | Shopper attempts a server-only operation offline                    | Keep menu icons visible. The BFF blocks list management actions and dish operations and supplies a single explanation.            |
| AC-22 | Offline shopper also lacks account access                           | Show the sign-in or account requirement before any connectivity explanation.                                                      |
| AC-23 | Eligible shopper opens List Management offline                      | Show an empty screen explaining why lists are unavailable.                                                                        |
| AC-24 | Network drops while List Management is open                         | Retain loaded lists in memory and disable unavailable actions.                                                                    |
| AC-25 | Connectivity recovers while List Management is open                 | Populate or refresh automatically. Restore eligible actions without navigation. Keep switching blocked while edits are pending.   |
| AC-26 | Shopper searches offline for a tag absent from the local collection | Allow searches and additions using existing local tags. Block new tag creation and explain that it requires connectivity.         |

### Group 4 — Reconciliation and recovery from failure

| ID    | Given and when                                                    | Expected outcome                                                                                                                                                                                                                                                                                         |
|-------|-------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| AC-27 | Verification succeeds and reconciliation starts                   | Include all accepted edits. Block new edits and list switching before capturing the list. Allow only one merge at a time.                                                                                                                                                                                |
| AC-28 | Shopper attempts to edit during a non-startup merge               | Keep the list visible and scrollable. Explain the restriction. Do not apply temporary checkmarks or queue edits. Show the sync indicator after three seconds.                                                                                                                                            |
| AC-29 | V2 merge succeeds on the current network                          | Apply and publish the returned list silently, advance the synchronization timestamp and restore eligible actions.                                                                                                                                                                                        |
| AC-30 | Merge times out after ten seconds or connectivity fails sooner    | Immediately resume editing offline. With unsynchronized edits, preserve them and publish Pending. Otherwise publish Idle without a pending-edit warning. In both cases retain the previous synchronization timestamp, ignore late results and reconcile on confirmed recovery.                           |
| AC-31 | Merge returns HTTP 500                                            | With pending edits, preserve the list and require Save as a new list before resuming online editing or switching. Never create a copy automatically. Without pending edits, keep the list, report the refresh failure once and restore normal online access without a dialog or pending synchronization. |
| AC-33 | Shopper chooses Save as a new list                                | Offer an editable name. Preserve items and checked states. Switch to the copy only after successful creation. Retain local changes if creation fails.                                                                                                                                                    |
| AC-34 | App terminates during reconciliation before applying the response | Preserve local changes and the previous synchronization timestamp. On restart use normal startup recovery, including the 15-day rule. The server may already have processed the request.                                                                                                                 |

### Group 5 — Older changes and missing lists

| ID    | Given and when                                                         | Expected outcome                                                                                                                                                                                                               |
|-------|------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| AC-35 | Pending changes and original list available                            | At exactly 15 days since the last successful synchronization, merge automatically. Beyond 15 days, require a decision even for recent edits.                                                                                   |
| AC-36 | Pending changes and missing synchronization timestamp                  | Require a decision unless this is a known pending first upload after account creation.                                                                                                                                         |
| AC-37 | A decision is required and the original exists                         | Explain why, show the list name and last synchronization date or unknown status. Offer Synchronize, Discard local changes or Save as a new list. No postponement.                                                              |
| AC-38 | Original list confirmed missing with pending changes                   | At any age offer only Discard local changes and Save as a new list.                                                                                                                                                            |
| AC-39 | Original missing and no pending changes remain                         | Load the most recently updated available list. If the server confirms none remain, create an empty local list and stay signed in.                                                                                              |
| AC-40 | App closes or connectivity drops during a decision                     | Preserve the decision and edits across restart except as described in AC-43. On connectivity loss, publish Pending, dismiss the dialog and allow local edits. On recovery, reassess and restore ResolutionRequired before any automatic merge.                           |
| AC-41 | Connection drops before creation of a copy is confirmed                | Retain local contents and ask again on recovery. Never retry creation automatically. Manual resubmission could create a duplicate.                                                                                             |
| AC-42 | Shopper selects Discard local changes in the mandatory decision dialog | Retrieve the replacement without a second confirmation. Discard edits only when the replacement or confirmed AC-39 fallback is ready. On connectivity failure, retain edits, resume offline editing and ask again on recovery. |

### Group 6 — Authentication and account transitions

| ID    | Given and when                                                               | Expected outcome                                                                                                                        |
|-------|------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------|
| AC-43 | A shopper with a populated anonymous list signs in to an existing account    | Preserve local contents while awaiting a choice. If the app terminates before a choice, restart without the prompt. Local changes may be lost. Never merge the anonymous list into the account’s current list.                  |
| AC-44 | Shopper saves the anonymous list                                             | Create a separate list and make it current on success. Preserve local contents until creation succeeds.                                 |
| AC-45 | Shopper discards the anonymous list                                          | Load the account’s current list.                                                                                                        |
| AC-46 | Anonymous shopper registers a new account                                    | Automatically preserve the local list and checked states as the first server-backed list without a dialog.                              |
| AC-47 | Connectivity fails after registration before the initial upload is confirmed | Stay signed in. Allow offline editing. Retain the pending upload across restarts and retry on recovery without the missing-date prompt. |
| AC-48 | An authenticated session is invalidated                                      | Preserve the list and edits indefinitely. Allow local editing, explain the sign-in requirement and suspend authenticated retries.       |
| AC-49 | Shopper signs back in to the same account                                    | Resume reconciliation automatically, subject to the existing age and missing-list rules.                                                |
| AC-50 | Shopper requests logout with pending edits                                   | Warn about losing unsynchronized changes. Cancel preserves the session and edits. Log out anyway clears user-specific data.             |
| AC-51 | A response arrives after logout                                              | Ignore it. The next session and local list stay independent of the previous account.                                                    |
| AC-52 | Shopper signs in to an existing account with an empty anonymous list         | Skip the save/discard dialog and load the account’s current list directly.                                                              |

### Group 7 — Ordinary online edits

| ID    | Given and when                                                                    | Expected outcome                                                                                                                                                                                                                 |
|-------|-----------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| AC-53 | Shopper checks off several items quickly                                          | Show each checkmark immediately. Dispatch each edit without waiting. Keep the roughly one-second delay on the client. Reorder when the delay has elapsed, edit calls have returned and fresh data is available.                  |
| AC-54 | Shopper adds an item                                                              | The client may show a spinner or toast while processing. Show the new row from the published server refresh on online success or from the saved local list during offline operation or a failed refresh after a confirmed write. |
| AC-55 | Online edits and server refresh                                                   | Return each `BFFResult<Unit>` independently. After overlapping writes finish, retrieve once without delay. Persist and publish the latest valid server list including other shoppers’ changes. Verify the cases below.           |
| AC-56 | The write times out after local persistence                                       | Publish the saved local list, return success, retain the pending edit and start connectivity recovery.                                                                                                                           |
| AC-57 | The server explicitly rejects an edit with HTTP 400 or 403                        | Return failure without waiting for retrieval. Request an authoritative read through the coordinator and protect other pending and newer edits.                                                                                   |
| AC-58 | Ordinary server write returns HTTP 500 after local persistence                    | Revert only the failed edit, publish the corrected list and report the operation error once. Remain online without starting reconciliation or prompting to save a copy.                                                          |
| AC-59 | Bread, milk and eggs are checked in quick succession. Only milk returns HTTP 500. | Keep bread and eggs checked, revert milk and report the milk failure once. Do not trigger reconciliation or connectivity recovery.                                                                                               |

**AC-55 verification cases**

- Overlap three successful edits. Each caller gets its own result as its write completes. Start one retrieval as soon as
  the last finishes. If another shopper added milk, include it in the published result.
- Complete an edit and its refresh before starting another. Expect two immediate retrievals in total, regardless of the
  client presentation delay.
- Start a new edit during retrieval A. Test both completion orders. Discard A, then start exactly one replacement read
  after A and the successful edit finish. No merge is triggered by the stale response.
- Return HTTP 500 from the refresh after confirmed writes. Publish the saved local list and report the refresh failure
  once. Stay online without rolling back writes, changing their results or initiating a merge.
- Lose connectivity after confirmed writes but before retrieval completes. Publish the saved local list and enter
  recovery without marking confirmed writes pending or replaying them.

### Group 8 — Application lifecycle

| ID    | Given and when                                                                                          | Expected outcome                                                                                                                                                                                                                     |
|-------|---------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| AC-60 | App enters the background during recovery                                                               | Suspend scheduled probes and retries. Start no new synchronization until foreground entry.                                                                                                                                           |
| AC-61 | A merge is in flight when the app enters the background                                                 | Allow completion if the OS permits. If interrupted, retain pending changes for recovery.                                                                                                                                             |
| AC-62 | App returns after less than one hour on an unchanged network                                            | Reassess connectivity and resume interrupted work. Elapsed time alone does not trigger a merge.                                                                                                                                      |
| AC-63 | App returns after exactly one hour or longer                                                            | On an already available network, probe immediately. Reconcile eligible server-backed lists even with no local edits. Apply the age and missing-list rules.                                                                           |
| AC-64 | App returns after a short absence with a network change                                                 | Verify the new network and reconcile on confirmed reconnect regardless of time away.                                                                                                                                                 |
| AC-65 | Reconciliation runs on foreground return                                                                | Keep the list visible without a startup loading screen. Pause edits during the merge. Show the sync indicator after three seconds and apply successful updates silently, preserving scroll position and active input where possible. |
| AC-66 | Shopper edits offline, backgrounds the app and regains connectivity before returning five minutes later | Start no synchronization in the background. Reassess connectivity immediately on foreground entry and reconcile after confirmed recovery despite the short absence.                                                                  |

## Data integrity and accepted risks

### Agreed handling of offline removals (AC-18 and AC-19)

Hide a removed server item immediately. Persist its server ID and removal timestamp across restarts and include the
removal in reconciliation until the V2 result is applied. A timeout does not clear it. An item added and removed locally
may be discarded outright only if it was never submitted. A lost acknowledgement leaves its status uncertain.

The repository and model carry `removed`. Because `ListServiceImpl.mergeLocalWithServerList` builds its request from
loaded category items, ensure hidden removals reach the request even though the shopper cannot see them.

### Offline additions and item identity

The BFF’s `MergeItem.create` converts `externalId` to a required numeric `item_id`. V2 identifies new items by a null
ID. Represent an unassigned server ID as absent in the merge request. The current model and request mapping need to
support this case.

No additional local item ID is proposed for the MVP. `ListRepositoryImpl.checkOffItemLocally` already looks up an item
by tag when the server ID is absent. This assumes one matching row per tag. If the shopper adds the same tag again while
its removal is still pending, restore the retained item, preserve its server ID, clear the removal timestamp and mark it
unchecked. Persist the restored state. Keep one item for the tag and submit no separate removal or new addition. A
client-only identifier cannot deduplicate a write on the server.

The V2 merge addition path passes no existing item to the item state machine. Duplicate handling after a lost response
remains unverified.

**Suggested verification for AC-19.** Remove server-backed milk offline, add it again before reconciliation and restart
offline. Verify one visible, unchecked milk item with its original server ID and no removal timestamp. Verify the next
merge contains only that item for milk.

### Duplicate additions on retry

**Accepted MVP risk.** If the server adds an item but the client loses or discards the response, the next merge may
resubmit the addition without its assigned server ID. This could create a duplicate. Keep the existing V2 merge and
retry behavior for LS-2682.

**Future improvement.** Test a lost response after a committed addition, including a retry after app restart. Evaluate
server-side idempotency so retrying the same addition has no extra effect while a later intentional addition remains
possible.

### Timed-out current-list writes (AC-56)

A timeout leaves the server outcome unknown. Retain the locally persisted edit as pending, enter connectivity recovery
and reconcile the current list when eligible. Do not replay the individual add, remove, check or uncheck request. No
operation journal is required. Existing V2 rules apply, including the accepted risk of duplicate additions.

### Verification during implementation

Verify removal persistence across termination and restart. Exercise both timeout paths in AC-30, including reconnecting
with no local edits.

## Remaining design work

- **Coordination checks.** Verify stale reads in both completion orders, mixed write outcomes and network loss between
  an acknowledged write and the independent refresh.
- **Public interfaces.** Verify Swift exports and client migration against
  the [contract checks](LS-2682-public-interfaces.md#contract-checks-for-implementation).
- **Future improvements.** Revisit editing during reconciliation, duplicate prevention, manual refresh, richer decision
  dialogs, postponement, refresh notifications and reference data freshness after the MVP.
  Also consider preserving the [anonymous list and pending sign-in decision](#signing-in-with-an-anonymous-list)
  across restarts so the shopper can answer “Save your shopping list?” before startup replaces any local data.
  - **Application readiness.** After the online/offline work is complete, consider exposing a `ReadinessState`
    through `ApplicationStateStore` alongside authentication and connectivity. Once authentication succeeds and
    the local session is established, `SignIn` would return `BFFResult.Success(Unit)` even if a subsequent data
    load fails. `SessionCoordinator` would use the same readiness rules for sign-in and session restoration.
    - Start at `NotInitialized`, move to `Loading` during initial setup and publish `Ready` when setup succeeds.
    - Use `Degraded` when the shopper can continue with limited functionality, for example when user properties
      are unavailable and only features that depend on them need to be withheld.
    - Use `Unavailable` when essential data is missing, for example if initial provisioning fails and there is
      no usable local data. Explain the interruption and offer a retry without asking the shopper to sign in again.

    Many failures may require a server-side fix. The coordinator could retry failed loads automatically with
    backoff and update readiness when service recovers, without requiring the shopper to take action.

Implementation planning and code changes are deferred until after this review.
