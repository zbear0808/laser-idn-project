# A built-in timeline show

**Status:** In progress (2026-12-28; owner: all ★)   **Last verified against:** 5eb90846d
**Depends on:** none   **Supersedes:** none   **Related findings:** none

Tier 1: content in the existing show format, no new saved key, event or state. **Next is** the owner's answers (B1 to B3), then one phase on `builtin-show/build`. Paths are under `src/laser_show/` unless they start with another top folder.

**Now.** The app starts, and File > New opens, on `resources/default-show/`: 32 cues, an effects grid, 4 vibes and `:shows {}` (`content.edn:6943`). So the Shows tab says "No shows yet" (`views/components/show_table.clj:549`) and there is no timeline to play or learn from. None of the 8 examples (`state/examples.clj:12`) is meant to hold one either: they are BEYOND cue pages. Shows already load, normalize and save with the document (`state/persistent.clj:295`, `state/domains.clj:498`), so only content is missing.

**The show, "First Light".** 64 bars, 256 beats (2:08 at 120 BPM), played once and then dark. NEW `dev/laser_show/builtin_show.clj` holds the score as data; `(show)` builds it with `shows/new-show` (`timeline/shows.clj:65`) and `model/apply-op` (`timeline/model.clj:1290`) with fixed ids, and `(default-show!)` writes it through `default-show/export!` (`dev/laser_show/default_show.clj:71`), keeping the cues, effects and vibes.

| Beats | Section | Draws | Shows off |
|---|---|---|---|
| 0–32 | Intro | one slow Layered Waves look, All | a fade-in drawn as automation |
| 32–63 | Build | lines on Left, then Right, then both; 63–64 dark | targets, shorter and shorter clips |
| 64–128 | Drop | beam fans on Odd/Even, circles on Center | a folder with a track effect (Hue Shift) |
| 128–160 | Break | one Loops look, Reveal drawing it on | Reveal, a modulator |
| 160–191 | Build 2 | the first build, turned (Rotation); 191–192 dark | copied clips with an effect |
| 192–256 | Drop 2, outro | both drops' layers, fading out over the last 16 | the Intensity fader's curve |

Clip example: `{:op :add-clip :clip-id #uuid "…" :track-id #uuid "…" :preset-id :beam-fan :start 64.0 :length 4.0 :params {…}}` → an item with `:timeline/start 64.0 :timeline/duration 4.0` on that track.

**Rules.** Targets are only All and the automatic groups (`routing/rig.clj:111-115`), so it plays on one laser or many; never `:crowd` or a custom group. No Sync, controls or strobing: nothing blinks faster than once a beat. Every clip is lit somewhere in its span. The safety stage isn't touched.

**Tests.** NEW `laser-show.state.builtin-show-test` on `@persistent/default-show`: `ships-one-named-show-test`; `targets-only-automatic-groups-test`; `every-clip-draws-test` and `dark-only-where-meant-test` (`offline-render/cue-ticks`, `services/offline_render.clj:138`, on rigs of 1, 2 and 4 lasers: lit each bar, dark at 63.5, 191.5 and after 256); `fits-the-frame-budget-test` (no sent frame over the fit guard's point limit at 30 kpps). NEW var `laser-show.ui-test.shows-tab-test/built-in-show-plays-test`: File > New, double-click its row, it plays. Already there: `persistent-test/default-show-round-trips-test`; the other UI tests mount their own starter (`test/laser_show/ui_test/fixtures.clj`), so "No shows yet" stays tested. `dev/jar_smoke.clj:70` also compares `:shows`. A contact sheet per section (`cue-sheet!`, 1 and 4 lasers) goes to the owner before landing; README § Timeline Shows gains a line, and `plans/2026-11-25-manual-checks.md` a run on a real laser.

**Out of scope.** Music: the app plays no audio. Generating shows from a track. A tutorial overlay.

## Questions for the owner

- **B1. Where does it live?** (a) ★ In the default show, so it is in the Shows tab at first launch and after every File > New, beside the 32 starter cues; the cost is one row to delete when you start your own project. (b) Only under File > Open Example, which keeps new projects clean but few will find it. (c) Both, at the cost of two copies to keep the same. Blocks the test fixtures.
- **B2. Whose tempo?** (a) ★ The app's BPM, so TAP or Link fits it to whatever music is on; it can't follow timecode until you lock a tempo. (b) Locked at 128, which looks the same every time but ignores TAP. Blocks the score's speeds.
- **B3. What is it made from?** (a) ★ The app's own presets and effects, which makes a small, readable example with no licence question. (b) The 32 starter cues, a richer look sooner, but they come from BEYOND's stock content, whose licence isn't settled (`resources/examples/SOURCES.md`), and some carry thousands of lines of keyframes. Blocks the score.

Reply all ★, or name the ids you'd change.
