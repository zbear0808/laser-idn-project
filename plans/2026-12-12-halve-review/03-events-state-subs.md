# Halve review 03: events, state, subs

**Status:** Review (2026-12-12)   **Last verified against:** 5ef3d8be
**Depends on:** none   **Supersedes:** none   **Related findings:** consolidation-review 02 (`plans/2026-12-07-consolidation-review/02-events-state.md`), shrink-review 03 (`git show cd9ee11f:plans/2026-12-09-shrink-review/03-architecture-ui-events.md`), `plans/2026-12-11-shrink-followups.md`; feature cuts: halve-review 01

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `.clj-kondo/`.

## Start here

- **Scope:** `events/**`, `state/**`, `common/**`, `subs.clj`, `app.clj`, `dev_config.clj`, src side.
- **Lines today** (non-blank, `git ls-files … | xargs cat | grep -cv '^\s*$'`, *Ran*): events 9,974 · state 3,265 · common 377 · subs.clj 2,213 · app.clj 363 · dev_config.clj 36 = **16,228**. Half is **≤ 8,114**, a cut of **≥ 8,114**.
- **The honest answer.** Tidying (K1 + K2 without policy changes) finds about **~1,000 src lines (6 %)**. The area is not copy-heavy: the earlier two reviews took most of that out, and what stays is real logic (pipeline middlewares, undo, file formats, view models in subs). Two things are big:
  1. **Docstrings are 22 % of the slice** (3,648 lines in 656 docstrings; *Ran* `/tmp/doc2.py`, which counts each `(ns|defn|def…) name "…"` string's lines). Capping them (Q03-1) saves **1,926** (3/5-line cap) or **2,990** (one line). Across all of `src/` they are 13,933 lines; the cap saves 7,258, one line 11,344. That is the largest same-behaviour lever in the repo.
  2. **Feature cuts** (K4, halve-review 01 decides them): this slice's share of each subsystem is given in § 2.4 so 01 can add it up. Reaching half needs Q03-1 (b) **plus** about 4,100 lines of K4, for example vibe mode + performance recording + step grid + rekordbox + DJ Link + timecode chase + the rig report + ILDA + add-ons (≈ 3,100) and keyframe modulators + zone patterns (≈ 560).
- **Total by kind (src / test):**

  | Kind | Src (this slice) | Test (whole repo, where it follows) | Notes |
  |---|---|---|---|
  | K1 delete | ~75 | ~60 | § 2.1 |
  | K2 same behaviour | ~910 (no policy) + **1,926 or 2,990** (Q03-1) | ~80 | § 2.2 |
  | K3 fewer tests | ~0 src | (slice 06) | § 2.3: nothing in the tests forces much src shape here |
  | K4 feature cuts | up to ~5,000 (all of § 2.4) | up to ~19,000 | owner; 01's list |

- **Next is** the owner's answers to § 5, then § 3's Quick wins (no answer needed).

## 1. Status of the earlier reviews' items at HEAD (not re-found; *Ran* rg)

| Item | Then | Now |
|---|---|---|
| C02 F1 `Parameters:` blocks | ~100 | **done** (one left, `subs.clj`) |
| C02 F2 `effect_params.clj` behind `chain/params.clj` | ~100 | **open**: `events/handlers/effect_params.clj` (102 lines) still wrapped by `chain/params.clj:24-60` |
| C02 F3 zip reader options | ~55 | done |
| C02 F4 keyframe setters | ~45 | done (`keyframe.clj:132` `handle-update-setting` left) |
| C02 F5 one-line extractors | ~50 | mostly done; `extractors.clj:71` `projectors`, `:77` `projectors-items`, `:83` `streaming-data` have no caller (callgraph `none`) |
| C02 F6 dead subs | ~40 | done (callgraph lists none in `subs.clj`) |
| C02 F7 pattern/zone-map pad copies | ~35 | gone with the zone-map pads (no `zone_maps.clj` handler) |
| C02 F8 "who uses this ref" ×5 | ~30 | **open**: `zone_groups.clj:175-177`, `:213-215`; `projector.clj:412-414`, `:446-448`; `rig.clj:242-244` |
| C02 F9 `list.clj` three resolvers | ~15–60 | done (`list.clj:20-22`) |
| C02 F10 unread `defstate` keys | ~20 | done |
| C02 F11 atomic writes ×3 | ~20 | **open**: `persistent.clj:486` still `ATOMIC_MOVE` only; `ilda_files.clj:66` a third copy; `rig_store.clj:132` `move-into-place!` |
| C02 F12 chase stop/follow ×2 | ~15 | **open**: `grid.clj:38-52`, `shows.clj:45-59` |
| C02 F13 `pop-undo`/`pop-redo` mirror | ~15 | **open**: `state/history.clj:576`, `:595` |
| C02 F14 `event-show` ×2 | ~4 | **open**: `recording.clj:46`, `timeline.clj:71` (`chosen-target` done, `helpers.clj:54`) |
| C02 F15 `release-devices!` tries | ~6 | open: `app.clj:267-275` |
| S03 A3 `files.clj` into `menu.clj` | ~20 | done |
| S02 F1 Edit Copy/Paste table | ~30 | done (`menu.clj:367-369`) |
| S Q3 document shape as one table | ~25 | done (`domains/document-paths`, read at `persistent.clj:55`, `rig_file.clj:18`) |

Open total: **~185 src**, all Low risk, in § 3 Quick wins.

## 2. Findings

### 2.1 K1: delete what nothing needs (~75 src / ~60 test)

- **F1. Dead and test-only vars** (*Ran* `clj -M:callgraph dead`): `extractors.clj:71,77,83` (none, ~10); `state/history.clj:472` `undo-label` and `:477` `redo-label` (test-only: subs re-derive them, ~10; their tests point at the subs); `events/handlers/history.clj:87` `handle-keep-gesture-open` (internal: make private, 0). Keep `events/core.clj:494` `set-folder-opener!` (a test seam for a desktop call) and `persistent.clj:400-403` (dev). `subscription_cache.clj:23` `put` is a false positive (called from the `deftype`). Low. ~25 src / ~20 test.
- **F2. The dev-mode lost-update check is covered by the write guard** (*Read*): `events/core.clj:183-216` (`changed-paths`, `check-lost-update!`, `wrap-lost-update-check`), its use at `:218-228`, `:771`, `:789`, and the docstrings that describe it (`core.clj:63-71`, `state/core.clj:161`, `rig_autosave.clj:17`). Every app-state write now runs on the one event thread (`core.clj:1024-1048`), and any other thread's write is refused (`state/core.clj:118-138`, installed at `app.clj:227`, `:398`): strict, so it throws, in dev mode and test mode, the only modes where the check runs (`core.clj:209`). The in-turn writers (`:output/write-status`, `:dev/swap-state`, `effect-failed!`'s notice) run after `:state` in the same turn. So the snapshot can't go stale under an app. Without an app everything is synchronous. Delete it and `core_test`'s detector cases (`test/laser_show/events/core_test.clj:4` names them). Med (a diagnostic, no behaviour). ~50 src / ~40 test.

### 2.2 K2: same behaviour, less code

- **F3. Docstrings (owner: Q03-1).** 656 docstrings, 3,648 lines, 22 % of the slice. Largest: `subs.clj` 662 (175 docstrings), `events/core.clj` 303 (the ns docstring `:1-94` and `effects`' `:838-934` are ~190 of it), `state/domains.clj` 201 + `:doc` field strings, `persistent.clj` 142, `state/core.clj` 138, `state/history.clj` 128, `events/helpers.clj` 105, `safety_guard.clj` 100 (safety stage: its docstrings too need the owner's yes). Many restate the body or narrate plan history (`persistent.clj:38-42` cites Q-ZR-1; `timeline.clj:752-774` is 23 lines over a 30-line fn). A cap of 3 lines (5 for a namespace) saves 1,926; one line saves 2,990. Enforced by a new check in `laser-show.comments-test` (NEW assertion). Zero behaviour; risk is lost knowledge, so the long ones that state an invariant move into `docs/` or a test name. *Ran* `/tmp/doc3.py`.
- **F4. Event routing as a registry** (owner: Q03-2). Each of the 31 handler namespaces ends in a `handle` fn whose `case` maps event keys to private fns (354 arms; `handle` fns total 685 lines, e.g. `projector.clj:588-630`, `timeline.clj:805-882`), and `events/handlers.clj:35-94` routes by the keyword's namespace. A `defhandler` NEW macro (`(defhandler :grid/clear-cell [event] …)`, registering into one map that `handle-event` looks up) removes the arms, the `handle` fns and the router: about **−640, net ~−500** after the per-namespace wrappers (`timeline.clj`'s `handle-show-event` and `unless-chasing`, `projector.clj:618`'s multi-key arm) take an option each. kondo: a hook in `.clj-kondo/hooks/` rewriting it to `(defn <munged-key> [event] …)` (lint-as can't, the name is a keyword). Tests that call `x/handle` directly switch to `handlers/handle-event` (~80 test lines touched, ~0 saved). Med. Alternative in § 4.
- **F5. Path-only subs as one line each.** 36 subs in `subs.clj` (159 lines, *Ran* a body match) are `(defn x [context] (fx/sub-val context get-in [path]))` or `ex/x`, e.g. `subs.clj:58-76`. A private `(defn- path-sub [path] (fn [context] (fx/sub-val context get-in path)))` and `(def bpm (path-sub [:timing :bpm]))` keeps one var per sub (same granularity, stable fn identity for cljfx's cache), no macro. ~−120. Low. Check that no view calls them with extra args.
- **F6. Undo labels:** `events/handlers/history.clj:194-299` lists 102 labels; 17 are "Edit Step Grid" (`:step-grid/*`) and 12 equal the title-cased event name. `format-event-description` (`:301-307`) title-cases words and takes a per-domain default. ~−28. Low (`history-labels-name-real-events-test` stays).
- **F7. Async effects as rows.** 11 effects in `events/core.clj:296-470` are an `async/submit!` map with `:task :on :work :done :failed :level :message` (`effect-save-state-debug :296`, `effect-read-recent :306`, `effect-rig-flush :337`, the clipboard pair `:360-379`, `effect-addons-install :431`, …). Defaulting `:failed nil`, `:level :warn` and deriving `:task` from the effect key in `async/submit!` (`events/effects/async.clj:61`) saves ~−50. Low.
- **F8. The project zip's three EDN members:** `persistent.clj:49-53` splits the show into `project-metadata.edn`, `hardware.edn` and `content.edn`, so every row of `domains/document-paths` carries a `:file` and `checked-project-files` (`:111-146`) checks each member. No old file must load (AGENTS.md § No Users Yet): one `show.edn` member plus `ilda/` drops the column, the per-member loop and `zip-filenames`. ~−30 src, ~−20 test. Tier 2 (saved files): needs a round-trip pin first.
- **F9. The open items of § 1:** ~−185.

K2 total without Q03-1: **~910 src** (F4 500 + F5 120 + F6 28 + F7 50 + F8 30 + F9 185), ~80 test.

### 2.3 K3: tests that force src shape

Little here. The app-instance machinery (`events/core.clj:142-170`, `:989-1015`, epochs in `state/core.clj:140-199`) exists so tests and dev reloads can start and stop apps in one JVM; it also guards a real stop on stage, so keep it. `strict-events?` (`core.clj:251`) is two branches. `new-learn-id` (`core.clj:707`) is a stub point. Nothing to cut; slice 06 owns the test side.

### 2.4 K4: this slice's share of each subsystem (for halve-review 01)

Counted by file (non-blank) plus `subs.clj` fns matched by name (*Ran* an awk table of each sub's lines), `domains.clj` `defstate` blocks, and `events/core.clj` effects. Test lines are the repo's test files named for the feature (*Ran* `git ls-files test | grep`), an upper bound.

| Subsystem | Files here | Src here | Test (named files) |
|---|---|---|---|
| Vibe mode | `handlers/vibes.clj` 190; 61 subs ~508 (mostly `subs.clj:1756-2310`); `domains` `vibe-runtime` 31; `persistent.clj:165-173` | ~740 | ~4,950 |
| Rig file (rig saved apart from the show) | `rig_file.clj` 383, `rig_store.clj` 290, `rig_load.clj` 27, `handlers/rig.clj` 260, `rig_autosave.clj` 55, `domains` rig-file/rig/rig-ui 43, `core.clj:316-345`, `persistent.clj:280-320` | ~1,270 | ~1,900 |
| …or only the rig report (reconcile a show's lasers with this rig) | `rig_file.clj:146-395` ~210, `rig.clj:121-236` (`:set-up-from-show`…`:use-show-setup`) ~100, group copy ~40, persistent ~30 | ~390 | ~600 |
| Performance recording | `handlers/recording.clj` 171, subs ~40, `domains` `recording` 23 | ~235 | ~3,100 |
| Step grid | `handlers/step_grid.clj` 313, subs 46, labels 17, clipboard ~10 | ~390 | ~1,650 |
| Rekordbox import | `handlers/rekordbox_import.clj` 216, subs ~100, `core.clj:621` | ~330 | ~1,650 |
| DJ Link | `handlers/djlink.clj` 162, subs ~120, `timeline.clj` rematch | ~290 | ~840 |
| Timecode chase (LTC/MTC) | `handlers/timecode.clj` 115, subs ~57, `timeline.clj:658-691` `reconcile-chase-sources`, F12's chase toggles ~30, `domains` chase keys ~10 | ~350 | ~520 |
| ILDA import/export | `handlers/ilda.clj` 146, `state/ilda_files.clj` 132, `core.clj:634-657`, subs 13 | ~315 | ~960 |
| Zone patterns / pattern pads | `handlers/zone_patterns.clj` 131, subs ~67, `domains` 10 | ~210 | ~1,270 |
| Keyframe modulators | `handlers/keyframe.clj` 347 | ~350 | ~910 |
| Add-ons | `handlers/addons.clj` 67, `core.clj:431-450`, subs 33 | ~120 | ~950 |
| Undo, simplified (Q03-3) | `state/history.clj` 546 + `handlers/history.clj` 448: live-item grafting `state/history.clj:209-338` ~110, gestures and transactions `:482-575` and `handlers/history.clj:35-97`, `:309-392` ~200 | ~300 *unverified* | ~600 |
| Show lock (safety per planning guide; Q03-4) | `events/show_lock.clj` 150 | ~150 | ~900 |

## 3. Proposed work

**Quick wins (S, Low risk, no answer needed)**
1. F1 dead vars (~25 src / ~20 test). Tests: `laser-show.state.history-test`, `laser-show.subs-test`.
2. F9: C02 F2 (`effect_params` into `chain/params`), F8 (`refs/users`), F12, F13, F14, F15 (~185). Tests: `cue-chain-handlers-test`, `chain-params-handlers-test`, `projector-handlers-test`, `rig-handlers-test`, `zone-groups-handlers-test`, `grid-handlers-test`, `shows-handlers-test`, `history-test`, `history-walk-test` (default seed).
3. F5 path subs (~120). Tests: `laser-show.subs-test`, a UI smoke namespace.
4. F6 undo labels (~28), F7 async rows (~50). Tests: `history-handlers-test`, `core-test`.
5. F2 lost-update check (~50 src / ~40 test). Test: `core-test`.

**Medium (after the owner)**
6. Q03-1 docstrings: one commit per directory, `laser-show.comments-test` gains the cap.
7. Q03-2 `defhandler` registry, with its kondo hook; one namespace per commit, `handlers.clj` last.
8. F8 one-member show file, tier 2: a round-trip pin (`persistent-test`) before it.

**Larger**
9. The K4 rows 01 and the owner choose, each taking its tests, subs and `domains` keys with it.

## 4. Order, dependencies, alternatives

- F4 before F6 if the labels move into `defhandler` (`:undo "…"`), and before Q03-1 in `events/` (fewer docstrings to cap).
- F9's `refs/users` lands in `routing/refs.clj` (slice 04's file).
- F2 changes `core_test` (slice 06). K4 rows remove views (02), domain code (04), devices (05) and tests (06/07).
- **Alternatives considered:** F4 without a macro: each namespace exports a `handlers` map (as `timeline.clj:805` does) and `handle-event` merges them; it keeps one line per event and saves only the `handle` fns and the router (~−250). Coarser subs: rejected (brief). A schema library for `checked-project-files`: not in `deps.edn`, and spec saves ~30 at best.
- Rule 12: refactor in place throughout. The safety stage (`safety_guard.clj`) is not touched except by Q03-1's docstrings with the owner's yes.

## 5. Questions for the owner

- **Q03-1. How long may a docstring be?** About a fifth of the app's source is docstrings (13,933 lines in `src/`, 3,648 here), many telling a fn's history or repeating its body. (a) Cap at 3 lines (5 for a namespace), invariants that need more go to `docs/` or a test name: −1,926 here, −7,258 in `src/`. (b) ★ One line each, with the same escape: −2,990 here, −11,344 in `src/`; it is the one same-behaviour cut big enough to matter for halving. (c) Keep. Blocks § 3 item 6; the safety stage's docstrings need your yes either way.
- **Q03-2. Handlers written as `(defhandler :grid/clear-cell …)`** instead of a private fn plus a line in its namespace's `case` plus the router. (a) ★ The macro and a kondo hook: ~−500, every handler file touched once. (b) Per-namespace maps, no macro: ~−250. (c) Keep. Blocks § 3 item 7.
- **Q03-3. Undo's extras.** Undo today keeps a switched-on effect or a live keyframe selection as they are now (grafting), and joins a drag or a held press into one step (gestures, transactions). (a) ★ Keep both: they stop an undo from changing what is on the lasers mid-show. (b) Drop the grafting (undo puts live state back too): ~−110. (c) Drop both, one step per event: ~−300, a drag becomes many steps. *Unverified* counts.
- **Q03-4. The show lock** refuses edits during a show (planning guide: safety). (a) ★ Keep. (b) Delete: −150 src, ~−900 test, and nothing stops a stray edit mid-show.
- **Q03-5. The rig file's report.** Opening a show made on another rig shows a report and offers to import its lasers, adopt its groups or re-pin references. (a) ★ Keep the rig file, drop the report and its actions (−390 src, −600 test): the rig always wins and a show's unknown lasers draw nothing, as now when you dismiss it; no light moves. (b) Save the rig inside each show (−1,270 src, −1,900 test): safety zones would travel with a show, so it needs a safety review. (c) Keep it all.

Reply all ★, or name the ids you'd change.

## Verification (2026-12-12)

- Q03-1 docstrings: **overstated** 8–15 % (blank lines inside docstrings were counted): src 12,921 non-blank; 5/3 cap −6,312, one line −10,364; this slice −1,698 / −2,750 (`verify-a.md`). One line conflicts with AGENTS.md's `or`-chain rule.
- Item 5 lost-update check: confirmed it can't fire in a running app; without one (dev REPL, unit tests) it is the only race report. Net −35 (`verify-b.md` 6).
