# Status you can trust: as built, P1 (the band) and P2 (the problems list)

Branch `kept-plans/status`, base `kept-plans/integration` at `87db7cc6f`. The integrator lands it. Every ★ was answered on 2026-12-13.

## Commits

| Commit | What |
|---|---|
| `58ad3daca` | P1: the band on every tab |
| `9a2b671bc` | P2: the problems list. It also fixes a P1 bug, so don't land P1 without it: the band threw, and blanked the window, on a scan result with no `:timeout-ms` |

## P1: what it does

- `status/band.clj` (pure) decides one state from plain data; `subs/status.clj` (NEW, one namespace per domain as `subs/` is now) gathers it; `views/components/status_band.clj` draws it between the toolbar and the tabs, 28 px, and 34 px with 18 px words on Perform.
- It took over the toolbar's dot, count and Projectors… link (same ids), the LOW FPS chip and Perform's NO OUTPUT banner. `connection-status`'s errors are in words.
- State colours are `theme/band-colors`. SHOW LOCK is violet.

**What changed from §7.1, to match today's E-STOP, BLACKOUT and Stop:** E-STOP is a state of its own and comes first, in BLACKOUT's colour (red is for failures only). Stop's word is STOPPED, not OUTPUT OFF. The three take their words from `subs/dark-status`, so `dark-today` wasn't needed. §7.1 is corrected in place.

Other deviations:
1. A failure goes before a warning in the band's text, even when the warning's laser is earlier in the rig.
2. No `problem-sources` vector: `live-problems` names its three sources.
3. A learn's fader is named as Perform names it ("Intensity"), and a show by its title.
4. LOW FPS's "−40% pts" isn't in the band; the laser's card has it.
5. An effects-only vibe press with Stream off no longer says NO OUTPUT: no cue plays. Perform's old banner did.

**Height.** `projectors-layout-test/setting-up-a-laser-needs-no-scrolling-test` stays green at 1200 × 800 with the band at 28 px, so Projectors has no smaller one. Screenshots of every tab at 1280 × 800 and 1200 × 800 before and after (`:ui-gallery`; `debug-output/before`, `after`, `p2`, not committed): everything sits 28 px lower (34 on Perform), and the gallery's list of cut-off text is the same. The gallery has three new scenes: `band-degraded`, `band-perform`, `menu-problems`.

## P2: what it does

- The band's button ("2 problems", "No problems · 1 note") opens the list: what is wrong now, then what failed, then notes. `[:ui :problems :stored]` holds the failures: at most 20, one per failure with a count, kept across New and Open, never saved or undone.
- Kept: Open, Save, a recovery copy that won't open, what a start couldn't read, the settings file, a scan's failure and its warnings, OSC, MIDI connect, Carabiner by hand, an add-on refused at start, an install. A success removes Open's, Save's, the scan's, OSC's, MIDI's and Carabiner's.
- Live: a failing, warning or slow laser; the rig file not written; Check rig's rows.

Already built before this lane, so `state/persistent.clj` and `state/rig_store.clj` are unchanged: Open and Save give their reasons (`open-project`, `write-project!`, `u/file-error-text`), and `persistent-test` and `menu-file-handlers-test` pin them. No saved format changed.

Deviations:
1. The sentences are today's notices ("Could not open friday.zip: it isn't there"), not §7.3's new wordings. Only OSC ("another program is using it. Pick another port in Settings") and MIDI (": <reason>") say more.
2. Two kinds the plan didn't list, because they are failures too: the settings file and the recovery copy.
3. OSC and MIDI have one row each, not one per port or name, so starting OSC on another port clears it.
4. Check rig's rows only offer Open card. Their own fixes stay on Projectors: some let light reach more.
5. An add-on refused at start isn't also flashed as a notice. The start's row has no button, because its text can be about the rig, the settings or the last show.
6. Clicking anywhere in the list closes it, ✕ included.

Added by the integrator: a pulled MIDI input (`:pulled-devices`) and a failed CDJ network are live rows, and turn the band amber. The app detected both already; no polling was added.

## Tests

- Red first: P1 `views.toolbar-test/toolbar-follows-published-start-progress-test`; P2 `events.problems-test` (didn't compile), three `menu-file-handlers-test` tests that pinned "only the notice changed" (now also the list), `ui-test.app-lifecycle-test/a-second-start-stops-the-first-app-test` (the P1 bug). The other new tests were written beside their code and not run red.
- Green, mac-arm. Unit: 577 tests over the touched namespaces, five failures in `menu-file-handlers-test`, then green once updated. UI: 254 tests over 24 namespaces, one failure (the P1 bug), then green in `app-lifecycle`, `status-band` and `rig-strip` after the fix; the other 21 weren't run again after it. kondo clean on `src test scripts` and `dev`.
- New: `status.band-test` (the table, and 768 input combinations), `status.problems-test` (no row's event can start light), `subs.status-test`, `events.problems-test`, `ui-test.status-band-test`, `ui-test.problems-test`.
- Not run: the whole unit and UI suites, Linux and Windows, the reflection check (no type-hinted directory was touched).

## What's left

P4 (the laser strip) and P5 (input devices and sync).
