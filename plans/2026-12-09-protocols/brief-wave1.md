# Brief: protocols wave 1 (four lanes)

Shared context for the four wave-1 lanes. The owner answered every ★ on 2026-12-12 (`00-overview.md` § Decisions, "Answered"), the safety-stage ones included, and added one rule: **abide strictly by the specifications** (`00-overview.md` §7.7). Read §7 and §8 of the overview, then your phase file, before you edit.

## Lanes

| Lane | Worktree (`/Users/zubair/Documents/github/laser-idn-worktrees/…`) | Branch | Steps | Plan |
|---|---|---|---|---|
| `p1-ilda-export` | `protocols-p1-ilda-export` | `protocols/p1-ilda-export` | S8, S9, S10 | `01-phase-p1-midi-osc-ilda.md` §7.5, §8, §10 |
| `p2-smpte` | `protocols-p2-smpte` | `protocols/p2-smpte` | S1–S9, C1–C3 | `02-phase-p2-smpte-timecode.md` |
| `p3a-codecs` | `protocols-p3a-codecs` | `protocols/p3a-codecs` | P3a-1, P3a-2, P3a-3 | `03-phase-p3-dmx-artnet-sacn.md` §7.1, §7.3, §8 P3a |
| `p5a-raster` | `protocols-p5a-raster` | `protocols/p5a-raster` | P5a steps 1–3 | `05-phase-p5-raster-ndi-citp.md` §7, §8 P5a |

All branch from `protocols/plan` (the plan files live there). Files each lane owns: its row in `00-overview.md` §10 (and its phase file's §10). Shared files (`events/core.clj` effects, `events/handlers.clj` routing, `state/domains.clj`, `state/history.clj`, `state/persistent.clj`, `views/tabs/settings.clj`, `.clj-kondo/config.edn`, `test_support/contact_sheet.clj`): add only your lines, in your own function or map entry; the integrator resolves the merge. `p3a-codecs` owns the kondo `ns-groups` entries for `dmx/`; `p2-smpte` owns the `device-io` entries for `input.ltc`, `input.timecode-hub`, `input.midi-clock`.

AGENTS.md rows (directory table, type-hint dirs, Outside Oracles) are the integrator's: put the exact text under "Requests for other lanes".

## Specifications (owner's rule, overview §7.7)

- Get the spec itself, and name its edition and where you got it in the as-built note and the contract doc: Art-Net 4 (`https://art-net.org.uk/downloads/art-net.pdf`), ANSI E1.31 (ESTA TSP, the current edition; the plan's P3a-1 checks 2025 vs 2018), ILDA IDTF rev 011 (`docs/ILDA_IDTF14_rev011.md` in the repo), SMPTE ST 12-1 (paywalled: EBU Tech 3097 and ITU-R BR.780-2 are free; libltc is a secondary source, named as such), MIDI 1.0 Detailed Specification with the MTC and MMC parts (midi.org).
- Keep downloaded spec files in `/Users/zubair/Documents/github/laser-idn-worktrees/specs/` (shared by the lanes, outside every repo, not the temp folder). Don't commit a spec whose licence doesn't allow it.
- Each spec constant cites its section in the one comment AGENTS.md allows. Every SHALL/MUST that binds the app gets a test named after the clause; a SHOULD not followed goes in the contract doc with the reason. Received data that breaks a MUST is dropped and counted, never fixed up. Where the spec prints an example or table, that is a test.
- Where the spec is silent, ambiguous or unobtainable: write the case in your as-built note, take the conservative reading (refuse, or dark), and list it under "Questions for the owner". Never invent wire behaviour.

## Safety

`p1-ilda-export` S9 makes `multi-engine/projector-frame` public (Q-PR-1-e ★, owner's yes): visibility only, no change to what it computes; its commit carries `Safety-reviewed: owner took Q-PR-1-e ★ 2026-12-12; visibility only`. Any other change to a safety-stage file (AGENTS.md § Safety Stage) is out of scope for wave 1: stop and report.

## Checks

Focused namespaces only (`clj -M:mac-arm:test -n <ns>`, a headless UI namespace with `clj -M:test-ui:mac-arm:test-ui-headless -n <ns>`), kondo `--lint src test --parallel --fail-level warning`, `clj -M:mac-arm:reflection` when you touch a type-hinted dir. Another integration (param-automation) shares the machine: no full suites, sweeps above the default seeds, `^:timing` tests or benchmarks. Frames: `p1-ilda-export` S9 and `p5a-raster` step 2 put contact sheets before and after in the as-built note.

## As built and report

- As-built note: `plans/2026-12-09-protocols/as-built/<lane>.md` on your branch (commits, tests run with results, the spec editions used, deviations and why, what's left).
- Reply under 3,500 characters: commits (hash, subject); tests and results; deviations; requests for other lanes; questions for the owner.
