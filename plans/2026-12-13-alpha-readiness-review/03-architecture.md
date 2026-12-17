# 03 · Architecture to fix before outsiders depend on it

Reviewer: architecture lens (alpha-readiness). Base `origin/master` `ae55a75c`. Read-only; every finding is *Read* unless it says *Ran*.

## 1. Summary

**What limits the alpha, from here: the saved files have no format boundary.** A show zip, `rig.edn` and `recent.edn` are dumps of app-state paths (`state/domains.clj:467-482` `document-paths`), with no format marker and no "written by a newer build" path. The marker and that path were deleted two days ago (`0509bb12`, `7a1f115d`, legacy-removal P3/Q6). Under No Users Yet that was right. The day a stranger has a show, it means two things. First, any rename of a state key is a silent format break. Second, an older build opens a newer file, drops what it doesn't know, and on Save writes over it: lost work. In `rig.edn` that silence extends to the safety zone, because an absent `:safety` reads as the whole range. The add-on API also ships without a version marker, and it passes add-ons the internal frame type (persistent vectors), which frame-copying phase 6 wants to replace. Threading holds up with several projectors: one renderer thread, and each laser's frame is composed on its own engine thread. The god namespaces (`subs.clj` 2,260 lines, `timeline/recording.clj` 1,674, `timeline/model.clj` 1,544) are internal and can wait.

Count: **3 Alpha-blocker, 5 Alpha-should, 4 Later.**

## 2. Findings

### A1. The show, rig and recent files carry no format version, and nothing refuses a newer file. Alpha-blocker. *Read*
- **Where:** `state/persistent.clj:38-42` lists the zip members, none of them a version. `state/rig_store.clj:34-42` `parse` takes any map whose shape passes `rig_file.clj:362-370` `valid-rig-document?`. `state/recent_file.clj:37-55` likewise. The removed code is in `git show 0509bb12`: `rig-file/version`, `newer?`, the `:newer` status and its read-only load.
- **What goes wrong:** the loaders are strict about the top level (`checked-project-files` `persistent.clj:97-122`) and lax underneath.
  - A missing key takes its default (`domains.clj:484-491` `loaded-value`).
  - Some unknown keys are dropped: `[:timing]` and `[:grid]` save only `:keys` (`domains.clj:472-474`), and any top-level path outside `document-paths` is lost.
  - An unknown effect id renders as nothing (`animation/effects.clj:271` `when-let [effect-def …]`).
- **Why it matters:** alpha users will move between builds. Build N-1 opens a build-N show, shows it without its new parts, marks it clean, and the next Save (`write-project!` `persistent.clj:419-460`) writes the reduced show over the original. The work is lost and nobody is told.
- **Fix (S):** before the alpha, bring back exactly what `0509bb12` removed, for all three files:
  - a `:format n` key, plus `:written-by` holding `VERSION`, in `project-metadata.edn`, `rig.edn` and `recent.edn`;
  - files with a higher `n` open read-only, with a notice;
  - files with no `n` are refused.
- **Policy for AGENTS.md § No Users Yet, from the alpha on:** a format change raises `n` and keeps a one-step reader for `n-1`. That is the minimum migration story: one step, nothing older. This is an owner decision, because it reverses § No Users Yet for files.

### A2. A rig file with a renamed or missing zone key loads as "no zone": the whole range. Alpha-blocker (safety stage: report only). *Read*
- **Where:** `animation/safety.clj:63` treats `(nil? s)` as `default-safety`, which is `[-1 -1 1 1]` with nothing blocked (`:20-22`). `:66` does the same for a missing `:limit`. `backend/multi_engine.clj:96` reads `[:projectors id :safety]`. `rig_file.clj:362` doesn't look at `:safety`.
- **What goes wrong:** any future change to the zone's shape or name, such as decision 1 B in safe-by-default (`plans/2026-12-03-safe-by-default/01-contract.md@5ad5a88d` §0, §3), makes an older build read the zone as absent, so light goes where the newer build blocked it. The same happens to a hand-edited typo (`:blocked-areas` instead of `:blocked`). Today "never set" and "unreadable" look the same in the file.
- **Fix (S/M, needs the owner's yes and a `Safety-reviewed:` trailer):**
  - A1's refusal covers the cross-build case.
  - In addition, a rig doc whose projector map has unknown keys under `:safety` should fail closed.
  - "Never set" could be written explicitly (`:safety :unset`), so that absent means unreadable. Safe-by-default P2 already treats "never set" specially, so decide this together with that plan.
- The safety stage doesn't move. This is only about how a file reaches it.

### A3. The add-on API has no version marker, and its frame type is the internal one. Alpha-blocker if the alpha advertises add-ons, else Alpha-should. *Read*
- **Where:** `docs/OUTPUT_DRIVERS.md` §1.1 and C-1 say drivers get vectors of `[x y r g b]`, possibly with longs. `output/api.clj` re-exports internals (`animation.types`, `idn.frame-rules`, `idn.stream`). The `:api` marker was dropped in `7a1f115d`. Per `OUTPUT_DRIVERS.md` §4.6, an outdated add-on fails as "No such var" or "missing :fields".
- **Why it matters:** `plans/2026-12-04-frame-copying/00-overview.md` phase 6 and §9.2 plan primitive points, then `double[]` frames. Once outside drivers call `nth` on points, phase 6 must either convert at the driver boundary, copying every frame (the cost phase 6 exists to remove), or break every add-on.
- **Fix (S):**
  - Before the alpha, tell add-ons the frame is opaque: they use only `api/encode-points!`, plus a new `api/point-count` and `api/x`/`y`/`r`/`g`/`b` accessors. C-1 is reworded to match.
  - Restore `:api 1` in `laser-show-addon.edn`, with a clear "built for API 1, this app has 2" failure.
  - Mark the add-on API *experimental* in the alpha's notes.
  - LSPS already has a version byte and "ignore unknown version or flags" rules (§3.2, §3.4): fine as it is.

### A4. Machine settings travel inside the show, and opening a show acts on them. Alpha-should. *Read*
- **Where:** `[:config]` is saved whole with `:owner :show` (`domains.clj:471`). It includes these machine settings:
  - `:midi :devices` (input names), `:osc` (`:enabled?`, `:port`);
  - `:djlink :enabled?`, `:timecode` (LTC device, MTC input), `:idn :host`.
  
  `domains.clj:244-254` documents them. `events/handlers/menu.clj:212` dispatches `:djlink/sync` and `:input/sync` after Open. `persistent.clj:194` `with-setup-in-use` keeps the user's own setup only when the file lacks `:midi` or `:osc`.
- **Why it matters:** when strangers swap shows, opening someone else's show can start an OSC server on their port, join the Pro DJ Link network, and point timecode at an audio device that doesn't exist here. Splitting show settings from machine settings later is a format change (A1).
- **Fix (M):** move these to a machine prefs file beside `rig.edn` with `:owner :machine`, the way D-30 moved the rig. `default-show-files`' `machine-config-keys` (`persistent.clj:342`) already lists most of them.

### A5. MIDI bindings have no device in their key. Alpha-should. *Read*
- **Where:** `triggers/bindings.clj:10-23` builds the key as `{:source :channel :note}`, and `input/events.clj:18-26` carries no device. `[:config :input :trigger-map]` and `:macro-map` are saved in the show (`domains.clj:255`).
- **Why it matters:** two controllers on channel 1, which is common, fire the same bindings. Adding `:device` later changes every saved key.
- **Fix (S/M):** put `:device` (the input's name, nil for any) in the event and the key now. A lookup tries the exact key first, then falls back to the any-device key.

### A6. Files live in `~/LaserShowProjects`: documents, rig, recent list and add-ons together. Alpha-should. *Read*
- **Where:** `persistent.clj:24-36`, `recent_file.clj:23-31`, `output/addons.clj:40`.
- **Why it matters:** the machine's rig, holding safety zones and calibration, sits in a folder that looks like user documents and gets synced, shared or zipped. Moving it to the OS config folder (Application Support, AppData, XDG) after the alpha is a migration.
- **Fix (S):** decide the locations before the alpha. Shows can stay in `~/LaserShowProjects`; `rig.edn`, `recent.edn`, `addons/` and A4's prefs go to the config folder.

### A7. Unknown effects and presets are skipped silently, so an older build plays more light. Alpha-should. *Read*
- **Where:** `animation/effects.clj:271`, where an unknown `:effect-id` gives a nil transducer.
- **Why it matters:** if a new build's show uses an effect that removes light (a mask, a dimmer, a limit), an older build plays it uncut. A1's refusal covers most of this.
- **Fix (S):** report an unknown effect id once, through `output-errors/report!`, with the id. Owner decision: should a cue with an unknown light-reducing effect go dark?

### A8. The add-on trust model isn't stated. Alpha-should. *Read*
- **Where:** `output/addons.clj:180` runs each jar in-process through a parent-first `URLClassLoader`. Only files under `laser_show/` are refused (`:153`). Nothing stops `(require 'laser-show.state.core)`, so C-6 ("no access to app state") is a convention, not a guarantee. A grep for "trust" or "full access" in `views/` and `OUTPUT_DRIVERS.md` found nothing.
- **Why it matters:** strangers will install jars from forums, and a jar can also make light outside the frames it is given (C-11).
- **Fix (S):** Install add-on… should say "runs with full access to this computer and your lasers", and OUTPUT_DRIVERS.md §4 should say that C-6 is not enforced.

### A9. Threading with several projectors: fine for the alpha. Later. *Read*
- `services/show_clock.clj:188-250` renders every cue once on one thread. `frame-service/laser-frames` gives each laser a delay (`:composed`), which that laser's engine thread forces (`backend/multi_engine.clj:148-151`), so composition, projector effects and safety run in parallel across lasers.
- A stalled snapshot fails dark (`show_time.clj:623`, `multi_engine.clj:181-183`). The 60 Hz renderer is the scaling limit.
- Frame-copying Q5, measuring the running app, is still open. Add "a 4+ laser show on real DACs" to `plans/2026-11-25-manual-checks.md`.

### A10. God namespaces. Later. *Read*
- `subs.clj` is 2,260 lines, down from 3,245 in tech-debt V9; it is the most-churned file, with 176 commits in 2 months. `timeline/recording.clj` is 1,674 lines, `timeline/model.clj` 1,544, `events/core.clj` 892.
- Tech-debt 11.1 and E9/I3/A5 list them as Future, and that still holds: none is an outside interface. No new finding.

### A11. The save path is sound. Later (no action). *Read*
- `write-project!` stages beside the target, reads the copy back and compares it, then does an atomic move (`persistent.clj:419-460`).
- `rig.edn` is written through fsync and an atomic move, keeps a `.bak`, and sets an unreadable file aside (`rig_store.clj:57-98`).
- That holds unless the file comes from another build (A1).

### A12. LSPS v1. Later. *Read*
- It is versioned, and it tells receivers to ignore unknown flags and versions (`OUTPUT_DRIVERS.md` §3.2, §3.4). Nothing needs to change for the alpha.

## 3. Alpha cut line

**Before the alpha:**
- A1: a format marker in every saved file, with a read-only "newer file" path.
- A2: fail closed on an unreadable zone (owner's yes needed).
- A3: the frame is opaque to add-ons, the add-on API is restored as `:api 1`, and the API is marked experimental.
- Decide A4 and A6 (where machine settings and machine files live) and A5 (device in the binding key) now, because each costs a migration once A1 exists.

**Known issues:** A7 and A8, as text in the release notes plus one log line.

**After the alpha:** A9–A12.
