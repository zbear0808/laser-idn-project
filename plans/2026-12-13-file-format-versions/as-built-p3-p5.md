# File format versions P3–P5: as built

**Branch:** `file-format-versions/p3-p5`, from master `85213beb` (wave 3, `plans/2026-12-13-alpha-readiness-review/brief-wave3.md`). P1, P2 and P6 aren't built: they wait for grid addressing.

## Commits

| Commit | Phase | What |
|---|---|---|
| `a97df6b8` | P3 pin | `addons-test/udp-addon-datagram-counts-every-and-lit-point-test`: the udp fixture's datagram (`"<thread> 4 2"`), green on the old fixture before it moved to the accessors (contract §6) |
| `41e42c93` | P3 | `:api` required in the descriptor (`pos-int?`, in `#{api/api-version}`); `api/api-version`, `point-count`, `x y r g b`, `blanked-at?`; `X Y R G B` and `blanked?` gone; fixtures `:api 1`, `api2/` back, udp and sample read frames through the accessors; `docs/OUTPUT_DRIVERS.md` :12, §1.1, C-1, the sample driver, §2's `:dark?`, §4.2, §4.4, §4.5 Install, §4.6 |
| `22f7f9cc` | P4 | An unknown effect id is reported under `[:effect id]` ("Unknown effect :acme/mask") and darkens its chain (`apply-effect-chain` → `[]`); `effects/unknown-effect-ids`; Open's and the reopen-at-start notice; a calibration chain with one: an error on the card, not "… skipped" |
| `a3097fa7` | P4 | `unknown-in?` by `reduce`, no seq per chain per frame (*unverified*: no scorecard run in a lane) |
| `bb29a778` | P5 | `safety/normalize` throws, as unreadable, for a zone key outside `:limit :blocked`. `Safety-reviewed: owner all-★ on file-format-versions Q5, 2026-12-13` |
| `91d7c16f` | P3 | `output.api`'s ns docstring: the accessors aren't re-exports |

## Tests run (focused; all green at the end)

- Red first: `api-test` didn't load (`No such var: api/api-version`); `addons-test` 16 failures and 1 error; `effects-test`'s three new tests 8 failures (with a stub `unknown-effect-ids`); `multi-engine-test/unknown-calibration-effect-darkens-the-laser-test` 3 (the card said "keystone skipped"); `menu-file-handlers-test/open-names-unknown-effects-test` 2; `app-startup-test/reopened-show-names-unknown-effects-test` 1; `safety-test/unknown-zone-key-throws-test` 8; `multi-engine-test/unknown-zone-key-goes-dark-test` 2; `rig-file-test/show-zone-with-an-unknown-key-is-unreadable-test` 2.
- Unit: `output.addons-test`, `output.api-test`, `output.driver-test`, `output.recording-driver-test`, `output.sample-format-test`, `output.lsps-test`, `events.core-test`, `events.addons-handlers-test`, `animation.effects-test`, `effects-pin-test`, `effects-coverage-test`, `registry-property-test`, `effects.calibration-test`, `effects.points-test`, `services.frame-service-test`, `services.offline-render-test`, `services.open-sweep-test`, `routing.rig-shows-test`, `routing.rig-test`, `backend.multi-engine-test`, `backend.output-runtime-test`, `backend.engine-wire-test`, `events.menu-file-handlers-test`, `app-startup-test`, `app-logs-test`, `events.recovery-handlers-test`, `state.controller-setup-test`, `animation.safety-test`, `animation.safety-as-before-test` (default seed only), `state.rig-file-test`, `state.rig-store-test`, `events.safety-guard-test`, `animation.test-pattern-test`, `events.projector-handlers-test`, `status.words-test`, `subs-test` and the other namespaces that name `:file/project-loaded`, `docs-test`, `comments-test`.
- Headless UI: `addons-settings-test`, `projector-drivers-test`, `rig-report-test`, `status-bar-test`, `cue-load-test`, `rig-card-test`, `calibration-editor-test`, `safety-editor-test`, `rig-strip-test`, `projectors-layout-test`.
- kondo (`src test scripts`, warning): 0 errors, 0 warnings. Reflection check passed.
- Contact sheets (`debug-output/`, gitignored), `item-zones` cue `[1 0]`: `ffv-p4-known-before.png` and `ffv-p4-known-after.png` are byte-identical. `ffv-p4-unknown-before.png` (an unknown `:acme/mask` on group "Pair"'s effects) matches the known sheet, because the effect was skipped. In `ffv-p4-unknown-after.png` the group's circle and triangle are dark, and the star outside the group still plays.

## Deviations, and why

- **`docs/OUTPUT_DRIVERS.md` :12** doesn't cite "AGENTS.md § Saved Files and Add-ons": that section only arrives with P6. Its words are "From the alpha on, a change that breaks an API 1 add-on raises the number…; until the alpha, API 1 may still change outright" (Q1 A).
- **`backend/multi_engine.clj` `report-skips!`** (not a safety-stage fn) changed with P4. Under Q4 A a calibration chain with an unknown effect is dark, so the old `"keystone skipped"` warning would have been false. The card now gets `[:projector-effects id]` "Its calibration uses an effect this version doesn't have: :acme/keystone, so it stays dark".
- **`app/startup-show`** gives the same unknown-effect notice on the reopen at start, not just at File > Open.
- Open's notice scans `:cue-chains`, `:effect-chains` and `:shows` only. The rig's calibration is this machine's, not the show's, and its card says so.
- `stale-jar-fails-with-its-problem-test`'s stale var is now `api/X`, which this change removes. The no-`:api` case is a new `testing` in it.

## What's left

- **A cue's `:zone-patterns` item with an unknown id is still skipped quietly** (`services/frame_service.clj` `stage-patterns` filters by `zone-stage-effect?`, `frame-service-test/unregistered-cue-stage-item-is-skipped-quietly-test`). Skipping it can't add light beyond the cue without it (invariant 6), but Open's notice says "Cues with them stay dark" for it too. An owner call if it matters.
- An `[:effect id]` entry for an unknown effect stays in output-errors after the effect is deleted from its chain, as a failing effect's does today.
- For the integrator: the allocation scorecard (`projector-frame*`, `normalize`'s `reduce-kv` check) and `SAFETY_PIN_SEEDS=200` for P5.
