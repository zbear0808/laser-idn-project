# Wave 1 review R1: input, triggers, output, idn, scripts, CI, build, dev

**Read at:** `de85d5ab`, diff `origin/master...de85d5ab`, 2026-12-23. Short paths are under `src/laser_show/`.
**Verdict: LAND AFTER FIXES** (finding 1; finding 2 is a small fix or a stated limit). No blocker.

*Ran* means a scratch probe outside the repo (headless JVM, throwaway git repo, or the fake `gh` from `ci_failures_test.sh`). No suite was run here. No hardware, DAW or real controller was used.

## Should-fix

### 1. A timecode jump while it runs drops the show dark, and can restart a show the performer stopped
`input/mtc.clj:97-118` (`:synced? false` on every full frame) · *Ran*

- **Input:** MTC runs and a show chases it. The sender loops or jumps: one full frame, then quarter-frames from the new place, 10 ms apart (25 fps).
- **What happens:** the timecode reads `:stopped` until the eighth quarter-frame. `playback/apply-chase` drops a cue at once on `:stopped`, with no freewheel. Then a new chase episode starts.

| Tick (locate at 80 ms) | This branch | Same decoder with `:synced?` left true, as on master |
|---|---|---|
| 97, 113, 130, 146 ms | stopped, not drawn | running, beats 4.03 to 4.13, same episode |
| 163 ms | running, **new** episode | running, same episode |

- **Dark time:** about 80 ms at 25 fps when the quarter-frames start at piece 0, up to about twice that when they don't.
- **Worse:** a performer's stop is kept per episode (`[:playback :chase-stopped k]`). In the probe the show was stopped, the timecode jumped, and the show was **drawn again** (`drawn` = 1). With `:synced?` kept it stayed stopped.
- **The rule it breaks is already tested:** `show_time_test.clj`, `chasing-timeline-follows-mtc-test`, "a locate back while timecode runs: the same episode". It still passes because it ticks only at 160 ms, after all eight pieces, so it never sees the gap.
- **Not known:** which DAWs send a full frame on a loop or jump during playback.
- **Fix:** keep `:synced?`, and stop the locate from playing on in `timecode-hub/position` instead. While no quarter-frame has come since the locate (`:located-ns` at or after `:heard-ns`), hold `:seconds` at the anchor and skip the freewheel. A locate after a stop then reads the located time and stops within 100 ms, which still fixes 05 #9. A locate while running stays lit.
- **Tests:** tick at every 16 ms through the jump, same episode throughout; and a stopped show stays stopped through a jump. `a-locate-just-after-a-stop-doesnt-play-on-test` expects `:stopped` at once, so its first rows change to "the located time, never past it".

### 2. A float OSC fader over 0–100 or 0–127 still presses on every message, and Learn still takes it
`input/osc.clj:115`, `:120` (`(< value 1.0)`), `input/learn.clj:41-45` · *Ran*

- **Input:** unmapped `/f`, floats `0, 35, 36, 37, 38, 0`: four presses, so a toggle cue goes on, off, on, off. Integers above 127 do the same (`200, 199, 198, 130`: four presses).
- `learn/takes?` returns true for 35.0, so the fader can still win a learn. This is 05 #1, for senders whose range isn't 0 to 1.
- **The docstring says otherwise:** `step` promises that a non-fader presses on "every 1" and that "any other value above 0 is a control change". The walk's I-6 has the same gap: it uses `(>= value 1.0)`, and no step sends more than 1.
- **Fix:** treat any value above 0 other than exactly 1.0 as a fader's, in both `step` and `fader-press?`. The cost: a button that sends only 127.0 and never 0 presses once. If that cost isn't wanted, say so in the docstring, README and the as-built limits.

## Nits

### 3. An integer fader fading out jumps to full just before 0
`input/osc.clj:50-57` · *Ran* · accepted by the integrator; listed because the owner wasn't told

- Integers `3, 2, 1, 0` read 0.024, 0.016, **1.0**, 0. It is the same mapped (`/fader1` as a CC) and unmapped.
- Bound to the Master, a fade to black can flash to full for one message. D8's question doesn't mention it.
- **Suggestion:** tell the owner. A fix needs memory: once an address has sent an integer above 1, read its 1 as 1/127.

### 4. Removing a mapping mid-fader presses without a rise from 0
`input/osc.clj:114` · *Ran*

- `/f` mapped as a CC at 0.5, mapping removed, then 0.6: a press. A mapped message clears the address from `:raised`.
- It matters only if `/f` also has a trigger binding. **Fix:** keep `:raised` and `:faders` up to date for mapped addresses too.

### 5. Check address can name the wrong user of a unit
`events/handlers/projector.clj:431-445` · *Read*

- **Hidden:** Stream on sets `:running?` in the same event that starts the checks. So its check always drops `:occupied`, even when another controller really holds the unit and ours gets no session.
- **Wrong:** press Check while streaming, then Stop before the answer. `:running?` is now false, so our own session reads "another controller is using it". The same goes for a check soon after Stop, if the unit still holds our link.
- **Fix:** record at check time whether we were streaming there, and use neutral words: "every connection it takes is in use".

### 6. `ci-failures latest` is green when there is no trailers run
`scripts/ci-failures`, the `latest)` case · *Ran*

- With a green build run and no Commit trailers run it exits 0. The usage text promises 2 for "a run that should be there and isn't", and the SHA path does that.
- **Fix:** the same check on an empty `$trailers`. The two "newest" runs can also belong to different commits; print a line when their SHAs differ.

### 7. A missing build run can pass as docs-only
`scripts/ci-failures`, `docs_only` · *Ran*

- It compares the tip with its first parent only. Push a code commit and a docs commit together, with the build run missing after 60 s: "is docs-only", exit 0.
- A `--no-ff` land isn't affected, since its first parent is the old master. **Fix:** none needed for lands; say so in the usage text.

### 8. Ways `check-trailers` misses an oracle change
`scripts/check-trailers` · all *Ran*, each exit 0

- **An oracle edited inside a merge commit** (a conflict fix) is never checked: `--no-merges`. Older than this branch, but the gate now rests on this script, and conflicts are resolved in merges. `git diff-tree --cc` on merges would catch it.
- **A non-ASCII file name** under `test-resources/ilda-files/`: git quotes the path, so the `^` pattern misses it. Also older. **Fix:** `git -c core.quotePath=false`. No tracked file has such a name today.
- **Prose that starts like a trailer** now counts: a last paragraph of `Note: this change lacks the needed` / `Oracle-change: trailer, sorry` passes. New with the awk reader; unlikely in practice.

## Checked, nothing found

| Area | What | How |
|---|---|---|
| OSC server restarts | A new server gets a new handler, so nothing is remembered; a start on the same port keeps the server and its memory; Stop closes it and retires | Read |
| Retire on a filter or mapping change | A later physical release finds no activation and does nothing, so no double release. A fader held above 0 needs a return to 0 before it presses again | Read |
| Retire's order | `:state` is written before the retire runs. A press that passed the old filter microseconds earlier could still queue behind it; not reproduced | Read |
| Learn | A known fader's moves are control changes, so a press learn skips them; a fader learn still gets its `[:osc path]` key; Identify shows the path | Read |
| `midi-clock/new-tempo` | Nil with Link sync on, follow off, clock stopped or no tempo; at most one status per 250 ms; it writes only `[:timing :bpm]`, so a show's locked tempo is untouched | Read |
| Open while following a clock | The clock's BPM replaces the show's, so the show reads as unsaved at once. Link already did this | Read |
| LSPS | The buffer is one byte longer than a reply, so a long one fails the length check; the length is reset before each receive | Read |
| Add-ons | A non-text `:name` or `:version` is refused, and never reaches the row | Read |
| Dev reload | Dependencies load first; a file that can't be parsed fails the reload with its error; failed names are returned | Read |
| Workflows | Every leg of the release build uses bash, so the flag lines work on Windows; the weekly run skips the upload job | Read |
| Scripts' own tests | `check_trailers_test.sh` and `ci_failures_test.sh`: all passed on macOS | Ran |
| This branch's trailers | `check-trailers origin/master de85d5ab`: 44 commits, no error or warning | Ran |
