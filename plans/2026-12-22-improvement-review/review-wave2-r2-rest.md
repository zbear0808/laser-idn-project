# Wave 2 review, part 2: discovery, keyframes, tooling

Read at `0680f205` against `origin/master`. Probes ran on loopback from `/tmp/w2r2`; no suite was run. D16 and D17 are taken as ruled.

**Verdict: LAND AFTER FIXES** (1 and 2; both small). No blocker.

## Should-fix

### 1. Undo leaves a different keyframe selected, so the next edit lands on the wrong one
`src/laser_show/events/handlers/keyframe.clj:37` (selection by index), `src/laser_show/state/history.clj:187` (its restore deleted). **Ran** through the real event pipeline, keyframes at 0, 50 and 100 %:

| Steps | Selected after Undo | On master (*Read*) |
|---|---|---|
| Drag the 0 % keyframe to 75 %, Undo | the **50 %** one | the 0 % one |
| Select 100 %, right-click deletes 0 %, Undo | the **50 %** one | the 100 % one |

- **Why it matters:** undoing a slipped drag is a common reason to press Undo here. The next value typed goes into the neighbour. The label does name it, so it is visible.
- It is a regression: master took the snapshot's own selection when the keyframes differed (the deleted `restore-clamps-selected-keyframe-test` pinned that). The as-built note states the change, but D16 only decided that the selection isn't saved in the show; its cost line doesn't mention this.
- **Fix:** keep the selection maps in the undo snapshot beside `:document-state`, as `:effect-owners` is, and on restore put an effect's entry back only when its keyframes changed. Nothing goes in the show file or the dirty check. `make-snapshot` covers both ordinary steps and drags. Pin both rows above. Or have the owner accept it.

### 2. A new walk can be left out of the nightly with every check green
`scripts/sweep-walks:62`, `scripts/sweep_walks_test.sh:21`. **Ran:** a test file with `(walk/seeds` and its `"B_FUZZ"` on the next line isn't listed.
- The test finds walks with the same pattern as the script, so it can't see what the script misses. Its "every seeded walk is in one part" is true by construction.
- All of today's walks that take a seed count are found (42 namespaces; I compared with a looser search).
- **Fix:** have the test search loosely (`walk/seeds|_SEEDS"` in `*_test.clj`) and fail on any file the script doesn't list.

## Nits

3. **A receive error throws away the units already found.** `idn/hello.clj:290`. **Ran** with a stubbed `SocketException` after one good reply: the whole IDN scan throws. Master did the same, and I found no real trigger. The docstring (`:279`) says only a failed send throws. Fix: catch `IOException` around the receive, log it, return what was found.
4. **Two units behind one address and port get the same service map**, the last to arrive. `idn/hello.clj:303`. **Ran:** maps `[1 2]` and `[7]` gave both units `[7]`. Needs a proxy or a hostile host; units on different ports are matched correctly. Fix: when two devices share address and port, treat the map as missing.
5. **A service map of 43 or more entries is dropped**, since the buffer is 1,024 bytes (`idn/hello.clj:255`). **Ran** with 45: the unit is kept with no services, so it becomes one default output. The buffer size is from before. Fix: a larger buffer.
6. **A lost map isn't asked for again** though most units answer twice (limited and directed broadcast). `idn/hello.clj:296`. *Read.* Asking again on a duplicate reply while the map is missing would remove most of the "new card for service 0" limit in the as-built note.
7. **`sweep-walks` with no walk in a part** has no guard (`:64`). On macOS's bash 3.2 it stops with `unbound variable` (**Ran**). On newer bash, empty arrays expand to nothing, so it would run the whole unit suite and report that (*Read*). CI's "no part is empty" catches it first. Fix: `[ ${#run[@]} -gt 0 ] || { echo …; exit 2; }`.
8. **`--stale` says nothing of a verify skill with no `Sync:` line.** `scripts/tlc.clj:398`, `:420`. **Ran:** no output, exit 0. The full run does say it. Fix: a "Model not checked" line.
9. **`check-trailers` puts no time limit on `clojure`** (`:145`). *Read.* On a machine with an uncached classpath and a stalled network, the gate's first step waits on Maven.
10. **Check rig text.** An IPv6 host with a port reads `fe80::1:7300` (**Ran**; bracket it, `rig_check.clj:100`). `::1` and `0:0:0:0:0:0:0:1`, or `dac.local` and `dac.local.`, aren't matched (**Ran**). Two lasers of one name get two identical "Turn Laser off" buttons (**Ran**). "Nothing to fix" (`rig_strip.clj:196`) doesn't mention shared outputs.

## Tried, and held

**Discovery** (all Ran unless marked)
- A flood of distinct units: 104,601 packets sent, scan over in 2,847 ms, inside the 3,000 ms deadline. It listed 5,388 made-up units; master's loop had no deadline at all.
- A flood from one unit: 1,006 ms of a 1,000 ms budget, listed once.
- 20,000 random datagrams with valid command bytes: no throw.
- One interface's send failing: the rest are scanned (*Read*, and its test).
- Two units on one address and different ports: each its own map (*Read*, its loopback test) and its own projector id.
- Shared-output rows with a NaN, text or decimal port, a keyword or nil host, a text service: no throw.
- Stacked rows: ids are unique. At 1,200 px, rows for 2, 4, 6 and 8 lasers fit; at 8 the text is 171 px wide and 119 px tall.

**Keyframes**
- Redo, New, Open, paste, a deleted effect, two editors: as the note says (*Read*, with its pipeline tests).
- A selection never marks the show unsaved, and Undo back to the saved state is clean again (Ran).
- Effects without an `:id`: the handler and the view use the same path key. Such effects at the same place in two cells share a pick, as `:ui-modes` do (*Read*).
- Show lock: a pick is allowed, except on Reroute effects, where every keyframe event was refused before too (*Read*).
- `[:ui :projector-effect-ui-state]` isn't reset on New or Open, but that editor has no keyframe panel (*Read*).
- No reader of `:selected-keyframe`, `live-item-paths` or the playhead is left.

**Tooling**
- `clojure` missing: a warning, exit 0 (Ran). The real check took 5 s for 24 commits.
- `check_trailers_test.sh` and `sweep_walks_test.sh` pass (Ran).
- `nightly.yml` (*Read*; it hasn't run on GitHub): only a success at the same commit skips, a failed lookup sweeps, and dispatch never skips. `actions: read` on `check` and `contents: read` elsewhere are enough. A skipped night counts as a success, but only after a real one at that commit.

## For the integrator
`check-trailers` now warns that `verify-output-lifecycle` is behind by 2 commits to `docs/OUTPUT_DRIVERS.md`; one is this wave's. The gate asks for its `Sync:` line to be read and moved. That skill is the other session's.
