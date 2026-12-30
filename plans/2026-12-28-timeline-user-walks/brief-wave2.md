# Brief: wave 2 lanes, first part

For the lanes that build wave 2 of [02-order.md](02-order.md). Your own plan has the detail and the owner's answers.

| Lane | Branch `timeline-fewer-clicks/…` | Builds, in this order | JVM lock |
|---|---|---|---|
| A | `clips` | replace-clip-content P1, P2 · edit-many-clips P2 | 1 |
| B | `picture` | editor-preview P1 | 2 |

Not yet: detail-panel-clip P1 and P2, edit-many-clips P1 (it goes in that plan's fold) and effect-cards-fold wait for the owner's answers. Leave their places alone: A keeps out of `timeline/inspector.clj` but for what its phases need, and neither touches the cards in `timeline/device_chain.clj`.

- **The plans were written against `689221b04`,** before wave 1. Check each `file:line` at HEAD first: the clip menu now has a **Time** submenu and Consolidate, right-click has a new selection rule, Escape on the canvas goes to the window, and the timeline's browser no longer offers calibration effects.
- **The plans were read, not run.** Each phase starts with its failing test, run red. If the fault or its cause isn't as written, say so in the as-built note and fix what is really wrong within the phase's aim. If that changes what the user gets, stop and report.
- **One JVM at a time per lock, and none beside a benchmark:** `python3 .agents/skills/ui-walk/walks.py quiet && flock /tmp/walk-fixes-jvm-<lock>.lock clojure …`. Focused tests only. `export JAVA_HOME=/home/zubair/opt/jdk-25 PATH=/home/zubair/opt/jdk-25/bin:/home/zubair/opt/clojure/bin:$PATH`, alias `:linux`.
- **The panic key.** Anything that can take the keyboard or opens a popup gets a row in `ui-test.dark-controls-test/escape-blacks-out-from-every-focus-owner-test`, or doesn't take the focus. Escape cancels what there is to cancel, else it is BLACKOUT.
- **Files both touch:** `timeline/canvas_input.clj` (A the clip menu and clicks, B only Paste letting Ctrl+Alt+V go) and `timeline_editor.clj` (A the drop outline, B the panel). Keep to your functions. README: only the sentences your plan names.
- **As built:** a section of that name in each plan you build: phases, commits, tests run and their results, what differed, what's left. Set its Status and Start here to match.
