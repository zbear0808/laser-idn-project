# 10. Runtime harness and feature map

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** KEEP   **Confidence:** High   **Effort if done:** S (≤ half a day)
**In one line:** The nREPL and plorer harness is already here, agents use it and it finds bugs; add the output path to it, and don't build a feature map.

## 1. The idea, for this repo

An agent runs the real app from the developer's REPL, reads state, drives the UI and watches what goes to the lasers. Here "output queues" means the output runtime's engines and their frames. The feature map would list control `:id`s, events and tests in one file.

## 2. What already exists (file:line)

- `app-repl`: start or reuse an nREPL, evaluate with `nrepl_eval.clj`, read state and dispatch events (`.agents/skills/app-repl/SKILL.md:20-107`). `start-test!` mounts the real UI with no startup scan, MIDI, OSC, gamepad or Link (`src/laser_show/app.clj:385-433`).
- `plorer`: helpers to find windows and `ids`, click, type, `wait-for`, read `state` and take screenshots (`.agents/skills/plorer/helpers.clj:74-284`), plus a state-path table (`SKILL.md:106-114`) and tested recipes.
- Output data the REPL can read but no skill mentions:
  - `[:backend :streaming :status]`: each projector's state, fps and load, at most every 250 ms (`src/laser_show/backend/output_runtime.clj:33,42,285-313`);
  - `output-runtime/registry` (`:97`);
  - `streaming-engine/get-stats`, and `thumbnail` with the last frame a driver got (`src/laser_show/backend/streaming_engine.clj:795-814`).
- Loopback stand-ins, in `test/` only: `idn/fake_dac.clj`, `output/lsps_receiver.clj` and `output/recording_driver.clj`.
- Logs go to the console only (`resources/logback.xml:4-13`). An agent sees them only in the `debug-output/repl.log` of a REPL it started (`SKILL.md:35`).
- There is no event trace. Dev-only middleware has a precedent: `wrap-lost-update-check` (`src/laser_show/events/core.clj:214-223`).
- There is no feature map. `(ids)` lists every mounted `#id` (`helpers.clj:140-145`), and otherwise the skill says to grep the views (`plorer/SKILL.md:95`). `dev/event_audit.clj` scrapes the handlers, but its reports can be wrong (F18, `plans/2026-11-07-improvement-review/06-testing-build-tooling.md:237-243`).

## 3. Evidence of need

The harness gets used and earns its keep:
- Live checks in a headless dev REPL on `start-test!`, mostly driven with plorer, ran in keyboard phases 3–4, output-runtime phase 3, and output-drivers D2, D4 and the live UI pass (`plans/2026-11-19-output-drivers/02-phases.md:331,442-465,521`; `plans/2026-11-13-keyboard-focus-window-lifecycle/03-phase3-key-handling.md:255`, `04-phase4-clipboard.md:464,526`; `plans/2026-11-16-output-runtime/03-phase3-event-reentry.md:194`).
- The live UI pass found nine bugs, each fixed with a test that failed first (`02-phases.md:456-465`).
- One session on 2026-11-18 left 41 step scripts and 50 screenshots in `debug-output/` (local, gitignored).
- The skills keep up: 8 commits have touched them since 2026-11-12, and `c3b1b0e3` fixed a recipe in the same commit as its UI change.

Agents improvised in three places:
- **No clock.** `start-test!` starts no show clock (`app.clj:390-391`), so engines send empty frames (`test/laser_show/ui_test/fixtures.clj:73-81`). The skill's list of what test mode skips leaves it out (`SKILL.md:67`). One agent started it by hand (`debug-output/p3_check_preview.clj:11-12`).
- **Watching output.** Each output check started its own loopback receiver or recording driver in the REPL (`02-phases.md:444,452,521`), and the probes have another copy (`plans/2026-11-16-output-runtime/probes/output_probes_test.clj:63-80`). `test/` isn't on the `:dev` classpath (`deps.edn:63`). Both recorders keep every datagram or frame (`fake_dac.clj:39`, `recording_driver.clj:85`), and one check "exhausted the REPL heap" (`02-phases.md:521`). D4 stubbed discovery and blocked outbound traffic to stay safe (`:521-523`).
- **Tracing.** Agents hand-wrote an `add-watch` on the context atom and `alter-var-root` counters (`p3_check_preview.clj:23-36`), and thread checks for output-runtime phase 3 (`03-phase3-event-reentry.md:194`).

No plan or commit shows an agent failing to find a control. The views have 375 lines with literal `:id`s and 170 with computed ones, in 64 of 96 files. The UI tests use 684 distinct `#` selectors. A static scrape misses computed ids such as `#effects-tab` (`src/laser_show/views/components/tabs.clj:35`); `(ids)` sees them.

## 4. Cost and risks here

- Skill text: about an hour, no risk.
- A bounded output watcher: a few hours, reusing the fake DAC's decoder. It must clean up in `finally` and never start discovery.
- A dev event ring buffer: one wrapper in `handle-event-pipeline` (`events/core.clj:897-910`). In the wrong place it changes event ordering.
- A feature map: a hand-kept one goes stale, as a recipe already did (`c3b1b0e3`). A generated one misses computed ids and repeats grep, so agents would grep anyway.

## 5. Recommendation

1. app-repl skill: say that `start-test!` runs no show clock and give `(laser-show.services.show-clock/start!)`; `stop!` stops it (`app.clj:354`). Tell agents to check `repl.log` for WARN and ERROR after each action, not only when start-up fails.
2. plorer skill: add `[:backend :streaming :status]` to the state table, and `registry` and `get-stats` for frame counts.
3. Add a bounded "watch output" recipe or dev helper. It points a projector at a loopback fake DAC that keeps only the last N datagrams, starts the clock, streams for a set time and stops. It returns frames, points, fps, rule violations and whether CLOSE arrived, and closes the receiver in `finally`. Give `fake_dac/start!` and `recording-driver` a `:keep` cap. Put `test/` on the REPL classpath through an alias, or move the stand-ins to `dev/`.
4. Optional: a dev-only ring buffer of the last 200 or so events (type, effect keys, time, thread), read with one call. Add it when a third session hand-builds a trace.
5. Feature map: don't build one, by hand or generated. `(ids)` and grep are always current.

What would change my mind on the map: plans or commits showing agents picking the wrong control or event more than once.

## 6. Overlaps

- 11: every eval starts a JVM (about 2 s, `SKILL.md:57`). `:repl-mcp` (`deps.edn:244-254`) has the placeholder SHA `"latest-sha"`, so it can't resolve.
- Agent instructions: `.github/copilot-instructions.md:127-133` lists `(start)` and `(stop)` but never mentions the skills or `start-test!`.
- Mechanical checks: event_audit (F18), and checking that every dispatched event is routed.

Checked by running: grep counts, `git log`, file listings. The rest is from reading. No Clojure was run.
