# As built: wave 5, readers lane (3.3, 3.5, and 02 Q7, 02 M2, 06 Q5 of 3.7)

**Status:** Built (2026-12-24), not merged   **Branch:** `improvement-review/w5-readers`

| Commit | Item |
|---|---|
| `fc7b1a72` | 05 QW6: a damaged value no longer fails a whole rekordbox read |
| `81ce1b50` | 05 QW7: a tap or lock setting that isn't a number reads as its default |
| `22bfd741` | 05 QW8: connecting one MIDI input keeps the saved ones that are absent |
| `372f991e` | 05 QW8: a failing input handler is logged by name; names and docstrings |
| `2ca0724b` | 06 M2: `.agents/` is linted, and the verify skills' replays load in a test |
| `2d45041b` | 06 M4: tables for `normalize-spans` and `crossed?` |
| `526a8470` | 06 Q5: three walks on `walk/seeds`, and the leftovers |
| `c008f126` | 02 Q7: `start!` stops a running app; a handler's history keys win |
| `5c5d40dd` | 02 M2: one home for four repeated rules |

Each fix's red run is in its commit body.

## What changed for a user

- **MIDI:** the saved list only grows on a Connect and only shrinks on a Disconnect. A saved input that is absent has a row that says so and forgets it (Round 2).
- **rekordbox:** a folder inside itself is listed once; a number past a long's range is missing; a bar of more than 64 beats reads as 4.
- **Vibes:** a bad tap or lock time reads as 150 ms or 600 ms.

## Notes

- **`damaged_property_test.clj`** reads damaged XML, OneLibrary rows and export.pdb bytes. `REKORDBOX_FUZZ_SEEDS=30` passed in 44 s on the shared machine; the nightly picks it up in its `rest` part. A scratch probe of 3,000 damaged export.pdb files, half of them hit in the page headers, found no hang in crate-digger.
- **`.agents/` lint is a run of its own,** as `dev/` is, because plorer's helpers are in `user`. It runs in build-and-test's lint job and in commit-trailers' docs job, which also runs `comments-test` and `replays-test`. That job gets slower: `comments-test` took 33 to 109 s here, under load.
- **The safety replay's command changed** (its SKILL.md has it), because its sends moved into `-main`. Its 41 result lines are the same before and after. No safety-stage file was touched.
- **06 M4 cut no slow test.** The slow timeline UI tests check gestures, lanes and undo steps, not span rules. Both tables fail when the rule is broken by hand.
- **VS Code:** Calva now asks for the aliases. The owner's own JDK path, if needed, goes in user settings.

## Left out, and why

- **02 Q7, `[:playback :active-cell]`:** still read only by its own writer. Removing it touches `animation/cue_timing.clj` and `timeline/recording.clj` (the effects lane's) and about ten test files, for one dead key.
- **02 Q7, `[:ui :last-reload-timestamp]`:** kept. Writing it is how a code reload means to make the UI render again (`reload-app-code!`'s docstring), so it isn't plainly dead.
- **02 Q7, the log line and the docstring:** already fixed at the base.
- **02 M2, the sync problem's sentences for one show:** each place words it differently on purpose, and tests pin the text. Only the identical list wording is shared, as `helpers/sync-problem-words`. The Shows table's near copy is a view, which can't require `events.helpers`.

## Checks

- Focused unit namespaces for each item, and the UI namespaces `settings`, `shows-tab`, `rekordbox-import`, `midi-clock-settings`, `app-lifecycle` and `addons-settings`: green.
- `probe-test` with `:dev`, `sweep_walks_test.sh`, kondo on all three runs, the reflection check, `comments-test`, `docs-test`: green.
- **Not run:** the workflow files on GitHub (they parse as YAML), the full suites, the 200-seed sweeps.

## Round 2 · The review's fixes (`review-wave5-rest.md`, `review-wave5-safety-fail.md`)

| Commit | What |
|---|---|
| `f27b9707` | Saved MIDI inputs: exact names, a row that forgets an absent one |
| `3d21d148` | Nits 3, 4, 5, 7 and 8, and the stubs' indentation outside the safety tests |
| `76f121a3` | The failing stubs of the three safety tests are checked for their own reason; their indentation |

- **The part-of-a-name match is gone everywhere,** not only at start. Nothing in the app sent a typed or partial name: each Connect sends a listed one. Two tests pinned it, and they changed with it.
- **The row reads "Not found or in use: tried again at each start",** because the start doesn't say which of the two it was until a Refresh lists the inputs. Once listed, the row offers Connect.
- **Left:** a saved input that is listed but won't open has only Connect on its row, so Disconnect All is the one way to forget it.
- **Also fixed:** an input that connected at start had no row until the first Refresh. It has one now.
- **Safety tests:** every assertion that was there is still there. With all the stubs put back to four arguments, ten tests fail, the six the review found green among them.
- **Nit 6** (two `start!` calls at once) wasn't asked for and is as it was.

**Checks:** the namespaces touched, `trigger-walk-test`, `show-time-test`, the whole `settings-test` UI namespace, kondo on `src test scripts`, the reflection check, `comments-test`, `docs-test`: green.
