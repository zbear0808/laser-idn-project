# cljfx practice review: overview

**Status:** Review (2026-12-14)   **Last verified against:** 4e9fd7bd
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-14-ui-consolidation-review/00-overview.md` (on `ui-consolidation-review/review`: L-9, Y-7, Y-8, Y-13, T-4, P-6)

**Deleted once finished (2026-12-24):** `brief.md`. Read one with `git show 3feab830:plans/2026-12-14-cljfx-review/<file>`.

## Start here

- **The ask.** Does the UI code match what cljfx expects? Are subscriptions used properly, and is there state in the UI that doesn't need to be there?
- **The method.** Five independent read-only reviewers, one per lens and half (brief: `brief.md`):
  - cljfx idioms: `01` and `02`;
  - subscriptions: `03`;
  - state in the UI: `04` and `05`.
- **The verdict.** The UI broadly does what cljfx expects:
  - All 378 view reads go through the component's own context.
  - No sub reads an atom or the clock.
  - Native listeners are installed once and read their target from `:user-data`.
  - `ext-state` is used correctly.
  - The renderer is wired correctly.
  - No view-side atom holds app data.
- **No High findings.** What's left is render cost (views given more than they show), a few duplicated sources of truth, and dead state.
- **Agreement between reviewers.** Two reviewers found the combo-box finding (A1-1 = A2-1) independently, each confirming it with its own probe. Three found the list drag's hand-edited classes (A1-2 = C1-2, also the consolidation review's L-9).

## 1. Reports

| # | Lens | File | Findings | Top items |
|---|---|---|---:|---|
| 01 | Idioms, half 1 | `01-idioms-half1.md` | 9 | A1-1 combo button cells (*Ran*), A1-2 list drag classes, A1-3 fn props into fn components, A1-4 dead `ext-set-env` |
| 02 | Idioms, half 2 | `02-idioms-half2.md` | 10 | A2-1 = A1-1 (*Ran*), A2-2 timeline toolbar/header never memo-hit, A2-4 hand-made zone popup, A2-5 toggles send the drawn value, A2-9 keyframe playhead never draws |
| 03 | Subscriptions | `03-subscriptions.md` | 11 | B-3 chain editors pass the whole dialog map (*Ran*), B-1 `cell-display-data` carries the whole chain (*Ran*), B-5 O(rows×shows) timecode problem, B-2 (*Ran*), B-6 |
| 04 | State, half 1 | `04-state-half1.md` | 5 | C1-1 ILDA export dialog shows a stale copy, C1-2 list drag's second source of truth, C1-4 dialogs reopen with the last opening's fields, C1-3 dead state |
| 05 | State, half 2 | `05-state-half2.md` | 10 | C2-1 keyframe selection is saved in the show file, C2-2 dead `[:ui]` keys, C2-3/C2-4 detail-panel resize, C2-6/C2-7 not cleared on New/Open, C2-8 gradient cache ignores width |

## 2. Themes

| Theme | Findings | One fix |
|---|---|---|
| **Combos replace their button cell on every state change.** The opts carry the context; about 20 sites, including the always-visible Trigger combo | A1-1, A2-1 | In `text/cells`: drop `:button-cell`, or give text-only cells a cached `:converter`, and make the describe fns top-level. Check prompt text with a headless test |
| **Fn components given fresh fns or whole maps**, so their memo never hits | A1-3 (~50 `commit-field`/`applied-control` sites), A2-2 (timeline toolbar and header), B-3 (dialog map), B-1 / B-2 / B-10 (whole chains and effects), B-9 (whole show) | Pass data: event templates, the few keys a child shows, and subs that return only strings |
| **Values drawn at render time sent as events** | A2-5 (Scale's Uniform, header mute/collapse/takes), A1-7 = P-6 (fixed in `ui-bugs`) | `applied-control` for check boxes; `:toggle?` ops that the handler resolves against current state |
| **The list drag has two sources of truth** | A1-2, C1-2, consolidation L-9 | Declarative `:on-drag-*` props over `[:list-ui]`, as the rig strip does. Needs a live drag check on macOS and Windows |
| **Copied or stale state** | C1-1 (ILDA lasers and title), C1-4 (dialog reopen merges), C2-1 (keyframe selection saved as show content), C2-4 (`:detail-h` overrides the preference) | Derive with subs. Reset dialogs on open. Move the selection to `[:ui]` and delete its history workarounds |
| **Dead state and props** | C1-3, C2-2 (`[:ui :drag]`, `:preview`, `:components`), A1-4 (`::layout-config`), A2-9 (`:current-phase`, `:color-fn`), C2-10 | Delete them (S) |
| **Hand-made UI where cljfx has a control** | A2-4 (zone popup as a shifted v-box, closes only on mouse exit), A1-5 (fullscreen and focus listeners in `runLater`), A2-8 (`.setStyle` cursor, children found by index) | `:menu-button` with `target-control/menu-items`; stage props |
| **Docs name the wrong renderer API** | C2-9, A2-10 | Fix `docs/CLJFX_STATE_MANAGEMENT.md` and `CLJFX_DEV_TOOLS.md`, which describe `create-app` (`app.clj` uses `create-renderer`) |

## 3. Ranked work

- **Phase 1, quick (S):**
  - The combo cell fix (A1-1).
  - Dead state and props (C1-3, C2-2, A1-4, A2-9, C2-10).
  - Dialog reset on open (C1-4, after Q-C1a).
  - The ILDA export subs (C1-1).
  - `cell-display-data` without `:cue-chain` (B-1).
  - `:ui-modes` instead of the dialog map (B-3).
  - The gradient cache width (C2-8).
  - Clearing on New/Open (C2-7).
  - The docs (C2-9).
- **Phase 2, render cost (M):**
  - The timeline toolbar and header take stable fns and narrow props (A2-2, then re-measure A2-3).
  - Data props for `commit-field` and `applied-control` (A1-3).
  - The rest of the narrow subs (B-2, B-5, B-6, B-10).
  - Toggle ops (A2-5).
  - Claims of render cost need a probe or a profile by the one agent running alone (AGENTS.md § Speed claims). B-5 and B-7 are *unverified*.
- **Phase 3, structure (M):**
  - The list drag goes declarative (A1-2 / C1-2 / L-9), with a live drag check.
  - The zone popup becomes a menu button (A2-4).
  - Keyframe selection moves to `[:ui]` (C2-1, after the owner's answer).
  - The detail-panel resize (C2-3 / C2-4).

## 4. Owner questions

- **C2-1:** Should a keyframe's selection be saved with the show? ★ No: move it to `[:ui]` and delete the history code that hides it from undo and dirty checks.
- **Q-C1a:** Should the Controls window's Follow/Momentary choice carry over from the last cell? ★ No: start at Follow each time.
- **Q-C1b:** Should the dialog header's name edit be local view state, done with the shared rename field? ★ Yes.
- **A2-9:** The keyframe timeline's playhead never draws. ★ Feed it the live phase, or delete it if you don't want it.
- **A2-4:** Is a standard drop-down OK for the preview's zone selector? ★ Yes.
- **B-7:** Should the Vibes tab's error badge stay live on every tab? ★ Keep it, narrow what the lint reads, and profile it first.
- **A1 Q1 / Q2:** Can the Show Lock refuse a trigger-mode change? If so, the trigger combos go through `applied-control`. Should fullscreen become a stage prop? ★ Yes to both.

Reply all ★, or name the ids you'd change.
