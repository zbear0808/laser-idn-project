# Tech debt, phase 2: the structural fixes

**Status:** In progress (2026-12-30)   **Last verified against:** `c2fa05547`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-30-tech-debt-sweep/00-overview.md` § 2, § 3 (Phase 2), § 5

## Start here

The owner answered every decision of the sweep ★ (D1 to D11, its § 5) and said on 2026-12-30 to go on with this phase, so it goes to master without another ask unless a new decision comes up. **Next is** the five plans of batch 1, then their lanes.

## Batches

`origin/timeline-panel/integration` (another session, 55 files in `src/`) changes the timeline, `offline_render.clj` and the parameter controls. What touches those waits until it is on master.

| Batch | Plan | Items | Waits for |
|---|---|---|---|
| 1 | [01-inputs.md](01-inputs.md) | 2.1 input settings live once · 08 #8 the tempo source · 2.10 a device records what should be open · 2.11 each state field declares when it resets | – |
| 1 | [02-lists.md](02-lists.md) | 2.2 one address for each list, written in one event | – |
| 1 | [03-errors.md](03-errors.md) | 2.3 errors as data, one place for their words, one way to write a file · the file effects out of `events/core.clj` · the settings card's Service field · Settings says when a second window doesn't save | – |
| 1 | [04-points.md](04-points.md) | 2.5 effects after a point-changing one get the real count (D8) | – |
| 1 | [05-playing.md](05-playing.md) | 2.6 one set of rules for playing a show, "any cue start" included (D4) | – |
| 2 | to write | 2.4 one `render-cues` (D5) · 2.7 clip ops' shared rules (D2, D3) · 2.8 take ranges become the time selection (D1) · 2.9 one reader of control values, one live text field | `timeline-panel` on master |

2.4 lands before `plans/2026-12-29-editor-preview` P2, or takes it into account if that has landed.

## Notes for batch 2 and the integrator

- 2.4: `services/offline_render.clj:44` starts a show without the pulse, so an export doesn't fire "any cue start" at its first beat, as a live show will after 05 P1. Fix it with 2.4.
- 02 also takes 03 #5's document stamp on imports (two lines in `events/handlers/ilda.clj`): an import that returns after the same show was reopened must not land in it.
