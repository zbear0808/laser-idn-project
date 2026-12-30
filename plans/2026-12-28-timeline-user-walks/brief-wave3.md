# Brief: the rest of waves 2 and 3

For the lanes that build what is left of [02-order.md](02-order.md). Your own plan has the detail and the answers.

| Lane | Branch `timeline-panel/…` | Builds, in this order | JVM lock |
|---|---|---|---|
| A | `clips` | detail-panel-clip P1 · edit-many-clips P1 · detail-panel-clip P2 · edit-many-clips P5 | 1 |
| B | `cards` | effect-cards-fold P1, P2 · edit-many-clips P3, P4 | 2 |
| C | `picture-loop` | loop-that-fits P2 · editor-preview P2 | 2 |

- **The plans were written before waves 1 and 2.** Check each `file:line` at HEAD first, and read the As built of the plans beside yours. New since: `region/clips-to-edit` (which clips an edit reaches), `:highlight-clips`, `:trim-end` with `:clip-ids`, `number-spinner`, `commit-field` going home on Enter and Escape, the editor's preview right of the effects, `whole-loop`.
- **Keep up with master** (the owner, 2026-12-30). After committing each phase, and again before you report: `git fetch origin && git merge origin/master`. Then read what came in (`git log --first-parent ORIG_HEAD..HEAD`, and the diff of any file you or your next phase touch) and ask whether your work and the rest of your plan still make sense. Someone may have built, moved or removed part of it. Adapt, run your focused tests again, and say in the as-built note what master changed for you. Stop and report if a phase no longer makes sense.
- **The plans were read, not run.** Each phase starts with its failing test, run red. If the fault or its cause isn't as written, say so in the as-built note and fix what is really wrong within the phase's aim. If that changes what the user gets, stop and report.
- **One JVM at a time per lock, and none beside a benchmark:** `python3 .agents/skills/ui-walk/walks.py quiet && flock /tmp/walk-fixes-jvm-<lock>.lock clojure …`; `quiet` knows the machine's lock file now. Focused tests only. `export JAVA_HOME=/home/zubair/opt/jdk-25 PATH=/home/zubair/opt/jdk-25/bin:/home/zubair/opt/clojure/bin:$PATH`, alias `:linux`. Stop a process by its pid, never by a pattern.
- **The panic key.** Anything that can take the keyboard or opens a popup gets a row in `ui-test.dark-controls-test/escape-blacks-out-from-every-focus-owner-test`, or doesn't take the focus. Escape cancels what there is to cancel, else it is BLACKOUT.
- **Files you share.** `timeline/inspector.clj`: A everything but `timeline-section`, which is C's. `timeline/device_chain.clj` and the effect cards: B. `timeline/gesture.clj` and `model.clj`'s `move-clips`: A. `timeline/drop.clj`: B. `timeline/toolbar.clj`: C, and only the Loop unit and its » items. `timeline_editor.clj`: each only its own panel or prop. `state/panels.clj`: A.
- **B:** before edit-many-clips P3, move "which clips an edit changes" into one function in `timeline/region.clj` (finding 3 of `review-w2-clips.md`), so the menu, the outline and the edit can't drift. P4's shared card is the ordinary card with `:shared-with`; it folds by the first clip's effect id.
- **C:** loop-that-fits P2's range field goes in the inspector and the » menu, not in the bar, which is full. Loop's tooltip says when a press would jump the show back ("Loop bars 9–12: jumps back now"), in the editor and the Shows player: LF-2 keeps the jump. For editor-preview P2, also: a catch for each pane, so one that throws doesn't freeze the others (`review-w2-picture.md`). Measure nothing: the integrator times the still, alone on the machine, before it lands.
- **As built:** a section of that name in each plan you build: phases, commits, tests run and their results, what differed, what's left. Set its Status and Start here to match.
