# Review: structure and words, estop-and-blackout/p1

Read at cfb93621, range `origin/master...HEAD` (merge base 6f7df0f4; the two-dot range also shows master's Bend land in reverse, so I reviewed the three-dot diff). Lenses: the `quality-review` skill and the `deslop` checklist. I read the code and changed nothing.

Ran: kondo on every changed src/test `.clj` with `:unused-binding` on (0 errors, 0 warnings); `clj -M:mac-arm:test -n laser-show.events.dark-contract-test` (23 tests, 200 assertions, green).

## Findings

### 1. blocker: BLACKOUT's latch can be released by a tick drawn from the lit state (Read)
`events/latching.clj:61-72` (`wrap-latch-gen`), `events/handlers/vibes.clj:47`, `events/handlers/triggers.clj:105-108`, `events/core.clj` (effect order).

- A pad or toolbar BLACKOUT press arrives as `:vibe/pointer`. `handle-pointer` returns only `{:dispatch {:event/type :vibe/press …}}`. A learned key arrives as `:trigger/input`, and `run-action` returns `{:state next-state :dispatch …}`.
- `wrap-latch-gen` sits outermost, so it writes `:latch-gen g` into the outer event's `:state`. That state is still lit: the handler returned no `:state`, or only trigger-runtime changes.
- The `:state` effect is written to the atom first. The inline `:dispatch` that goes dark runs afterwards, as a second write.
- A show-clock tick that reads the state between those two writes renders the lit look, publishes it, then calls `release! g`. One lit frame (about 16 ms) can follow the press.
- That defeats the reason the plan gives for releasing from the show clock: "so no stale lit frame follows". The race is new; on master only the hold's release released the latch.
- `blackout-latch-release-test` shows the clock releases on any state holding `g`, whether or not it is dark.

**Fix:**
- Carry `:dark-latch/blackout` onto the dispatched `:vibe/press`, in `dark-latch/carry-stamp` or a twin of it, from `handle-pointer` and `run-action`.
- In `wrap-latch-gen`, skip the write when the result's `:dispatch` carries the key on, so only the state that went dark holds `g`. A learn that took the press still writes it, because it dispatches nothing.
- Add a test: after the `:vibe/pointer` turn's first `:state` write, `:latch-gen` is absent.

### 2. should-fix: the BLACKOUT tooltip says the opposite of what happens (Read)
`subs.clj:222`: "a cue you start now plays on its own". Under BLACKOUT, `activate-cue` with `:resume?` keeps the held cues. `dark_controls_test` `blackout-stays-dark-until-something-starts-test` asserts `#{[0 0] [1 0]}`, which is also what the plan, the contract (R20) and README:257 say.

**Fix:** "Dark until something starts: a cue, a vibe key or Space brings back what was playing with it."

The toolbar's BLACKOUT tooltip (`toolbar.clj:86`, "…or Space for what was playing") also implies that only Space resumes, and it leaves out "test patterns too". That part is a nit.

### 3. should-fix: BLACKOUT during a solo FLASH loses the bed (Read)
`vibes/engine.clj:385-395`:
- A solo FLASH ducks the bed: `duck` (`:305-314`) stops its voice and keeps it in `:duck :bed`.
- `blackout` lets go of the flash without `restore-ducked`, then sets `:duck {}`.
- So the bed is forgotten, and the next start doesn't bring it back, although README:257 says "the held cues and the bed".

**Fix:** restore the ducked bed as a held intent before going dark, or keep `:duck :bed` so the next start restores it. Add an `engine-test` row for it.

### 4. should-fix: docstrings that no longer match the behaviour (Read)
- `state/domains.clj:33`: the `:playing?` doc says "starting a cue … lets the held intents go, so the start plays alone". It doesn't mention BLACKOUT's `:resume?`.
- `vibes/engine.clj:586-589`: `reconcile` doesn't say that after BLACKOUT the bed waits while the FX set follows, or that during E-STOP nothing changes.

### 5. should-fix: the same `:estop?`/`:blackout?` check is read at many sites (Read)
The copies agree (all booleans), but they bypass `state.extractors`:
- `events/handlers/timing.clj:90` reads `:blackout?` raw. `ex/blackout?` exists, and its only caller is `start-opts`.
- `events/handlers/vibes.clj:57-58` and `:169`.
- `vibes/engine.clj:166`, `:188`, `:413` and `:439`. The file already requires `ex`.
- Subscriptions: `subs.clj:209-210` (`dark-status` reads both raw), `subs.clj:236`, the private `vibe-estop?` at `subs/vibes.clj:37`, and a raw `sub-val` in a view at `views/tabs/projectors.clj:473`.
- `title_bar.clj:151` and `now_playing.clj:125` take only `:on?` from `estop-control`, whose `:held-at` changes during a hold, so they re-render without need.

**Fix:** add public `subs/estop-on?` (`(fx/sub-val context ex/estop?)`), and back `blackout-on?` with `ex/blackout?`. Use them everywhere above, and `ex/` in the handlers and the engine.

### 6. should-fix: `reconcile`'s new BLACKOUT branch copies `switch-to` (Read)
`vibes/engine.clj:596-600` repeats `switch-to`'s leave-look, `:current` and `restart-rotation`, plus `enter-look` without the bed. It nests six levels deep, and `:609-611` has `cond->` with a `true` test.

**Fix:** let `switch-to` or `enter-look` take a bed-or-not rule, and thread `(cond-> (not blackout?) …)` in a `->`.

### 7. should-fix: `go-dark` and `blackout` share the same dark tail (Read)
`vibes/engine.clj:368-395`:
- `go-dark` has one caller, so its `reason` argument is always `:estop`.
- `blackout` repeats its tail: `release-pulses`, `:held {} :duck {}`, `:playing? false`, and the `:transport/stop` dispatch.

**Fix:** one shared tail fn, `[state reason]`, that both call; fold `go-dark` into `go-estop`. Plan §3 and §9 say BLACKOUT reuses `go-dark`, which it doesn't, so update them too.

### 8. nit: a name that no longer fits (Read)
`engine.clj:357`: `restore-hold-ms` restores nothing now. Rename it `clear-hold-ms`; it is also used at `toolbar.clj:35` and `domains.clj:100`.

### 9. nit: an output nobody reads (Read)
`subs/vibes.clj:62-71`: no view reads `vibe-header`'s `:dark?` (`perform.clj:26` and `:130` read other keys). Drop it.

### 10. nit: feature logic in shared paths (Read)
- `events/core.clj:758` adds a BLACKOUT-only wrapper, outermost on every event.
- `show_clock.clj:244` reads `[:vibe-runtime :latch-gen]` raw, then calls `release!` (one CAS) on every tick forever after the first BLACKOUT.

Both are acceptable per the plan. Once finding 1 is fixed, consider an `ex/latch-gen` reader.

### 11. nit: words that disagree or are stale (Read)
- README:238 lists the starts as "a cue, a vibe key, VIBE, Space". README:257 adds "or a show".
- `test/…/vibes/engine_test.clj:445` says "nor does blackout, which stops every voice", but BLACKOUT now keeps the bed.
- `test/…/subs_test.clj:290` says "Stop is the blackout", which a reader can now confuse with BLACKOUT.
- `.agents/skills/plorer/SKILL.md:69` uses `"#play-btn"` as its example selector; that node no longer exists.

### 12. nit: stale plan text (Read)
Plan §4 says `handlers.vibes` writes `:latch-gen`. Only `wrap-latch-gen` does.

### 13. nit: an older copy the diff adds to (Read)
"`stop-voice`, then dissoc the role" now appears at 6 sites, `engine.clj:388` among them. That's a plan item, not a fix for this branch.

## Checks with nothing to report
- No comments, no private docstrings, no `or` defaults added, no hand-made finite checks.
- No src file pushed past 1,000 lines. The nearest is `events/core.clj`, at 997.
- kondo finds no unused requires or bindings.
- The CSS classes the diff renamed or added are all in use: `.estop-btn-held`, `.estop-hold-bar` and `.blackout-btn-on`; `.transport-btn-active` is still used at `toolbar.clj:226`.
- In src, README and docs, no text is left about BLACKOUT's 1 s hold, ▶/■, or Learn Stop Control.
- E-STOP's words (Esc, the menu, the red button, every cue let go, 1 s to clear, nothing comes back) agree across the toolbar, `dark-status`, the banner, the title bar, now-playing, projectors, keyboard settings, `notice.clj`, README and the docs.
- The renamed tests match what they test. UI assertions after an action go through `ui/wait-for!`, `ui/holds-for!` or `events/flush!` first.

## Copies, grouped
- **The `:estop?` read:** `timing`, `vibes` handler, `engine` ×4, `subs` ×3, `projectors` view (finding 5).
- **The `:blackout?` read:** `timing:90`, `subs:210`, `subs:242`.
- **The dark tail:** `go-dark` and `blackout` (finding 7).
- **The vibe switch:** `switch-to` and `reconcile`'s BLACKOUT branch (finding 6).
