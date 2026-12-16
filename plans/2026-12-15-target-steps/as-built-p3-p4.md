# Target steps: P3 and P4, as built

**Branch:** `target-steps/p3-p4` (worktree `../laser-idn-worktrees/target-steps-p3p4`), base `454a48fb`. Not merged, not pushed.

## Commits

| Commit | What |
|---|---|
| `535fd1f3` | P3: zone patterns, the pattern pads and the zone reactions are deleted. The Zone step key's own events and Perform's STEP pad. The saved shape and the tests follow. |
| `0aaedc10` | The modulatable `:choice` control goes: only zone patterns used it. |
| `39d1d798` | README, `docs/VISUAL_EDITORS.md` and `sizing.clj`'s `:row-height`; `docs/images/perform.png` re-shot. |
| `ee97cbbb` | `main-window-test/cue-chain-editor-footer-fits-test` looked for "Pattern:" (gone since P2). |
| `b9188828` | P4: Reroute's renames. |
| `f5c1f653` | deslop: `frame-service/zone-ctx` was a pass-through. |

`src`: +705 −2,086 lines. `test`: +1,284 −3,185 lines.

## What was built

### P3 (Q2, Q3, Q4 ★)

- **Gone from `src`:**
  - the `:zone-pattern` effect and its model (styles, presets, lane, reach, warnings, fold, pads);
  - the zone stage's pattern half (`lit-styles`, `permutation`, move and gate, `effective-style`, `run-pattern`, `pattern-defaults`, `lane`);
  - `[:pattern-pads]`, `[:config :pattern-pads]` (and from `show-config-keys`), the reset on Open and New;
  - `:pattern-pads/*` and `:show-clock/pattern-due` with the pending-style commit on Stop and Retrigger;
  - `pad-timing`'s `due?`, `schedule-slot` and `clock-on?` (`switch-at` and `press-beats` stay for recording);
  - `pattern_pads.clj` and `switch_pad.clj`, the Grid strip and Perform's ZONE PATTERN row;
  - the `:pattern-pad` trigger action, with its learn name and one-key type;
  - the `:ref` and `:ref-list` controls and `:chain/edit-ref-list`;
  - the pattern window's `:zone-pattern` kind (the dialog is Reroute's alone);
  - the "New zone pattern" menu (an empty cell now offers "New Reroute cell");
  - the four zone reactions with `lane`, `places`, `zone-hint`, the Tap menus' hints and `vibe-tap-hints`;
  - the library's pattern arms (lane place and warnings in the lint);
  - the show clock's `:zone-steps`;
  - the pattern subs (`zone-pattern-at`, `pattern-fold`, `zone-patterns-in-use?`, `pattern-pad`);
  - the pattern CSS;
  - `effects/choice-at` and the modulated-choice step in `resolve-effect-params`;
  - `subs.clj`'s `:zone-pattern?` cell flag.
- **Kept and renamed:**
  - the CSS classes the step grid and Perform read, as `zone-hint`, `zone-now`, `zone-fold`, `zone-fold-icon` and `zone-warning(-warn|-error)`;
  - the badge glyph, as `grid-cell-steps-glyph`;
  - Reroute's chip and table classes, as `reroute-chip(-none)`, `reroute-place` and `reroute-arrow`;
  - the Target menu's `:steps` scope, as `:places` (the steps rows and a Reroute's table; `:pattern` is gone).
- **STEP (Q4):**
  - `:pattern-pads/step` is now `:zone-step/press` (NEW `events.handlers.zone-step`, skipped in blackout). `:zone-step/pointer` is the pad's press and `:zone-step/clear-control` its Clear.
  - The trigger action `{:type :zone-step}` sends `:zone-step/press`.
  - The STEP pad is NEW `views.components.step-pad`, `#step-pad`, in Perform's `#step-row` ("STEPS") between the meters and the status line. It shows while any cue or library show has `:target-steps` (`routing-subs/steps-in-use?`).
- **Reroute only:**
  - `zone-patterns/stage-index` takes no effect-id.
  - `cue-stage-effect` is now `cue-reroute`.
  - The window title is "Reroute — Cue A1 "Beams"", with the buttons `#reroute-window-remove` and `#reroute-window-close`.
  - The show lock's notice is "Reroute edit refused".
  - `vibe-refused-text` says "B3 (Reroute) can reach the crowd…".
  - Recording's words: "with steps or a Reroute", "(steps, a Reroute or a timeline)".
- **Saved shape:**
  - `:pattern-pads {}` is out of all ten `project-metadata.edn` files: the default show and the nine examples. The line was deleted by hand. `examples-test` and `default-show-round-trips-test` pass, so the writer gives the same bytes as a re-export would.
  - The line is also out of the six `rig_shows/*.edn` fixtures.

### P4 (Q12 ★)

- `routing/reroute.clj` (`laser-show.routing.reroute`, was `routing/zone_patterns.clj`); its vars are now `parameters`, `instance` and `reach`.
- A cue's `:reroutes` (was `:zone-patterns`).
- The domain `:cue-reroutes` (was `:cue-zone-patterns`).
- The error keys `[:reroutes :cue id]` and `[:reroutes :effects id]`.
- `events.handlers.reroute`, routed by `"reroute"`, with `:reroute/add-to-cue`, `:reroute/remove-from-cue` and `:reroute/new-cell`. History labels and show-lock entries follow.
- **Beyond the brief, for the grep:**
  - `views.dialogs.reroute-editor` (dialog `:reroute-editor`, gallery scene `dialog-reroute-editor`) and `views.components.reroute-editor`;
  - the test namespaces `routing.reroute-test`, `events.reroute-handlers-test`, `ui-test.reroute-test`, `views.reroute-desc-test` and `views.dialogs.reroute-editor-test`.

## Tests (focused only, `mac-arm`)

- **Red first:**
  - `events.zone-step-handlers-test` didn't load without `events.handlers.zone-step`.
  - `views.tabs.perform-test/step-row-shows-when-steps-are-used-test` failed 4 times with the row forced hidden.
  - `main-window-test/cue-chain-editor-footer-fits-test` was red before `ee97cbbb`.
- **Green, unit:** one batch of 82 namespaces after P4, 1,523 tests, 231,275 assertions, 0 failures. It covers every unit namespace touched, plus the following:
  - comments, docs, or-defaults, colour-literals and examples;
  - target-steps, targets, step-grid-handlers, cue-chain-handlers, timeline-handlers, clipboard, timing-handlers, show-time and renderer-wiring;
  - the step-grid component, zones-desc, history-walk and recording-walk.

  After the deslop: frame-service, show-clock, contact-sheet, offline-render and rig-shows are green.
- **Green, UI headless, one namespace at a time:**

  | Namespace | Tests |
  |---|---|
  | reroute-test (was zone-patterns-test) | 7 |
  | perform-test | 25 |
  | vibes-test | 14 |
  | grid-test | 18 |
  | step-grid-test | 15 |
  | dialogs-test | 12 |
  | compact-editors-test | 4 |
  | timeline-editor-test | 47 |
  | keyboard-trigger-test | 22 |
  | modulator-editor-test | 21 |
  | rig-report-test | 9 |
  | main-window-test | 13 |

  The views tests `whole-map-reads-test`, `child-context-retention-test` and `published-effects-test` run in the unit batch.
- **Dev:** `ui-gallery-test`: 2 tests, 83 assertions.
- **Checks:** kondo is 0 on `src test scripts` and on `dev`. The reflection check passes.
- **Not run (lane):**
  - **The scorecard.** `:zone-params` now resolves a Reroute alone, where it used to resolve a Reroute and an Alternate pattern. Its baseline (4,754) will likely read under 85 %: lower it to the number the failure gives. The `:tick*` rows lose the per-tick `:zone-steps` map. These numbers are *unverified*.
  - The full suites and the sweeps.

## Contact sheets

`debug-output/sheets-ts-p3.clj` plays three cues on the rig_shows starter at beats 0 to 3.5:
- `steps`: the § 7 grid;
- `alternate-steps`: `fill :alternate 8` at 2 a beat;
- `reroute`: a circle on Left with a Reroute Left → Right.

The sheets are in `debug-output/ts-p3-before/`, `ts-p3-after/` and `ts-p4-after/` (the Reroute on `:reroutes`). All three after-sheets are byte-identical (`cmp`) to the before-sheets.

## Deviations and why

- **Audience, `subs/vibes_test` `audience-indicators-follow-routing-edits-test` "definition":**
  - Its expected values were kept by editing the scanner's membership of the group instead of the group's definition: the same `[false true false]` and `[nil :crowd nil]`.
  - A new case pins what steps do on an undefined group: an audience cue on all three states.
  - The old values came from the pattern's lane, which dropped a ref the rig doesn't know. A group that isn't defined still resolves to its members: `rig/known-ref?` is false, but `rig/resolve-ref` gives `[:aud]`. So steps onto it light the crowd, as a plain target does.
  - See Questions.
- **Audience tests rewritten:**
  - The balcony cue is now `:target-steps`, and P1's duplicate `audience-indicators-follow-target-steps-test` is folded into it.
  - "the pattern off" is now "no step lights the balcony".
  - Effects-cell audience cases moved onto Reroute cells (library, engine, events vibes, subs/vibes pick-fx).
  - `zone-stage-reach-answers-test`: the pattern rows became `steps-case-answers` (cue only), with the same `:cue?` values.
  - All expected booleans are kept.
- **Deleted without a port:**
  - the pattern lint rows (two places, gone group, dark place, unlearned key);
  - `lint-counts-a-pattern-on-hit-test` (cues in a pool aren't "effects only");
  - `applied_controls_test` `pattern-window-test` and `pad-bars-test`;
  - the locked numeric and keyframe tests of the pattern window, and `modulator-editor-test`'s "Style isn't a number". No Reroute param can hold a modulator, and the show lock refuses these edits only on zone-stage items.
  - the zone-reaction tests;
  - `effects-test/modulated-choice-picks-by-index-test`;
  - `modulator-param-control-test/choice-value-test`, with the control.
- **The modulatable-choice control** (`0aaedc10`) wasn't in the brief. It is "everything only it uses": no other effect has a modulatable `:choice`.
- **Event names:** `:reroute/add-to-cue`, `:reroute/remove-from-cue`, `:reroute/new-cell`. `:reroute/new-cell` takes no `:style`.
- **The STEP row shows for any cue with steps**, not only those that step on `:zone-step`, as the old row showed for any pattern.
- **`step-grid`'s `row-ref?`** excluded `:lane/lasers`, a token nothing makes now; it is `keyword?`.

## Left, and why (grep of src test dev resources docs README for zone-pattern, pattern-pad, :zone-patterns and zone patterns)

- `test/laser_show/perf/scorecard.edn:118`: the `:zone-params` comment's history ("with an Alternate zone pattern resolved beside it"), true of the number recorded.
- Tests that assert the P2 Pattern chip is absent (`#pattern-chip-cue`): `views.reroute-desc-test/footer-has-no-pattern-chip-test`, `ui-test.step-grid-test`, `timeline-editor-test` and `main-window-test`. They pin P2; delete them if they're noise.
- Outside the grep: `AGENTS.md`'s directory table said routing holds "maps and patterns"; the integration fixes below changed it.
- `zone_remap.clj` keeps its name: it is the zone stage, which Reroute runs.

## Questions for the owner

1. **Audience on an undefined group:** does the new "definition" case in `audience-indicators-follow-routing-edits-test` stand? Steps or a Reroute onto a group the show doesn't define, whose members include a crowd laser, count as audience on every state. They light it, as a plain target does.

## Integration fixes (from review-runtime, review-events-ui and review-quality)

- **Bounded reads:** `target-steps/rate` and `offset` read with `cue-timing/finite-in` to −8..8 and −64..64, the bounds `settings` declares, so a saved `1e300` or `1e19` never throws in `step-index`. Pinned by `target-steps-test`, `open-sweep-test` (its target-steps case now also fails on a cue the render darkened, `[:render cell]`) and `offline-render-test`.
- **One reader of steps:** `targets/cue-steps` (the cue's `:target-steps` when it is a map, else nil), used by the frame service, `static-fallback`, `cue-refs`, recording's `stage-effect-on?`, `reactions/listens-to`, `refs`, the subs and the step-grid handlers. A `:target-steps` that isn't a map is no steps anywhere: the cue plays its `:target`.
- `step-grid/rows` is `targets/steps-rows`: a saved `:rows 7` doesn't throw.
- **New Show from Cue** gives a cue with steps no column target beside them (invariant 1).
- **UI tests:** the ⇄ test and the Rate "text that sets nothing" check flush the events before their bare `is`. With `open-steps!`'s `.consume` deleted, the ⇄ test now fails.
- The ⇄ consumes only the left click it acts on (`step-grid-desc-test/the-steps-badge-takes-only-its-left-click-test`).
- **`lit-set`** reads no `:width`, `:path` or `:seed`. Chase is one place on a loop, Ping-pong one place bouncing, Random seed 0. `fill`'s steps for every style are byte-identical before and after (a probe over 0 to 6 rows and 1, 5, 8, 17 and 64 steps). The two tests that pinned a width are gone (`lit-set-test`'s and `step-grid-test/from-style-test`'s two-wide Chase).
- **Docstrings:**
  - `resolve-item`: a rest's target is nil.
  - `add-row` and `replace-row`: what they refuse.
  - `step-t` and `step`, plus § 7's row and the test's message: a press count is the show clock's running count of that source, not the presses since the cue started. Review-runtime #2, the wording option; the owner can still ask for a count from the cue's start.
  - `AGENTS.md`'s routing row.
  - `as-built-p2.md`'s `:places` scope.
- **One title:** `views.dialogs.common/cue-window-title [what cue-key cue-name]` serves the Steps and Reroute windows, as master's one fn did. `views.dialogs.reroute-editor-test` held only the two copies' tests, so it moved into `common-test` and was deleted.
- **Not done (not in this brief):**
  - the `target-at` cache's 16-cue thrash;
  - moving `pad_timing` to `timeline/`;
  - the scorecard comment;
  - the zone-stage seam;
  - `beat-lines`' raw reads;
  - the CSS rule and history-label nits.
