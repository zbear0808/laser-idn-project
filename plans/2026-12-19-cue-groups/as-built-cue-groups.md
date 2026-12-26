# Cue groups: as built

Lane cue-groups, branch `kept-plans/cue-groups`, from 87db7cc6f. P1 184b19698, P2 b80dd3ea1. Every ★ of the plan's §11 was built as a default taken, not an answer from the owner.

## Re-verified at 87db7cc6f

- The rule sorts all 32 default cues into the four rows, eight each, and the 25 effect cells get §7.2's kinds. `groups-test` pins both.
- Preset ids are unchanged by the renames (`:abstract` is Loops, `:abstraction` is Layered Waves). Bend's effect id is now `:warp`.
- The three default hand vibes had no FX.

## What differs from the plan

- `:move` is split into `:move` (translate) and `:turn` (rotation): the fit table had two rows for one kind.
- A cell holding any effect outside §7.2's table is never picked (a colour filter, Set Hue, a blackout).
- `fill` swaps `:group` for `:from-group`, so a filled vibe handed to a reduced world (the subs, the lint) isn't filled again from cells it doesn't have.
- `fill` isn't memoized. On the default show it took 0.5 ms and a HIT press 1.0 ms, in a throwaway probe on a busy machine (other lanes' JVMs), so *unverified* as a latency figure. Nothing on the show clock calls it: `current-id` and `edited-id` read the saved vibe. The subs fill once per change, and not when an effect is switched on or off.
- The card says "Rings  · auto", not "Auto · Rings", which would repeat the name. "Auto · Rings" is beside Make Editable, above the picker.
- **A group vibe takes no tap reaction and no Morph** (they are written to its FX): the Vibes tab's Tap reactions menu and Perform's Add Morph are disabled for it until Make Editable. The default show's vibes are group vibes, so this is new there.
- Its lint says "file it in another group" where a hand vibe's says "take it out".
- FLASH's fastest intensity cell reads a period in seconds at 120 BPM, and skips a cell with no period (a tap reaction's envelope).

## Tests

Focused namespaces only, on a machine other lanes were using. All green on the last run of each:

- unit: `vibes.*` (groups, library, engine, engine-fuzz, reactions, faders, refs, rotation, watchdog), `subs.vibes`, `events.handlers.vibes`, `events.grid-handlers`, `events.show-lock`, `events.history-handlers`, `events.routing-contract`, `events.dark-contract`, `events.menu-file-handlers`, `views.vibes-desc`, `state.persistent`, `state.examples`, `services.open-sweep`, `app-startup`, `docs`, `comments`, `or-defaults`. The engine fuzz walk has a fifth, group vibe and a set-cue-group step; run at 12 seeds.
- UI: `grid`, `vibes`, `perform`, `perform-learn`, `menu-bar`.
- kondo clean on `src test scripts` and `dev`.

Red runs: P1's are in its commit. P2's tests were written before its code but not run against the old code, where they can't compile (`library/new-group-vibe` is missing).

## Contact sheets

In `debug-output/` (gitignored), a row per HIT and ACCENT cue with the vibe's FX on, beats 0 to 8:

- before: `cue-groups-before-Shapes.png`, `-Lines.png`, `-Rings.png`: four HIT cues and one ACCENT each, in their own colours.
- after: `cue-groups-after-Blank.png`, `-Shapes.png`, `-Rings.png`, `-Lines.png`: eight HIT cues each. Hue Scroll turns the coloured ones through the hues and leaves the white accents white; Throb pulses their size. Blank is red and rocks; the Box, Triangle, X and Diagonal corners meet the picture's edge as they turn, and the Cone and Bullseye look still, as §7.3 expects.

## Left

- The integrator: the full suites and the 200-seed `VIBE_FUZZ_SEEDS` sweep.
- `docs/images/vibes.png` still shows a hand vibe, which is still a true picture of one.
