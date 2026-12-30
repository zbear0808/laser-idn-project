# Brief: wave 1 lanes

For the four lanes that build wave 1 of [02-order.md](02-order.md). Your own plan has the detail and the owner's answers.

| Lane | Branch `timeline-walk-fixes/…` | Builds, in this order | JVM lock |
|---|---|---|---|
| A | `keys` | escape-blackout P1 · editor-keyboard-focus P1, P2 · escape-blackout P2, P3 | 1 |
| B | `loop` | loop-that-fits P1 · time-commands-menu P1, P2 | 2 |
| C | `keyframes` | keyframe-period P1, P2 | 1 |
| D | `black` | master-in-sight P1, P2, P3 | 2 |

- **The plans were read, not run.** Write each phase's failing test first, and run it red. If the fault isn't there, or its cause is another one, say so in your as-built note and fix what is really wrong within the phase's aim. If that changes what the user gets, stop and report.
- **One JVM at a time per lock, and none beside a benchmark.** Run every `clojure` command as `python3 .agents/skills/ui-walk/walks.py quiet && flock /tmp/walk-fixes-jvm-<lock>.lock clojure …`. `quiet` can wait a long time: write the next step meanwhile. Focused tests only. `clj` isn't here: `export JAVA_HOME=/home/zubair/opt/jdk-25 PATH=/home/zubair/opt/jdk-25/bin:/home/zubair/opt/clojure/bin:$PATH`, alias `:linux`.
- **Files two lanes touch.** `timeline/canvas_input.clj`: A has `on-key`'s Escape, B the menus. `events/handlers/shows.clj`: A has `handle-toggle-play`, B ⏮ and `handle-step`. `views/components/now_playing.clj`: A has ▶ while held, B Loop and ⏮. `commit_field.clj`: A has Enter and Escape, C `undo-filter`. The timeline toolbar: A adds the dark buttons; B adds nothing to it. README: each lane edits only the sentences its plan names. Keep your edits inside your functions, and leave the rest alone.
- **C:** `number-spinner` needs to give the keyboard back after Enter. A's `keys/go-home!` isn't on your branch, so leave it to the integrator and say where it goes.
- **A:** no safety-stage file (AGENTS.md § Safety Stage) should need a change. If one does, stop and report.
- **As built:** a section of that name at the end of each plan you build, with the phases, commits, tests run and their results, what differed and what's left. Set the plan's Status and Start here to match.
