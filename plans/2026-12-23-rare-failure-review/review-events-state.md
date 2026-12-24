# Review: events, state and domain

Read at `81659eae` against `dc7a1a80` (merge base, which is origin/master). Everything is *Read*, but for kondo on `events/`, `state/` and `vibes/` in src and test (*Ran*: 0 errors, 0 warnings). No test or mutation was run, as other reviewers share the machine.

**Verdict: LAND.** No blocker, no should-fix, five nits.

## 1. Exit and Open with a question already open

What the code does now (`events/handlers/menu.clj`):

- `ask-first` and `ask-about-the-rig` both return `{:state state}` when the question is open: its `:pending`, `:reason` and `:error` stay, and nothing is dispatched. The later request is dropped.
- `:system/exit` is only in `handle-file-exit`'s `:else`, and the load only in `handle-file-project-loaded`'s `:else`. Neither condition before them was loosened. `stale-exit?`, now gone, only ever stopped a queued Exit, and nothing queues one.
- `close-confirm` clears `:pending`, `:reason` and `:error`, so a later question can't inherit the rig's wording.

### Exit back from its rig wait (asked on a clean show)

| Order | Branch reached | Result |
|---|---|---|
| nothing, or edit then Save | `:else` | quits |
| edit | `ask-first`, closed | Exit's question |
| New on the clean show | `:else` (`may-discard?`: nothing unsaved) | quits |
| edit, Exit | `ask-first`, open | the one Exit question stays |
| edit, New or Open, not answered yet | `ask-first`, open | dropped; Cancel leaves the app open |
| the same, then Don't Save or Save | the answer's own `:dispatch` or `:then` only | new show, or the chooser; the app stays |
| rig write failed, no question open | `ask-about-the-rig`, closed | the rig's question |
| rig write failed, New or Open asking, show edited since | `ask-first`, open (before the rig check) | dropped; the next Exit asks about the rig |
| rig write failed, question open, the Exit already allowed to discard | `ask-about-the-rig`, open | dropped; the new row in `second-guarded-event-while-open-is-ignored-test` holds this |

Exit back from Try again has `:rig-force?`, so it skips the two rig branches and takes the others as above.

### Open back from its chooser

| Order | Branch reached | Result |
|---|---|---|
| no edit, or edit then Save | `:else` | B opens |
| edit | `ask-first`, closed | B's question |
| edit, then Exit, New or Open asking | `ask-first`, open | B dropped; Cancel keeps the show |
| the same, then Don't Save or Save | the answer's own action | new show, chooser or exit, each as answered |
| chooser cancelled | `handle-file-open-result` | nothing |

All rows match verify-3's "without it" column. **No order quits or opens over unsaved work without asking.**

**One order the tables leave out, the same on master:** Exit on an *unsaved* show, Don't Save, then a slow rig write. The returning Exit carries `:dirty? true` for this document, so `may-discard?` lets it quit even if the user edits again or opens New's question within those 2 s at most. The user did answer Don't Save for this show, and this branch doesn't change it.

## 2. The src diff

| Change | Checked | Result |
|---|---|---|
| `run-inline` → `event-handler` | a retired instance's follow-up | its pure handler now runs, but `guard-all` drops each of its effects. `an-event-running-as-its-instance-retires-does-nothing-test` holds that |
| `effect-state` | a write after another `init-state!` | still `swap-state-in-epoch!`, still logged |
| `effect-rig-write` | `then` in the closure | the newest write's own `then` only. A retired app's dispatch is dropped by `instance-handler`. `try-again-writes-the-rig-and-quits-test` uses the real writer |
| `submit!`, `flush!`, `discard!` | the catches | timeouts still give false. `stop-rig-file!` catches `Exception`, so an interrupted flush still unlocks the rig |
| gesture alarm | a late wake-up | `handle-gesture-timeout` ignores another press's id and sets the alarm again when early |
| `cell-gone?` | an editor open on an empty slot | both editors place the cell first (`ensure-at`), `prune-empty` only touches what is saved or snapshotted, and `keep-empty` keeps it across Undo. No ordinary edit is lost |
| `with-clipboard` | grid, effects, list and step-grid pastes | all share the one check. The list test uses a cue id that both shows have, so it can fail |
| `restore-fx`, `kept-effect-cells` | against the old map | the old map was only ever `k → k`, so a set is equal. The one caller passes the set |
| timelines out of `cue-domains`' versions, `save-cue`, `unplayable` | ways a timeline can still reach the grid | paste, cue files and list pastes refuse or strip it, and Open refuses it. I found none, so the new check can't block a save |

No safety-stage file or test is in the diff.

## 3. Cuts that lean on each other

Checked at HEAD, across the events, domain, ui and render lanes:

- **Superseded rig** (03 F2, 05 F1, 05 F10 all cut here): `writer-keeps-only-the-newest-test` still holds it.
- **Refused saves** (03 F9 and 05 F4 both shrank): `rejected-save-preserves-existing-archive-test` still has the ActionEvent case, and `save-failure-says-why-test` the `:tracks 42` one.
- **Edits for a deleted item** (07 F3 and 04 F14 both cut): the direct `{}` rows stay in `cue_chain_handlers_test` (:342, :419, :480) and `list_handlers_test` (:676).
- **Learn's late captures** (04 F3, 07 F2, F4): `cancel-leaves-no-learning-target-test` and the New/Open test stay.
- **Effect addressing** (04 F1, 07 F3): the two UI tests the ui lane kept are there.
- **Effect ownership through Undo** (04 F2): the `refs_test` and `history_test` halves are both there.
- **Two quick adds** (04 F14): the cover named isn't there. See nit 1.

## 4. Nits

1. **`handlers/projector.clj:312`: no test holds the `unique-projector-id` call.** verify-4 says `clipboard_test` still makes the two quick adds, but `two-projectors!` has a flush and `(Thread/sleep 2)` between them, so the ids differ anyway. `rig_test/unique-projector-id-test` holds the rule, not this call. Harm needs two adds in one millisecond, which the dialog can't do. *Fix:* add it to the as-built's untested guards, or drop the sleep.
2. **`handlers/menu.clj:214`: the log line can be untrue.** It says "asking before opening it", but with a question open nothing is asked and B isn't opened, with no notice either. *Fix:* "The show changed while B.zip was being chosen: not opening it unasked".
3. **`animation/cue_chains.clj:66`: stale docstring.** `label` still explains "Timeline" as "a timeline cue an Open couldn't move". Open now refuses such a file. *Fix:* drop the clause. The branch can go with the rest of the dead grid-timeline code.
4. **`handlers/timeline.clj:625`: `cue-domains` still normalizes and loop-fits the grid's cues,** which can't be timelines now. The render lane says so and left it. *Fix:* none needed to land; track it with nit 3.
5. **`state/history_test.clj:425`:** `(= k (get set k))` is left from the map. *Fix:* `(contains? … k)`.

## 5. Left untested, as already accepted

`:rig/flush`'s `:failed` (Exit goes on when the wait throws) has no test since 03 F9. It takes an `Error` out of the rig writer. `docs/CLJFX_STATE_MANAGEMENT.md:59` still describes it correctly.
