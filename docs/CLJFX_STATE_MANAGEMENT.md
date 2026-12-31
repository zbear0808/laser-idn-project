# State management

How this app reads, changes and saves its state. For cljfx itself, at the version the app uses: [subscriptions and contexts](https://github.com/cljfx/cljfx/blob/1.10.6/README.md#subscriptions-and-contexts), and [pure event handling](https://github.com/cljfx/cljfx/blob/1.10.6/examples/e18_pure_event_handling.clj).

## Reactive state in this app

The app owns **one atom containing a cljfx context**. [`app/create-app`](../src/laser_show/app.clj) mounts it with `fx/create-renderer`; [the event pipeline](../src/laser_show/events/core.clj) commits the next state and keeps the context's cache.

- **Render reads:** subscribe through the component's supplied `:fx/context`: `fx/sub-val` for a cheap, narrow lookup, `fx/sub-ctx` for a derived selector with stable arguments. Finish every read before returning: a lazy sequence or callback that reads the bound context later is too late. `state/get-raw-state` and atom derefs register no dependency. [`state/root-context->snapshot`](../src/laser_show/state/core.clj) is the only reader of cljfx's internal context map; never call it from a view.
- **Child components:** return `{:fx/type child :id id}` and let cljfx supply the child's context. Don't forward the parent's, even inside a props map or a captured callback: it becomes part of the cache key and keeps old generations alive. A helper called synchronously during render may use it. Pass label and menu builders as top-level functions or `[f & args]` data, so equal inputs give equal descriptions. Keep render functions pure: a cache hit skips their bodies.
- **Cache size:** two generations of 4096 entries ([`state/subscription_cache.clj`](../src/laser_show/state/subscription_cache.clj), `cache-factory` in [`state/core.clj`](../src/laser_show/state/core.clj)). A render's working set plus its new descriptions must fit in half a generation, or a rotation drops entries the next render recomputes (the busiest measured screen used 1036; `cache-working-set-test` checks the Grid with both editors). A view must subscribe to everything it shows; it can't rely on eviction to refresh it. Re-measure view calls on a representative tree before changing the size.
- **Renderer options:** `fx/create-renderer` always gets an `:error-handler`, and `laser-show.dev-renderer/middleware` only with render validation ([Dev tools](CLJFX_DEV_TOOLS.md)). Its `:fx.opt/map-event-handler` is one app instance's handler (`events/instance-handler`); middleware must not wrap or replace that single dispatcher.
- **Events:** send a stable entity ID and what the user changed. The handler resolves the entity from its current `:state`, validates the value and returns `{:state new-state}` and/or named effects. Enter in a text field gives a JavaFX `ActionEvent`, not the text: extract the input on the FX thread, and put only plain data in the document or undo history. An edit to an effect or cue item names it by id (`:effect-instance-id`, `:owner-id`, `:item-id`), not by its place in a chain: `wrap-effect-instance-target` resolves the current path before the Show Lock judges the edit, and a target that's gone gets `{}`. Install an event map on the control, or have its listener call `events/dispatch!`: a map returned from a native listener goes nowhere.
- **Writes:** only the event pipeline writes app state, on one thread. From any other, dispatch an event: a `swap!` from elsewhere is atomic and still gets lost, because an event in flight writes back the state it read before it. While an app runs, a direct write (`state/swap-state!`, `reset-state-vals!`, …) off the event thread throws in dev mode and in tests; in production it is done, and logged at ERROR. kondo flags direct writers in `src/`. Tests and the REPL use `(events/write-state! f & args)`.
- **Workers:** a service reads one snapshot with `state/get-raw-state` and pure extractors. An effect hands blocking I/O to a worker that dispatches the result (and any progress) back; debounce with `:dispatch-later` and an id the handler checks, since a later one doesn't cancel an earlier one. When work can outlive a request, editor or document, include its identity and ignore superseded completions.
- **Identities for late results:** a result is checked against the owner it was started for, and a mismatch returns `{}` (no commit, no notice). The owners in use:
  - **App instance:** `events/instance-handler` drops a stopped app's events and effects, and `init-state!` starts a new context epoch.
  - **Open show:** `[:project :document-id]` changes only when New or Open goes ahead. Stamp the event with `h/for-document` and check it with `h/same-document?`. Anything that would discard the show re-checks its authorization (`may-discard?` in `handlers/menu.clj`).
  - **Learn attempt:** `[:ui :input-learn :active]` and its `:learn-id`.
  - **Device request:** request ids per kind (`input/devices.clj`).
  - **Scan:** `[:projector-ui :scan-id]`.
  - **Editor and gesture:** an editor's `:editor-id`, and a gesture's press id (`:history/gesture-id`).
  - **Timecode chase:** a chase episode's `:chase-id`.
- **Lifetimes:** shared UI state lives in the database; node dimensions and gesture state can be local; device handles and frame-rate data belong to their runtime owner (`input/devices.clj` owns MIDI ports and the OSC server, `input/link.clj` the Carabiner connection, `input/learn.clj` the learn listener; a drag's fallback payload lives on its Scene). Publish immutable status for declarative views, or sample the runtime snapshot in a lifecycle-managed painter. An `:on-created` listener runs for that instance: read the current target from `:user-data` when the input arrives, and clean up with the node ([Stale closures](STALE_CLOSURES.md)). `:on-advanced` on `ext-on-instance-lifecycle` means the instance was replaced, not that its props changed.
- **Refused native edits:** JavaFX changes a checkbox, combo, slider or spinner before the handler decides. Wrap such a control in `applied-value/applied-control` ([`views/components/applied_value.clj`](../src/laser_show/views/components/applied_value.clj)), which puts the applied value back after a refusal. Text fields commit through `commit-field`, which restores the applied text. A spinner is a `number-spinner`, which does both.
- **Verification:** `events/flush!` waits for events queued ahead of its marker, not for a worker's result or a render. Wait for the expected state **and** re-query the visible control when the check is about the UI.

The BPM field shows the loop: `subs/bpm` reads through the supplied context ([`toolbar.clj`](../src/laser_show/views/toolbar.clj)), committing text sends `{:event/type :timing/set-bpm :bpm new-bpm}`, and [the handler](../src/laser_show/events/handlers/timing.clj) updates the current state.

## The event pipeline

[`events/core.clj`](../src/laser_show/events/core.clj) runs every event on one thread (`laser-show-events`, the cljfx agent), one at a time:

1. `dispatch!`, or a view's event map, queues the event and returns. Both pass through `events.latching` first, on the dispatching thread: an E-STOP or BLACKOUT press, or Stop streaming, engages the kill latch there, and every engine sends dark while it's engaged, whatever the event thread is doing. The show clock releases BLACKOUT's once it has published a tick drawn from the dark state.
2. The co-effects put `:state` and `:time` on it; the pure handler (`handlers/handle-event`, inside the middlewares `handle-event-pipeline` lists) returns effects.
3. The effects run: `:state` first, then `:input/sync-learn`, then the rest in the map's order, and the follow-ups (`:dispatch`, then `:dispatch-n`) last. A follow-up's `:recovery/write` or `:rig/write` is newer than the event's own, and one that ends the app (Save, then Exit) leaves nothing undone. The atom's watch re-renders on the FX thread.

| Where an effect runs | Effects |
|---|---|
| event thread, inline: the event it leads to runs in this turn | `:dispatch`, `:dispatch-n`, `:show-clock/read`, `:project/save`, `:project/load`, `:example/load`, `:settings/write` (when it fails, and when it works again) |
| event thread, with no follow-up event in this turn | `:state`, `:input/sync-learn`, `:recent/remember`, `:output/write-status`, `:output/error`, `:output/release-dark-latch`, `:system/exit`, `:dev/reload`, `:dev/deliver`, `:dev/swap-state` |
| effects pool (`events.effects.async`) | `:recent/read`, `:debug/save-state`, `:rekordbox/read`, `:ilda/read`, `:ilda/write`, `:midi-file/read`, `:export/write`, `:cell-file/read`, `:cell-file/write`, `:browser/list`, `:browser/read-item`, `:rig/flush`, `:addons/install`, `:projectors/scan`, `:projectors/check`, `:system/open-url`, `:system/open-folder` |
| FX thread (`events.effects.async`) | `:fx/show-file-chooser`, `:clipboard/write`, `:clipboard/read`, `:window/set-fullscreen` |
| timer thread (`events.effects.timers`) | `:dispatch-later`, `:history/gesture-alarm` |
| the device's worker (`input.devices`, `input.link`, `input.djlink`) | `:input/check-devices`, `:input/midi-*`, `:input/osc-*`, `:input/ltc-*`; `:link/connect`; `:djlink/start`, `:djlink/stop` |
| the rig and recovery writers (`state.rig-store`, `state.recovery-store`) | `:rig/write`; `:recovery/write`, `:recovery/clear`, `:recovery/set-aside` |
| the output runtime's thread | `:multi-engine/start`, `:multi-engine/refresh`, `:multi-engine/stop`; `:output/status` comes later, from the output-status thread |

An effect off the event thread sends its reply through the dispatch fn it was given, which queues it behind the current event. Its payload and reply are in its fn (`effect-…` in `events/core.clj`, or in `files.clj` or `timers.clj` in `events/effects/`), and for a device's worker in the namespace the table names; the reply is usually an event the payload names (`:on-result`, `:on-failed`, `:then`).

Nothing on the event thread may block waiting for an event it dispatched: that event only runs after the current one.

**Failures.** A handler or middleware that throws is logged, and the status bar says so (`with-handler-errors`). An effect that throws is logged and said there too, and the event's other effects still run (`guard-all`), except `:state`, `:dev/swap-state`, `:dispatch` and `:dispatch-n`, whose throws go on uncaught. Under strict events (`strict-events?`, which the test runner turns on) both throws go on to whoever runs the event.

**App instances.** Each mounted app is an instance (`new-instance!`). Once `app/stop!` retires it, its late events are dropped, an effect of one still running does nothing, and it never writes into the context of the app started after it (`state/swap-state-in-epoch!`).

**Without an app** (tests, the REPL), `event-handler` and `dispatch!` run everything synchronously on the calling thread, and later callbacks on theirs.

## Undo history

[`handlers/history.clj`](../src/laser_show/events/handlers/history.clj)'s `wrap-history` pushes an undo snapshot for each undoable document edit and `wrap-dirty` derives `[:project :dirty?]` from the saved baseline; [`state/history.clj`](../src/laser_show/state/history.clj) is the pure side. A handler steers them with meta keys, which never reach cljfx as effects:

| Key | On | Does |
|---|---|---|
| `:history/skip?` | event or effects | never push a snapshot |
| `:history/coalesce-key` | event or effects (the effects win) | merge a burst into one step |
| `:history/description` | event or effects | the undo label |
| `:history/backfill` | effects | `(fn [document] document)` for content that isn't a user edit, applied to every snapshot and the saved baseline, so it is never undone or unsaved |
| `:history/recording` | effects | `{:session id :moves #{[effect-id key]}}`: a hand move a recording session records; its step is tagged so the pass's write folds it in, and an Undo of it drops those moves from the pass |
| `:history/recording-write` | effects | the session's id on a pass's write: one step with the session's tagged steps under it, an open press kept open |

An event a trigger dispatched (`:source-trigger`) is never an undo step.

**Gestures.** A press owns the one open transaction by its `:history/gesture-id`, a fresh UUID its control makes; its begin, its edits, its end and its abort carry it. Only an undoable change from the open press extends it. Any other undoable edit interrupts it: the press's step is sealed against the document before that edit, which then gets its own step, and the press's later events do nothing. Undo, Redo, Close and the deadline (`stale-transaction-ms` after its last change, through a `:history/gesture-alarm` wake-up) seal it too.

## Opening a show

[`persistent/apply-loaded-project`](../src/laser_show/state/persistent.clj) replaces the show with a project zip's contents, after `checked-project-files` has refused anything that isn't a show. What it keeps and fills in:

- **The rig stays:** this machine's projectors, virtual projectors, `[:rig]` and calibration stay as they are (D-30). The zip's copy of the rig is only read, to match the show onto this rig, and the show's pins follow their units to this rig's ids (`rig-file/rename-pins`).
- **The group copy:** the rig's copy keeps the definitions of the groups its lasers are in that the incoming show doesn't define, as they were; the incoming show's own definitions win, and none goes into the show (`rig-file/with-group-copy`).
- **Clean on open:** a keyframe animation's or a vibe role's setting that is missing or no edit could make opens as one is made (`keyframes/filled`, `library/vibe-role-defaults`) before the saved baseline is taken, and a tempo that isn't a finite positive number opens as the default (`opened-bpm`), so the show isn't unsaved right after it opens. It gets a new document identity (`reset-session`).
- **Machine settings stay:** `[:config]`'s `:window`, `:midi`, `:osc`, `:djlink`, `:link`, `:gamepad`, `:keyboard`, `:timecode` and `:places` are this computer's (`domains/machine-config-keys`, saved in settings.edn by `:settings/write`), so Open and New never change them and send no device sync. The show's own `[:config]` keys are `domains/show-config-keys`; any other key a zip holds is ignored.
