# Shrink review: what it left

**Status:** Future (2026-12-11)   **Last verified against:** cd9ee11f
**Depends on:** none   **Supersedes:** none   **Related findings:** shrink review 00-overview § 3 Phase 4 and "Larger" (read it with `git show cd9ee11f:plans/2026-12-09-shrink-review/00-overview.md`)

## Start here

The shrink review (lenses: deslop, quality-review, architecture-review, clojure-practice, cljfx) landed in two waves; its folder is deleted, readable at `cd9ee11f`. These items were left on purpose. None is started.

- **Needs scorecard and contact-sheet evidence (60 Hz path):** the show clock reading two editor dialogs every tick and `frame_service/cue-render`'s replay logic moving into `timeline/replay.clj` (02 F6); one whole-frame transducer helper for `points.clj` and `shape.clj` (05 F6).
- **Splits with no saving alone:** `timeline/recording.clj`'s overlay spans and `timeline/model.clj`'s take ops into their own namespaces (02 F0), the step before consolidation 04 #2's double-fold merge.
- **IDN projectors saved as `:driver-config`** with a standard `:discover` (04 F3, Q2 (b), not chosen): about −100 lines, needs a rig-file change.
- **kondo rule: `events/handlers` may not require device namespaces** (03 A5): waits for tech-debt/08 phase B to move `input.link`'s pure helpers and `input.osc`'s default mappings.
- **An explicit `:driver nil`** on a projector opens no output (not installed), as before; reading it as IDN would be new light and needs the owner's yes.
- **`callgraph dead`'s internal kind can't see macro expansions:** `scripts/callgraph.edn :keep-public` lists their targets by hand (`review-w2-quality.md` should-fix 1 at `cd9ee11f`).
