# 02 Release-blocking code (perspective: code that shouldn't ship)

Reviewer: read-only, worktree `alpha-readiness` at `ae55a75c`. Paths under `src/laser_show/` unless noted. One probe ran (a one-shot JVM, `/tmp/nanprobe-02.clj`, no app started).

## 1. Summary

The core is in better shape than "shouldn't ship" usually means. Every per-tick and per-frame loop (show clock, frame service, streaming engine, multi-engine) catches `Throwable` and reports it through `output-errors`. Show saves are staged, read back and moved into place atomically. The rig file has a backup and keeps an unreadable file aside. Exit and ⌘Q ask about unsaved work. Reload Styles and Reload App Code are behind dev mode. What would hurt a stranger is at the edges. One typed value (`NaN`) makes a show impossible to save. Every error says "see the log", but a packaged build writes no log anyone can find. Nothing recovers work after a crash. Start-up failures, save failures and bug reports are all invisible. **One line: the alpha is limited by what a user can do when something goes wrong (save refusals with no reason, no log file, no crash recovery, no version to report), not by crashes in the show path.**

## 2. Findings

### F1. One NaN in the show makes it unsavable, for good, and the notice gives no reason (Alpha-blocker, S): *Ran*
- `state/persistent.clj:419-446`: `write-project!` saves only if `(= files (read-project staged))`. `(= ##NaN ##NaN)` is false, so one `##NaN` anywhere in the show fails the read-back every time.
- Probe: the default show saves (`true`). The same files with one `##NaN` added log "what was written doesn't read back as the show" and return `false`.
- How a NaN gets in through the UI: the step modulator's **Palette** field (`animation/modulators.clj:75`, `:number-list`) is parsed at `events/handlers/modulator.clj:102-106` with `Double/parseDouble`, which accepts `"NaN"` and `"Infinity"`. It can also come from a file: the open sweep checks that a tick doesn't throw on a bad value, not that open cleans it.
- What the user sees: "Could not save <name>" (`events/handlers/menu.clj:240-243`; `save-problem` is nil in this case). Exit then offers Save, which fails again, so the only way out is to lose the work.
- **Fix (S):** `parse-number-list` keeps only `cue-timing/finite` values. Make the read-back NaN-proof too: compare the serialized bytes, or make non-finite numbers finite before writing. Add a persistent test: a show holding a NaN either saves or names the field.

### F2. Errors say "see the log", but a shipped build writes no log a user can find (Alpha-blocker, S): *Read*
- `resources/logback.xml:4-12`: the only appender is `ConsoleAppender`. The jpackage installers (`.github/workflows/release.yml:188-205`) have no console (no `--win-console`, and a macOS .app has no terminal), so every line is lost.
- `events/core.clj:166-170` `failure-text`: every failed handler or effect shows a notice ending "; see the log". Why a save failed (permission, disk full, the F1 refusal) or an open failed (`persistent.clj` `read-project-and-ilda`) goes only to `log/error`.
- For an alpha, the log is how bugs get reported.
- **Fix (S):** add a size-capped `RollingFileAppender` under the user's folder (e.g. `~/LaserShowProjects/logs/`) and a Help ▸ "Show log folder" item (`:system/open-folder` exists, `events/core.clj:430`). Have `write-project!` return its refusal reason so `:file/save-failed` shows it.

### F3. No crash recovery for the show (Alpha-blocker, M): *Read*
- The rig autosaves (`events/handlers/rig_autosave.clj`), but the show is written only by Save. `plans/2026-12-04-default-project.md@94b9a40d:176` put "crash recovery or autosave" out of scope because Exit asks. Exit can't ask after a JVM crash, a force-quit of a frozen UI, or a power cut, and those are what an alpha tester meets.
- **Fix (M):** while the show is unsaved, write `project-files` with `write-project!` (already atomic) every N minutes to `~/LaserShowProjects/recovery/<document-id>.zip`, off the event thread. At start, offer to open it if it's newer than the file it came from. Delete it on a clean save or exit.

### F4. About shows no version (Alpha-should, S): *Read*
- `views/dialogs/about.clj:8-52`: name, description and licence only. The version is in `VERSION` and the jar manifest (`build.clj:6`, `:76`), but nothing reads it. Bug reports and "which alpha?" can't be answered.
- **Fix (S):** read `(.getImplementationVersion (.getPackage ...))` or a `VERSION` resource. Show it in About and log it once at start.

### F5. A failure in start! makes a packaged app quit with nothing on screen (Alpha-should, S): *Read*
- `app.clj:338-342` `-main` calls `start!` without a `try`. `start!` (`app.clj:174-246`) reads the rig and the recent show, loads add-ons, opens devices and calls `create-app` before any window shows. Most of these steps catch their own errors (`rig-store/lock!`, `read!`, `addons/load-all!`), but anything that does throw ends start-up, and with F2 nothing is shown or logged.
- **Fix (S):** have `-main` catch, log to F2's file, show a plain JavaFX `Alert` with the message, then exit non-zero.

### F6. Debug items ship in the Help menu (Alpha-should, S): *Read*
- `views/components/title_bar.clj:189-215`: "IDN Stream Logging", "Zone Routing Debug" and "Save State Debug…" show in every build. Only the reload items are gated (`:200`). The first two write `log/debug` and `log/info` lines, which go nowhere (F2). Save State Debug dumps the whole state as EDN into `~/LaserShowProjects/debug-output`.
- `menu.clj:395-401`: Help ▸ Documentation opens the repo's `docs/` tree, which is developer docs (STALE_CLOSURES, CLJFX_STATE_MANAGEMENT, the IDN PDFs) and 404s if the repo is private.
- **Fix (S):** put the three debug items behind `dev-mode?`, or under a "Troubleshooting" submenu once F2 exists. Point Documentation at a user guide, or at the README until there is one.

### F7. Save blocks the event thread, so triggers stall while it runs (Alpha-should, M): *Read*
- `events/core.clj:195-205` `effect-save-project` calls `write-project!` inline on the single event thread (`events/core.clj:824-830`). That call writes the zip, reads it all back, re-hashes every ILDA member (`state/ilda_files.clj:123-136`) and compares. Output keeps going (the show clock doesn't wait for events), but key, MIDI and vibe presses queue behind the save. ⌘S between songs is the usual habit. How long it takes on a show with many ILDA clips is *unverified*.
- **Fix (M):** run the write and the check through `async/submit!` `:on :pool`, as Save State Debug does. Its `:done` and `:failed` dispatch the mark-clean or the failure, already guarded by `same-document?`.

### F8. Format stamp: neither show nor rig files record which build wrote them (Alpha-blocker as a lock-in, S; owner decision): *Read*
- `resources/default-show/project-metadata.edn` and `state/rig_store.clj:29-32` (the rig file's header) carry no format or app version. AGENTS.md bans versions and migrations *while there are no users*. Once strangers have alpha files, a later build can't tell an alpha-1 show from its own format, so it can't even refuse one clearly; it opens it with whatever `domains/loaded-value` keeps.
- **Fix (S):** write `:app/version` (F4) and an integer `:format` into `project-metadata.edn` and `rig.edn` now, and read it only to say "this show was made by a newer or older build". That is no migration, but it keeps the door open. Needs the owner, since it changes the no-version rule.

### F9. A shared show file can turn on an OSC listener open to the whole LAN (Alpha-should, S): *Read*
- `state/domains.clj:246-247`: the OSC setup (`:enabled?`, the port, the mappings) is saved *in the show*, and `:input/sync` starts the server after Open. `input/osc.clj:144-153` `open-server!` binds every interface and takes any sender: improvement review `05-input-triggers.md` #5, **still open**. Opening someone's show can therefore let any host on the network trigger cues on a live laser.
- **Fix (S):** bind to loopback by default, with an explicit "listen on network" switch kept in the machine's settings, not the show. Or don't let Open turn OSC on.

### Checked and fine (no finding)
- Show save is atomic and checked (`persistent.clj:409-462`). The rig write forces to disk, keeps a `.bak` and sets an unreadable file aside (`rig_store.clj:34-118`).
- The per-tick loops (`services/show_clock.clj:257-266`, `backend/streaming_engine.clj:334-355`) and the event pipeline (`events/core.clj:679-690`) catch and report. The worker threads are daemons, and `stop!` releases the engines, devices, Link, CDJs and the rig lock (`app.clj:248-299` (`stop!` at `:264`)).
- Exit and window close go through the unsaved-changes check (`views/root.clj:208-210`, `menu.clj:292-304`). No `println`, hardcoded IP or user path is reachable in `src/` (the 192.168… strings are prompt text and docstrings).

## 3. Alpha cut line

- **Before alpha:** F1 (NaN makes a show unsavable), F2 (a log file, and the reason in save and open notices), F3 (show crash recovery), and F8's stamp if the owner agrees. Each is S or M, and F2 helps every other finding.
- **Known issues are enough for:** F4, F5, F6, F7 and F9. F9 is opt-in (OSC is off by default), so a known-issues line plus loopback-by-default soon after is enough. F4 and F6 take minutes and are worth doing anyway.
- **Counts:** Alpha-blocker 4 (F1, F2, F3, F8), Alpha-should 5 (F4, F5, F6, F7, F9), Later 0.
