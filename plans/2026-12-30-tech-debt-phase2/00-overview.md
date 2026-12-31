# Tech debt, phase 2: the structural fixes

**Status:** In progress (2026-12-30)   **Last verified against:** `c2fa05547`
**Depends on:** none   **Supersedes:** none   **Related findings:** `plans/2026-12-30-tech-debt-sweep/00-overview.md` § 2, § 3 (Phase 2), § 5

## Start here

The owner answered every decision of the sweep ★ (D1 to D11, its § 5) and said on 2026-12-30 to go on with this phase, so it goes to master without another ask unless a new decision comes up. **Batch 1 is built, reviewed and landed** (`as-built-<lane>.md`, `review-*.md`). `timeline-panel` is on master, so **next is** batch 2's plans, starting from the notes and leftovers below.

## Batches

`origin/timeline-panel/integration` (another session, 55 files in `src/`) changes the timeline, `offline_render.clj` and the parameter controls. What touches those waits until it is on master.

| Batch | Plan | Items | Waits for |
|---|---|---|---|
| 1 | [01-inputs.md](01-inputs.md) | 2.1 input settings live once · 08 #8 the tempo source · 2.10 a device records what should be open · 2.11 each state field declares when it resets | – |
| 1 | [02-lists.md](02-lists.md) | 2.2 one address for each list, written in one event | – |
| 1 | [03-errors.md](03-errors.md) | 2.3 errors as data, one place for their words, one way to write a file · the file effects out of `events/core.clj` · the settings card's Service field · Settings says when a second window doesn't save | – |
| 1 | [04-points.md](04-points.md) | 2.5 effects after a point-changing one get the real count (D8) | – |
| 1 | [05-playing.md](05-playing.md) | 2.6 one set of rules for playing a show, "any cue start" included (D4) | – |
| 2 | to write: nothing holds it up now | 2.4 one `render-cues` (D5) · 2.7 clip ops' shared rules (D2, D3) · 2.8 take ranges become the time selection (D1) · 2.9 one reader of control values, one live text field | `timeline-panel` on master |

2.4 lands before `plans/2026-12-29-editor-preview` P2, or takes it into account if that has landed.

## Notes for batch 2 and the integrator

- 2.4: `services/offline_render.clj:44` starts a show without the pulse, so an export doesn't fire "any cue start" at its first beat, as a live show will after 05 P1. Fix it with 2.4.
- `plans/2026-12-30-tech-debt-sweep/13-deslop-findings.md` (from `deslop-followups/build`) § 1 has three more bugs for batch 2: Insert Silence and Delete Time don't move take spans, Consolidate of one clip shifts its content, and a rekordbox track of unknown length reads as 0. That branch also edits `timeline/{automation,model}.clj` and three tests.
- **The show file stays atomic-only** (changed 2026-12-30, after the `errors` lane started): Save is refused with a clear message where the file system can't move a file in one step, as today. The rig, settings and exports keep or get their fallback. This overrides 03 P3's row; the deslop session reports the owner took this recommendation.
- 02 also takes 03 #5's document stamp on imports (two lines in `events/handlers/ilda.clj`): an import that returns after the same show was reopened must not land in it.

## Lanes, batch 1

Each lane builds one plan, whose last section says what it owns, from `tech-debt-phase2/integration`. Merge order: `errors`, `lists`, `points`, `playing`, `inputs`.

| Lane | Plan | Look out for |
|---|---|---|
| `errors` | 03 | **P2 first**, in commits of its own, so `events/core.clj` settles early; then P1, P3, P4, P5 |
| `lists` | 02 | plus the document stamp on imports (above). The slot-to-key change in the tests is one commit |
| `points` | 04 | A safety-stage change: build, scorecard, contact sheets and TLC. The integrator runs the reviews, the sweeps and the timing probe |
| `playing` | 05 | Record counts as playing by hand; hand show A doesn't come back after BLACKOUT when B is played |
| `inputs` | 01 | P5's rows for E-STOP, BLACKOUT and the test pattern keep what New and Open do to them today. An input the user disconnected by hand stays disconnected |

**A file another plan also names:** make only your plan's edit there, small, and list it in your as-built note. Never reformat or reorder it.

**Tests:** `clj -M:warm` for the edit loop, `--stop` when you finish. UI namespaces in a fresh JVM, kondo and the reflection check go behind `lockf -k /tmp/tech-debt-phase2/slot.lock`, as 16 GB is shared with other sessions. A probe never uses the `:test` alias without `-n`. Kill only what you started, by pid.

**As built:** `as-built-<lane>.md` in this folder.

## Left over from batch 1

- An effects-only solo FLASH that silences everything playing leaves the app counting as stopped: a MIDI Clock or MMC Stop is then ignored, and FLASH up lights the bed (`review-playing-4.md`).
- After Stop or BLACKOUT, an effects-only solo FLASH as the very first vibe press since launch or Open lights the bed when let go (N1 there).
- In a show, one effect that fails on one zone's frame and works on another's logs a failure and a recovery each tick (`review-points-2.md`).
- Two keys on one effect cell: the first release still ends it.
- Unverified on hardware: LTC and MIDI reconnecting (`plans/2026-11-25-manual-checks.md` H31), and OSC on a busy port on Windows and Linux.
- What batch 1 changed for the user after the owner's answers: Stop lets go of FLASH and a held VIBE, as BLACKOUT does, so FLASH's own cue waits for its next press after Play.
