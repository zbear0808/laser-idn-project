# Input, bindings, rekordbox and CDJ: legacy survey

Base `2ac2f5d8` (worktree `legacy-removal`, branch `legacy-removal/plan` at `78f35734`, which adds only the brief). Paths are under `src/laser_show/` unless they start with `test/`. *Read* = read the code or ran grep or `git log -S`; *Ran* = ran `clj -M:callgraph`.

## Summary

There's little legacy in this area, and none of it is a migration. `state/migration.clj` has no input row (*Read*), and `input/**`, `rekordbox/**` and `djlink/**` have no old-shape reader, alias, version check or shim (*Read*: grep for `legacy|migrat|compat|deprecat|old|version|(or (:`, and every hit checked by hand). What is left falls into three groups:
- **Pre-F-2 controller setup:** the `setup-markers` test in `persistent/with-setup-in-use`, a pre-F-2 show fixture, two tests, and docstrings.
- **Binding behaviours from older projects** (`:retrigger :toggle :quantized-decay :one-shot`): pinned by one docstring and five tests. No code reads them; they fall through as non-momentary.
- **Projects saved before `:macro-map`:** two tests and a docstring sentence.

In total this is about **−5 src and −70 test lines**, plus a 21-line fixture file. There are two hard cases. `with-setup-in-use` also serves the default show and the empty show (File ▸ New), so it gets simplified, not deleted. The behaviour normaliser in `learn-attempt/cell-behavior` also serves today's bindings that have no `:behavior`. Beside the legacy, I found dead code that no build ever wrote: four trigger action types, one of them dispatching an event with no handler, and the write-only `:active-triggers`. It's listed separately for the owner to fold in or leave.

## Items

| # | file:line | What it is | Keeps what working | Action | Depends on | Risk | Tier 2 / safety | Lines src/test |
|---|---|---|---|---|---|---|---|---|
| 1 | `state/persistent.clj:251-264` (`setup-markers`, the marker check in `with-setup-in-use`), `:463` (`(keys setup-markers)`) | A saved `[:config :midi]` counts as "the show's own setup" only if it has `:devices`, and `[:config :osc]` only if it has `:address-mappings`. | Shows saved before F-2, whose `:midi {:enabled? false :device nil}` and `:osc {:enabled? false :port 8000}` maps lack those keys, open with the setup in use. | **Simplify** to `(map? saved)`: a show with no setup map of its own takes the one in use. Delete `setup-markers`; `default-show-files` dissocs `[:midi :osc]` by name. | `apply-loaded-project` `:353`, `default-show-state` `:423`. 36 depth-1 callers of `apply-loaded-project` (*Ran* `callgraph callers`). | Today's build always writes both markers: the domain defaults have them (`domains.clj:283,285`) and `with-setting` writes them (*Read*). The default show ships no `:midi`/`:osc` key (`persistent.clj:463`), and the empty show passes `{}`, so both keep today's path. Only maps without the markers change: pre-F-2 files and `test/laser_show/routing/zone_shows/zones.edn` (owned by area 01). That test's round-trip assertion already drops `:midi`/`:osc` (`zone_shows_test.clj:220-222`). See Hard case 1. | Tier 2 (saved file) | −3 / 0 |
| 2 | `state/persistent.clj:340-345` (docstring of `apply-loaded-project`), `:455-457` | Says "every show saved before F-2, and the default show". | Docs for #1. | **Simplify**: "a show with no MIDI or OSC setup of its own (the default show, an empty show)". | none | none | — | −1 / 0 |
| 3 | `state/domains.clj:284`, `:286` (`:osc` and `:midi` docs) | "A show saved before F-2 has no :address-mappings / no :devices here ({:enabled? false :device nil} …) and opens with the setup in use". | Docs for #1. | **Simplify** to the wording in #2. The defaults stay: today's build writes these keys. | `laser-show.docs-test` (if it checks domain docs) | none | — | 0 / 0 |
| 4 | `state/domains.clj:290` (`:input` doc) | "A project saved before it has no :macro-map, and opens with this default's {}". | Pre-fader projects. | **Delete the sentence.** **Keep the default** `{:trigger-map {} :macro-map {}}`: today's build writes both. The `[:config]` merge-over-defaults that fills it on open is area 01's to decide. | none | none | — | 0 / 0 |
| 5 | `test/laser_show/state/controller_setup/pre-f2-show.edn` (whole file) | A pre-F-2 show fixture. | Pins #1. | **Delete.** | `controller_setup_test.clj:23-24,52-70,264-270` | none | Tier 2 fixture | 0 / −21 |
| 6 | `test/laser_show/state/controller_setup_test.clj:2-7` (ns docstring), `:23-24` (`pre-f2-show`), `:52-58` `an-old-show-keeps-the-controller-setup-in-use-test`, `:60-65` `an-old-show-opens-with-its-bindings-and-clean-test` | Old-show pins. | #1. | **Delete** the two tests and the def, and drop the pre-F-2 sentence from the ns docstring. The current path ("a show with no setup of its own keeps the one in use") stays pinned by `new-and-open-keep-the-setup-and-window-in-use-test` `:248` (New with the default show, an empty show) and `sync-never-tears-down-what-runs-test` `:167`. | — | `an-old-show-opens-with-its-bindings…` also asserts the trigger map round-trips clean. `persistent_test/macro-map-survives-save-and-load-test` and the trigger walk cover a saved trigger map (*Read*). | — | 0 / −17 |
| 7 | `test/laser_show/state/controller_setup_test.clj:264-270` `a-show-whose-window-isnt-a-map-still-opens-test` | Uses `pre-f2-show` as its base. | Not legacy: a corrupt window value is a defensive read. | **Keep**, rebased on `(persistent/project-files (domains/build-initial-state))`. | — | none | — | 0 / 0 |
| 8 | `input/learn_attempt.clj:70-73` (`cell-behavior` docstring) | "a :retrigger, :toggle, :quantized-decay or :one-shot binding from an older project follows the cue's mode, so it is :follow". | Old binding behaviours. | **Delete the sentence.** **Keep the code** `(if (= :momentary behavior) :momentary :follow)`: a `nil` behaviour is today's (a binding learned with none). See Hard case 2. | `subs/trigger-editor-behavior` `subs.clj:1817`, `handlers/input/handle-input-start-learn` `input.clj:338` (*Ran* `callgraph callers`) | none | — | −2 / 0 |
| 9 | `test/laser_show/subs_test.clj:745`, `:749` | The bound binding uses `:behavior :quantized-decay`, with the message "an older project's binding plays the cue's mode". | Pins #8. | **Simplify**: bind with `:follow`, keeping the precedence assertion (the binding's behaviour beats the editor's choice), and drop the message. | — | none | — | 0 / 0 |
| 10 | `test/laser_show/ui_test/trigger_editor_test.clj:193-197` | `testing "a binding with an old behaviour shows as following the cue"`. | Pins #8. | **Delete** the `testing` block. | — | A TestFX namespace: run `-n laser-show.ui-test.trigger-editor-test` headless. | — | 0 / −5 |
| 11 | `test/laser_show/events/handlers/triggers_test.clj:224-227` `non-momentary-release-does-nothing` | Uses `:behavior :retrigger` as "the non-momentary one". | Old behaviour value. | **Simplify** to `:follow`. | — | none | — | 0 / 0 |
| 12 | `test/laser_show/events/handlers/triggers_test.clj:813` (`c-actions`) | The sweep's behaviours `[nil :momentary :follow :retrigger :toggle :one-shot :quantized-decay]`. | Old behaviour values. | **Simplify** to `[nil :momentary :follow]`: 630 actions become 270. | `trigger-actions-send-only-performer-events-test` | none | — | 0 / 0 |
| 13 | `test/laser_show/events/handlers/triggers_test.clj:22` `legacy-cue-trigger-dispatches-grid-event` | The name says legacy, but the body is today's `:trigger-cue` with no `:behavior`. | Nothing. | **Rename** (for example `cue-binding-triggers-the-cell-test`). | — | none | — | 0 / 0 |
| 14 | `test/laser_show/events/handlers/triggers_test.clj:323-330` `unknown-action-plays-nothing-test` | "what an older build does with a newer show's bindings (02-record.md §0)". This is forward compatibility. | An older build opening a newer show: moot with no users. | **Keep, reword**: a hand-edited binding of an unknown `:type` plays nothing. The `case` returns `nil` on its own, so no code depends on this. Or delete it: the sweep (#12) already has `:no-such-type`, though it doesn't assert `nil`. | — | none | — | 0 / 0 (−8 if deleted) |
| 15 | `test/laser_show/events/handlers/input_mapper_test.clj:184-190` `missing-macro-map-is-empty-test`, `:114` (the `::none` branch of `with-macro-map`) | "invariant 7: a project saved before faders has no :macro-map". Its "(the load merges [:config] shallowly)" is also stale: the merge is two levels deep (`persistent.clj:242`). | Pre-fader projects. | **Delete** the test and the `::none` branch. | — | The store writing every control's own key, with no fader, stays covered by `store-keys-name-what-the-mapper-writes-test` `:192` and the mapper tests run with `{}` (*Read*). | — | 0 / −9 |
| 16 | `test/laser_show/state/persistent_test.clj:542-551` `old-project-without-macro-map-loads-test` | "invariant 7: a file from before the faders has no :macro-map". | Pre-fader projects. | **Delete**, or hand to area 01 if it keeps a test of the `[:config]` merge-over-defaults. | `apply-loaded-project` | none | Tier 2 (saved file) | 0 / −10 |

Seams, each named once:
- `test/laser_show/routing/zone_shows/zones.edn:11,34` is also a pre-F-2 show (`:osc {:enabled? false :port 8000}`, `:midi {:enabled? false :device nil}`). **Area 01** owns it and `zone_shows_test.clj:220-222`'s "a show saved before F-2 takes the one in use" message.
- The `[:config]` `:merge-defaults?` merge (`persistent.clj:75,242`) is what fills `:macro-map` and any other missing `[:config :input]` key. **Area 01.**
- `plans/2026-12-03-controls-map/01-contract.md` opens with the Tier 2 question "Must files, add-ons or bridges made before this change still work?". **Area 05** (planning guide and plans).
- Nothing in `protocols/plan` or `shrink-review/review` plans or edits any item above (*Read*: `git show` and grep of both plan folders). `protocols` relies on the `[:config]` merge for its new saved keys ("Additions need no migration"), so it's a reader of area 01's decision.

Checked and **kept** (not legacy; *Read*):
- `handlers/input.clj:243-256` `saved-midi`/`saved-osc`, and `sync-leaves-out-a-saved-value-settings-couldnt-make-test`: these read today's file defensively.
- `rekordbox/apply.clj:23-36` `anchor-ms`: its fallback chain to `:timeline/tc-start` serves today's hand-aligned shows.
- `rekordbox/match.clj:43-49`: this is track title "version" text, the vendor's data.
- `timeline/playback.clj:200` `latency-ms` `finite`: a defensive read.
- `djlink/decks.clj`, `input/djlink.clj` (beat-link's API), `input/osc.clj` `default-mappings`, `input/keyboard.clj` `key-id` (today's persisted id), `input/gamepad.clj`, `midi.clj`, `mtc.clj`, `link.clj`, `learn.clj`, `router.clj`, `store.clj`.
- `test/laser_show/input/trigger_test.clj:127`: `:fx/event :retrigger` stands for a choice the editor doesn't offer. This is defensive, not a reading of old data; any unknown keyword would do.

Dead but **not legacy** (no build ever wrote them; for the owner, Hard case 3):

| # | file:line | What | Evidence | Lines src/test |
|---|---|---|---|---|
| D1 | `events/handlers/triggers.clj:108-121` | Action types `:blackout`, `:start-timeline`, `:stop-timeline` and `:apply-preset`. `:apply-preset` dispatches `:preset/apply`, which **no handler handles**. | No writer in `src/` (grep). `git log -S` finds no view, input or state code that ever wrote them; they were added speculatively in `23fc7cc9` (2026-10-18), and `84f51482` lists `:preset/apply` as "decision 17's". | −10 / −16 (`start-timeline-action-emits-play-test` `triggers_test.clj:264-279`, plus the sweep's type list `:810-811`) |
| D2 | `events/handlers/triggers.clj:110` `:tap-tempo` | A bindable tap tempo with no Learn UI. | Tested on purpose: `tap-tempo-binding-taps-at-the-input-time-test` `triggers_test.clj:417` ("06 §4"), the trigger walk `trigger_walk_test.clj:154`, `input_test.clj:391`. | **keep** (a planned feature) |
| D3 | `events/handlers/triggers.clj:136-141`, `:222`; `state/domains.clj:78-79`; `state/persistent.clj:268` | `[:trigger-runtime :active-triggers]` is written on every press, with `:behavior (:behavior action :retrigger)`, a retired behaviour's name, and **read nowhere**. | grep: only writes, and tests that it's empty (`triggers_test.clj:106,315,344,767`). | −8 / ~−4 |

## Hard cases

**1. `with-setup-in-use` is both legacy and current** (#1). *Read:* `default-show-files` strips `[:config :midi]` and `[:config :osc]` from the default show on purpose, "so New keeps the one in use" (`persistent.clj:455-463`), and the empty show calls it with `{}` (`:423`). Deleting the function would change File ▸ New. `:input/sync` would then apply the default setup: `:channel-filter nil` would clear the operator's channel filter, and the OSC port and mappings would reset to 9000 and `{}`. Only the marker test (`:devices`/`:address-mappings`) is pre-F-2. *Question for the owner:* "When you open a show, it keeps your MIDI and OSC setup unless the show saved one. Today a show 'saved one' only if its MIDI part names devices and its OSC part names mappings, which every show before F-2 lacked." Options:
- ★ **A:** a show saved a setup if it has the MIDI or OSC part at all. That is the same for every file today's build writes, and it's 3 lines fewer.
- **B:** leave the check as it is and only reword the docs. Nothing changes, but the reason for the check is gone.
- **C:** ship a setup in the default show and delete `with-setup-in-use`. New would reset the channel filter and the OSC port. Not recommended.

★ A because it keeps New and Open exactly as they are for every current file.

**2. The behaviour normaliser is mostly current** (#8). `(if (= :momentary behavior) :momentary :follow)` maps the old `:retrigger :toggle :one-shot :quantized-decay` to `:follow`. It also maps `nil`, and today's cue and effect bindings can lack `:behavior`: `cell-behavior` reads `(:behavior bound)` from whatever the trigger map has. Delete the docstring sentence and the pinning tests; keep the code. No question for the owner.

**3. Dead action types and `:active-triggers` are not legacy** (D1, D3). No older build wrote them, so the owner's "remove legacy" doesn't strictly cover them. They do sit in the same `case` and the same test sweep as #12. *Question for the owner:* "Four kinds of control binding (start show, stop show, apply preset, an old blackout) were never offered anywhere, and 'apply preset' would send an event nothing handles. A trigger table entry is also written on every press and never read." Options:
- ★ **A:** delete D1 and D3 in this plan's binding phase. It touches the same files and tests, and saves about 18 src and 20 test lines. Keep `:tap-tempo` (D2): it's tested as a feature.
- **B:** leave them to the dead-code or shrink track.
- **C:** delete D3 only.

★ A because the sweep in #12 is edited anyway, and leaving `:preset/apply` unhandled is a silent no-op.

## Suggested phases

Each phase stays green alone; they're independent of each other and of the migration deletions (area 01), except where noted.

1. **Controller setup** (#1–#7). Run `clj -M:mac-arm:test -n laser-show.state.controller-setup-test`, `-n laser-show.state.persistent-test`, `-n laser-show.routing.zone-shows-test` and `-n laser-show.services.open-sweep-test`. It's Tier 2 (a saved file), so the plan states the owner's answer to Hard case 1. It can land before or after area 01 deletes `zones.edn`. If area 01 removes the `[:config]` merge, this phase must land first or together with it.
2. **Binding behaviours and macro-map pins** (#8–#16, and D1/D3 if Hard case 3 is A). Run `-n laser-show.events.handlers.triggers-test`, `-n laser-show.events.handlers.input-mapper-test`, `-n laser-show.input.trigger-test`, `-n laser-show.subs-test`, `-n laser-show.events.trigger-walk-test` (D1 touches its bindings only if `:tap-tempo` goes, which it doesn't), `-n laser-show.events.handlers.input-test` and `-n laser-show.state.persistent-test` (#16). Headless UI: `clj -M:test-ui:mac-arm:test-ui-headless -n laser-show.ui-test.trigger-editor-test`. Then `laser-show.comments-test` for the docstring edits.

The integrator runs the full unit and UI suites once, in CI on the merged branch. Nothing here touches the safety stage, an output driver or the add-on API, so the output walk sweep isn't needed.

Totals: legacy about −6 src and −62 test lines plus the 21-line fixture (−70 if #14 goes). With Hard case 3 A, add about −18 src and −20 test lines.
