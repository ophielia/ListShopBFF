# LS-2682 — Observing the shopping list in SwiftUI

[YouTrack parent](https://listshop.myjetbrains.com/youtrack/issue/LS-2682) · [Public interface guide](LS-2682-public-interfaces.md#swift-interoperability) ·
20 December 2026

**Decision to make.** Can the existing SwiftUI shopping screen observe `StateFlow<ShoppingList?>` directly through SKIE,
including cancellation and resubscription? Use real list selection to answer this one question. The experimental wiring
is disposable.

## Work in YouTrack

| Ticket                                                             | Area | Task                                             | Depends on       |
|--------------------------------------------------------------------|------|--------------------------------------------------|------------------|
| [LS-2686](https://listshop.myjetbrains.com/youtrack/issue/LS-2686) | BFF  | Expose the current list through SDKHandle        | —                |
| [LS-2687](https://listshop.myjetbrains.com/youtrack/issue/LS-2687) | BFF  | Publish the current list after initialization    | LS-2686          |
| [LS-2688](https://listshop.myjetbrains.com/youtrack/issue/LS-2688) | BFF  | Publish the selected list after setCurrentList   | LS-2686          |
| [LS-2689](https://listshop.myjetbrains.com/youtrack/issue/LS-2689) | iOS  | Use the PoC SDK for app startup                  | LS-2687          |
| [LS-2690](https://listshop.myjetbrains.com/youtrack/issue/LS-2690) | iOS  | Render list selection from the SKIE flow         | LS-2688, LS-2689 |
| [LS-2691](https://listshop.myjetbrains.com/youtrack/issue/LS-2691) | iOS  | Verify observation and record the Swift decision | LS-2690          |

## Smallest working path

1. **ListShopBFF.** Have the existing
   iOS [SDKHandle](../../allshared/src/iosMain/kotlin/com/listshop/bffpoc/SDKHandle.kt) implement the minimal
   `ListShopBFF` directly. Expose `application` and `observables` alongside existing UCPs. Keep one mutable flow per
   handle inside the BFF. Expose `observables.currentShoppingList` as a read-only `StateFlow<ShoppingList?>` initially
   containing `null`.
2. **Initial value.** Delegate initialization
   to [OnboardingUCP.systemInitializeClient](../../listshop/src/commonMain/kotlin/com/listshop/bff/ucp/OnboardingUCP.kt).
   It returns a tag tree. On success, use the existing current-list path to obtain and publish the shopping list. Retain
   the existing initialization outcome for this experiment. Skip observable initialization state.
3.
**Selection.** [SetCurrentList](../../listshop/src/commonMain/kotlin/com/listshop/bff/usecases/list/SetCurrentList.kt)
currently stores the ID. Temporarily load and publish the corresponding list after successful selection. Check the
returned ID before publishing because retrieval can fall back to another list.
4. **lsc-ios.** Use the same handle in `AppViewModel` and `ListViewModel`. Keep the existing selection call in
   `ListManagementViewModel`. In `ListViewModel`, consume the SKIE export and reuse the current presentation mapping.
   Bypass explicit list fetches for startup and selection so they cannot mask a broken subscription.

## Test with two lists

Use a signed-in account with two distinguishable lists, A and B. Record the observed ID and visible contents for each
step. A temporary trace at publication and collection is sufficient.

| Check               | Evidence to collect                                                                                                                                                 |
|---------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Initial observation | An early observer handles a missing value safely. A late subscriber receives the current list. An empty list still renders as a list.                               |
| Live updates        | Keep one collector active. Select A → B → A, waiting for each selection to complete. Confirm the same collector sees both changes and the displayed contents match. |
| Navigation          | Leave the shopping screen and return. Verify that the latest list appears without an explicit client fetch.                                                         |
| Cancellation        | Stop collection, change lists, then subscribe again. Confirm the old collector stays silent and only one current observer updates the screen.                       |

If navigation recreates the screen on every selection, keep a temporary collector alive in the existing model for the
live-update check. Receiving the latest value on screen creation alone does not demonstrate live delivery.

## Stop and report

Record the result in [LS-2691](https://listshop.myjetbrains.com/youtrack/issue/LS-2691). Include the actual Swift
consumption snippet, cancellation behavior, any unexpected results and a recommendation. Choose direct consumption, a
small iOS adapter or a change to the observable contract. If blocked, record the blocker and unverified checks.

Stop after documenting the finding. Leave adapter implementation, other observable types, application state, events,
capabilities, resolution handling, connectivity, synchronization, refresh coordination, Android integration and
production migration outside this experiment.
