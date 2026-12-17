# CDJ follow: the gaps the rekordbox plan left

**Written:** 2026-12-02   **Status:** Proposed (tier 1)   **Last verified against:** `639000ae`
**Stale citations (checked at 5ad5a88d):** the line numbers have drifted (e.g. `sync-connection` is now `events/handlers/djlink.clj:77`; `input/djlink.clj` is 500 lines, so `:527` and `:541` are gone); refresh before building.
**Carried over from:** `plans/2026-11-25-rekordbox-cdj-sync@639000ae` (built and merged at `41a7a5ec`, then deleted), its `00-overview.md` "Still owed" and `02-phases.md` R6. Its hardware checks are manual check H9 (`plans/2026-11-25-manual-checks.md`).

Paths are under `src/laser_show/`. Both gaps run headless against the simulated decks (`input/djlink_sim.clj`).

## G1 · No retry after a connection error

- **Now:** a failed join or a lost network reports `:connection :error` (`input/djlink.clj:527`, `:541`); `handle-status` stores it and clears the decks (`events/handlers/djlink.clj:179-195`). The session stays set, so `sync-connection` (`:115-135`) starts nothing until the switch is turned off and on again.
- **Want:** with the switch on, an error retries on its own after a delay, and stops retrying when the switch goes off or the simulated decks start. Settings keeps saying why it failed.
- **Tests:** `test/laser_show/events/djlink_handlers_test.clj` (an error, then a `:dispatch-later` retry with a new session; none once the switch is off) and a simulated-deck run in `test/laser_show/services/cdj_follow_test.clj`.

## G2 · The follow ignores a deck's `:caps`

- **Now:** a deck carries `:caps {:precise? :metadata? :beats?}` (`djlink/decks.clj:25-36`, whose docstring says the follow reads them), but `show-time/djlink-inputs` (`animation/show_time.clj:459-474`) never does. A deck that sends no position just stays dark, with nothing to say why.
- **Want:** decide what a deck without `:precise?` does (stay dark, or follow its beats), and say so on the deck's row in Settings and in the now-playing bar. Fix the docstring either way.
- **Tests:** `test/laser_show/djlink/decks_test.clj` and `test/laser_show/ui_test/shows_cdj_views_test.clj` with a sim deck added as `{:precise? false}`.

## Later (R6, not sized)

Phrases and memory cues as timeline markers; generic phrase shows for tracks with no show; global BPM from the master deck; two-deck blends (needs a DJM); beat-grid mapping for tempo changes; OneLibrary players when beat-link supports them; TCNet input. Details: `plans/2026-11-25-rekordbox-cdj-sync/02-phases.md@639000ae` R6.

## As built

Nothing yet.
