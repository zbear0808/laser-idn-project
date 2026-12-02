# 05. Expected-pain planning

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** The repo already puts its rigor on the right surfaces, by habit. Write the habit down as three tiers with a tier-2 list based on paths, add one compatibility question, and treat tests pinned before the change as the "frozen contract", not Malli.

## 1. The idea, for this repo

DMX protocol → IDN and LSPS v1. Timeline serialization → the project zip, `rig.edn` and migrations. USB lifecycle → driver and engine lifecycle. Agents write the code, so rework inside the repo is cheap. What stays expensive is anything outside the repo: users' files, add-on jars, LSPS bridges, plugin files, and the beam.

## 2. What already exists (file:line)

- `.agents/rules/planning-guide.md:13-54`: one template for every plan. It says nothing on when to skip a plan or on saved or wire formats (checked with grep).
- `.agents/skills/next-plan/SKILL.md:35` says "the planning guide says it needs a plan before work". The guide doesn't say that.
- Informal tiers exist. `plans/2026-11-13-keyboard-focus-window-lifecycle/00-overview.md:57` lists "Smaller output fixes that don't need a plan". Reactivity page 14 (`385b6bac`) says "No plan page was written before implementation; the design brief … recorded here".
- The third-party surfaces have contract docs: `plans/2026-11-19-output-drivers/01-driver-contract.md:4` and `plans/2026-11-24-plugins/01-plugin-api.md:3`. The plugin doc's invariants are written as tests (§10).
- Tests pin the contracts:
  - LSPS byte for byte (`test/laser_show/output/lsps_test.clj:74-87`); IDN bytes (`test/laser_show/backend/idn_stream_test.clj:216`).
  - The add-on API version (`src/laser_show/output/api.clj:24`).
  - An old-show golden (`test/laser_show/routing/legacy_shows_test.clj:149-181`), committed in `64fab99d`, before the format change `76b77902`.
  - Idempotent migrations (`test/laser_show/state/migration_test.clj:171`, `:334`).
  - Round trips (`test/laser_show/state/persistent_test.clj:209`), and every save is read back before it replaces the file (`src/laser_show/state/persistent.clj:466-471`).
- There is no Malli or spec. The checks are hand-written and tested (`persistent.clj:105-147`, `output/driver.clj:78`).

## 3. Evidence of need

Checked with git: since 2026-11-01, 37,752 lines of plan Markdown were added, against 61,435 lines in src/ and 75,549 in test/. 139 of 590 non-merge commits touch only `plans/`.

- **Low-pain work, full plan.** `timeline-rework/10-detail-panel-size.md` (`779b0cf8`): 125 lines, all sections, for a "~2 h" session-only panel height (`70e049ef`). Only §1 (a corrected diagnosis) and §8 (tests) earned their place.
- **Rigor spent on an assumption nobody checked.** `timeline-shows/04` §4.3/§7.1 planned a migration of old timeline cells. It was merged 25 minutes after the plan was committed (`9fda9058` → `991e69b3`). Then it was reverted (`354f98b1`, 819 lines deleted), because the owner wanted no backward compatibility (`f1342734`). Nothing in the plan had asked him.
- **Under-planned high-pain work: hardly any.** The later bugs I found there were in planned areas: `5ccb2f34` (IPv6 projector ids didn't read back, so Save refused), `1367ecc1` (Undo lost a group only the rig defined), `6aad841f` and `78650a43` (engine and IDN lifecycle). Audits, fake-DAC rules and round-trip tests caught them, not prose.

So the "catastrophic rework" half has no evidence here, and the "over-specified minor work" half has some.

## 4. Cost and risks here

- S: about 20 lines in the guide, one line in `next-plan`, and a pointer in `.github/copilot-instructions.md`.
- Agents may call their own work tier 0. Fix: tier 2 depends on which paths a change touches, and tier 0 still needs a test.
- Freezing early would slow an owner who breaks old files on purpose. Fix: the plan asks him.
- Skip Malli (a new dependency that duplicates tested checks), required state diagrams and "scratch storage".

## 5. Recommendation

Add "How much plan" to the planning guide:

- **Tier 0, no plan.** CSS, labels, layout, session-only UI state, a one-handler bug with a repro. Write a failing test first and give the reason in the commit message.
- **Tier 1, a brief of 40 lines or fewer.** The repro, the files, the rule to keep and named tests, then "as built". Reactivity page 14 has this shape.
- **Tier 2, the full template plus a contract.** Use it when a change touches:
  1. saved files: `persistent-state-mapping` (`persistent.clj:52-90`), `state/rig_file.clj`, `state/migration.clj`, and `[:config :input :trigger-map]` (`domains.clj:301`). Its saved actions are `{:type …}` maps, not event keys (`persistent_test.clj:476`);
  2. wire formats: `idn/stream.clj`, LSPS v1 (`docs/OUTPUT_DRIVERS.md` §3);
  3. third-party APIs: `laser-show.output.api`, the driver map, `laser-show-addon.edn`, the plugin API;
  4. the driver and engine lifecycle: open, send, close, stop, config resend;
  5. safety: safety zones, BLACKOUT, show lock, audience gating. Here the cost of a mistake is harm, not rework.
- **Tier 2 opens with one question to the owner:** "Must files, add-ons or bridges made before this change still work?"
- **The frozen contract here** has three parts:
  - a contract doc with EDN or byte examples;
  - a pin committed before the change: a byte test, a golden recorded first (as `64fab99d` was), an old-file fixture with an idempotent migration test, or a round trip;
  - a version that goes up on a breaking change (`api-version`, the LSPS version byte).
- Fix `next-plan/SKILL.md:35` so that only tier-2 "design only" items need a plan first.
- **Triggers to tighten later.** At the first public release, which the plans still call "before release" (`plans/2026-11-25-manual-checks.md:24`), saved-file changes should need a migration by default. When the first outside add-on appears, an `api-version` bump should need a deprecation note.

## 6. Overlaps

- Spec-first / frozen specs: the contract docs above.
- Golden and characterization tests: `legacy_shows`.
- Instruction discoverability: every harness has to see the tier list.
- Safety review: tier-2 item 5.
