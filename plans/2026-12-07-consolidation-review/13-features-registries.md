# Feature hunt: registries, resources and docs

**Status:** Review (2026-12-08)   **Read at:** `950c4b1b` (master `ac381033` + this review's plans)   **Lens:** effects, modulators, generators, zone patterns, drivers and the add-on API; `resources/`; dev tools; what README, QUICKSTART, `docs/` and the UX review say the app does.

Paths are under `src/laser_show/` unless they start with `test/`, `plans/`, `docs/`, `resources/` or `dev/`.

## Summary

The registries are clean. Every effect but the hidden Zone Selector is in a bank tab (`subs.clj:539-551`, `views/components/effect_bank.clj:19-28`). Every modulator but `:internal` is in the picker (`modulator_param_control.clj:70-72`). All 8 generator presets have a tab (`preset_bank.clj:11-15`). Every zone-pattern parameter type has a control (`parameter_controls.clj:557-566`; From is `param-ref` at `:423`). There is **no half-built preset bank**. `resources/effect-presets/`, `:ui :selected-preset` and `:preset/apply` are three unrelated leftovers, and the one-click reaction templates shipped in their place. Two things need finishing, and neither is a deletion target:
- the driver capability `:max-points-per-frame`, which add-ons declare and nothing reads;
- Help ▸ Save State Debug…, which ships in every build and which § D3 would break.

The owner's zip and save question is answered in `13-features-files.md` and `13-features-events-subs.md`, and I agree with both (§ 4).

## 1. Candidates

| # | Candidate | Verdict | Evidence | Effort |
|---|---|---|---|---|
| 1 | `resources/effect-presets/` (8 EDN + README, test `effect_presets_test.clj`) | **superseded** | No loader ever (`699874b5` added it, 2026-01-17; README `:107-110`). The one-click templates replaced it: `vibes/reactions.clj:45` `templates`, offered on an empty effect cell (`grid_cell.clj:350-358`, `:effects/new-reaction`) and on the Vibes tab (`tabs/vibes.clj:158`), since `6715fb49`. They include Strobe, Swell, Punch, Step colour and Scatter. Effect copy/paste covers reuse (`state/clipboard.clj`). The time-driven ones (rainbow, oscillators) fit default-show Phase 3's "a few effect cells (strobe, hue shift, a slow rotate)" (`plans/2026-12-04-default-project.md@94b9a40d:197`). BL-19 / 00 Q4 are still open. *Read, Ran* `git log`, `rg` | delete, S |
| 2 | `[:ui :selected-preset]` (`state/domains.clj:174`) | **dead** | Its writer went in `23ebba39` ("dead code"); nothing reads it (*Ran* rg). It belonged to the old cue preset selection, not to effect presets | 02 F10, S |
| 3 | Trigger action `:apply-preset` → `:preset/apply` (`events/handlers/triggers.clj:119-120`) | **dead** | Never had a handler (`git log -S` shows only `23fc7cc9` and two docs commits). No view makes it. Improvement-review decision 17 drops it with a notice. Same as `13-features-plans.md` #5 | owned there |
| 4 | Driver capability `:max-points-per-frame` (`idn/driver.clj:193`, `output/lsps.clj:242`, `docs/OUTPUT_DRIVERS.md:49`, `:321`) | **finish** | Add-ons are told to declare it, and nothing in `src/` reads it (*Ran* rg). LSPS cuts its own frames (`lsps.clj:165`). Planned as improvement-review item 1.3 (`00-overview.md:125`, decision 4 answered, not built per § 10), with C-12 and `api/cut-frame` | M, Tier 2, safety stage |
| 5 | `state.core/save-state-debug!` | **finish** (live) | Help ▸ **Save State Debug…** is outside `when dev-mode?` (`title_bar.clj:209-213`), reached via `menu.clj:443-449` `(resolve …)`. UX ER-15 (`08-errors-recovery.md:195`, `:290`): it writes to a relative `debug-output/`, so it "seems to do nothing" in a packaged app. tech-debt/02 makes it the effect `:dev/save-state` (`02-pure-handlers.md:108`). No test covers the menu item (*Ran* rg `test/`) | S |
| 6 | The hidden Zone Selector's editor: `:zone-selector` renderer (`effect_param_ui.clj:101-102`), `zone-selector-visual-editor` (`custom_param_renderers.clj:385`) | **superseded** | Targets replaced it (zones Z4). Open and paste strip every selector, groups too (`state/migration.clj:172-182`), so no chain can hold one for the editor to show. The banks hide it (`effects/zone.clj:36`). `README.md:81` still lists "Zone Selector". `child_context_retention_test.clj:138-229`, `:363-369` uses it as a fixture | S–M (the test fixture moves to another renderer) |
| 7 | `hello/ping-device` and the planned **Test** button | **superseded by a rewrite** | Answered D-3 ★(b). Same as `13-features-plans.md` #6 | — |
| 8 | Input router's event log as a MIDI/OSC monitor (`input/router.clj:102-112`, `:169-197`) | **superseded** | Settings' **Identify MIDI/OSC input** (`views/components/identify_input.clj`, `0fe3f454`) shipped. controls-map p2's NEW `input.monitor` (`00-plan.md:89`) is the planned "last input" line, and it turns this log down (`:425`) | delete (D-6 ★), S |
| 9 | `modulation_diagnostics.clj` | **dead** | Nothing requires it, and its capture API is never written (`10-dead-animation-routing.md:28`) | tech-debt/05 P3 |
| 10 | Doc claims no UI reaches | **dead claims** | `OUTPUT_DRIVERS.md:47`: `:transport` is "used to group drivers in the UI", but no view or sub reads it (*Ran* rg). Keep the key: it is required by API 1 (`output/driver.clj:35`). `QUICKSTART.md:45`: **Scan Network**, but the button says "Scan" (`rig_strip.clj:98`). `preset_bank.clj:4` names an "Abstract" tab that doesn't exist. `README.md:81`: Zone Selector (#6). `README.md:124`, "There's no settings page", turns false when lane `gamepad-switch` lands | S (docs) |
| — | JFR spike capture (`profiling/jfr_profiler.clj:198-314`) | **keep (dev tool)** | A REPL tool. Q2 (a) promises "saving a recording the moment a spike happens" (`00-overview.md:108`), but that is `spike-auto-dump!`, which needs `start-recording!`, `!recording` and `dump-recording!` (`:301`, `:312`). 05 F1 option A deletes those and keeps only the alert (`05-output-tooling.md:38`). The two texts disagree | owner |
| — | `input/djlink_sim.clj` | **keep (dev tool)** | `README.md:181` sends users to the REPL simulator. No plan asks for a UI | — |

## 2. Finish

- **#4 Frame cut to `:max-points-per-frame` (item 1.3).** *On stage:* an add-on DAC that takes at most N points a frame gets frames cut to N, ending on dark copies of the last kept point (no streak to where the next frame starts). Today the app sends every point, and the driver truncates or fails. *UI:* none. *Options:*
  - ★ (a) Build 1.3 as the improvement review planned it: C-12, `frame-rules/cut-frame`, `api/cut-frame`. M, `Safety-reviewed:`.
  - (b) Drop the key from the docs and both drivers, and leave cutting to each driver.
- **#5 Save State Debug as a support dump.** *In the UI:* Help ▸ Save State Debug… writes under `~/LaserShowProjects` and shows a notice with the path or the error. Today it writes nowhere you can find in a packaged build, and says nothing. *Options:*
  - ★ (a) Do tech-debt/02's `:dev/save-state` effect, plus ER-15's folder and notice, plus one handler test. S.
  - (b) Show it in dev mode only, inside `when dev-mode?`.
  - (c) Delete the menu item and the fn together.

## 3. The deletion lanes must NOT delete yet

- `state.core/save-state-debug!` and `:help/save-state-debug`. 12 § D3 and `10-dead-state-subs.md:33` miss the Help-menu caller. Deleting either breaks a shipped menu item, and no test would catch it.
- The `:max-points-per-frame` keys in `idn/driver.clj:193`, `lsps.clj:242` and the docs, until #4 is answered. D1's `max-points-for-size` is a different var and may go.
- `jfr_profiler`'s `start-recording!`, `dump-recording!` and `!recording`, until Q2's text and 05 F1 option A agree on whether auto-dump stays.
- The `:transport` key and its validation (add-on API 1). Fix only the doc line.
- `effect_presets_test.clj`, only for as long as the folder stays. They go together.

## 4. The owner's zip and save question

The "zip importing code" is the non-strict branch of `load-from-zip` (`state/serialization.clj:198-221`). It was the old **Open**. `0c28982f` replaced it with the strict reader (`persistent.clj:433`), which refuses a partial show on purpose (docstring `:180-184`). So it is superseded, and there is no import to build a UI for. ILDA I2 builds on the strict side (`13-features-files.md:41`). The "save file code" is `save-state-debug!`. It is already reachable (#5), so the fix is to finish it, not to add a control.

## Rejected (looked at, nothing to do)

- Effect categories and scopes: all reachable. `:calibration` effects are in the projector chain menu (`tabs/projectors.clj:443-452`).
- Custom renderers: every `:renderer` id has a branch in `effect_param_ui.clj`.
- The preview's zone popup `:preview/open-zone-selector`: live (`preview.clj:349-424`, `preview_test`).
- The driver hooks `:ready?`, `:on-error`, `:discover`, `:describe` and `:status`: all read (`streaming_engine.clj`, `discovery.clj`, `output_runtime.clj`).
- Zone-pattern **From**: `param-ref` (`parameter_controls.clj:423-429`).
- Help ▸ Zone Routing Debug and IDN Stream Logging: both live (`routing/zone_effects` flag; `dev_config.clj:9`, read at `idn/driver.clj:142`). tech-debt/05 owns them.
- The trigger actions `:toggle-show`, `:start-timeline`, `:stop-timeline`, `:stop-all`, `:tap-tempo` and `:vibe-select`: found here too (no view makes them, *Ran* rg `:type :<x>`). `13-features-plans.md` #2–#4 owns them.

VERDICT: 2 finish, 4 superseded, 4 dead (+2 kept as dev tools)
