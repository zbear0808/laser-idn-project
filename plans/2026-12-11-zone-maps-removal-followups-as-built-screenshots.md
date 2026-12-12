# Zone maps removal follow-ups: as built, lane A (screenshots)

**Status:** Done (2026-12-11)   **Branch:** `zmr-followups/screenshots`   **Item:** 1 of `plans/2026-12-11-zone-maps-removal-followups.md`

## What changed

- `docs/images/zone-groups.png` (1600 × 1000, as before): the Zone Groups tab with Left selected, its lasers Stage Left, Truss Center (split) and Stage Right, used by 1 cue. The ZONES AND MAPS panel is gone; the show default target sits under the tab's header, as the app now draws it.
- `docs/images/perform.png` (1600 × 1000): the Perform tab, Shapes vibe, HIT held (`:vibe/press` with `:src :pad`) on the circle, which carries an Alternate zone pattern over Left and Right; the ZONE PATTERN pads below, no ZONE MAP row. The preview grid shows Master and the three lasers: Stage Left whole and the left half of Truss Center lit, Stage Right dark, the pattern at its first step.
- `README.md`: unchanged; its alt text at both image lines already fits.

## How it was shot

A REPL of this worktree's own (`:mac-arm:dev:laser-show:repl:test-ui-headless`, rig file and add-ons in a temp folder), `(laser-show.app/start-test! (laser-show.test-support.starter/starter-state))`, the main stage set to 1600 × 1000. Three projectors added with `:projectors/add-manual` at `127.0.0.1`, each on the port of an `idn-mock.receiver` fake DAC, `[:rig :order]` set to Stage Left, Truss Center, Stage Right. Row A's four HIT cues got an Alternate zone pattern (`zone-patterns/preset-instance :alternate :cue`, zones `[:auto/left :auto/right]`), and the line at `[7 0]` targets `:auto/left`. The show clock was started and Stream pressed: frames went only to the loopback fakes. Screenshots with plorer's `shot!`; then streaming stopped, `stop!`, the fakes stopped, the REPL killed. No WARN or ERROR in its log.

## Deviations

- The test starter show (`test-support.starter`), not the default show (`resources/default-show/`): the old shots (the Shapes and Lines vibes, HIT over row A's shapes) came from the test starter, and `vibes.png` beside them still shows it.
- The old status bar's "Playing: ♪ Night Drive" and the extra cues in the old Perform preview are not reproduced: no library show was made.
