# 20. Safety guardrails and throttling

**Status:** Review, no decisions yet   **Last verified against:** 0bb4814d (read at `d37a9449`; the four commits since touch no safety file)
**Verdict:** ADAPT   **Confidence:** Medium   **Effort if done:** S (≤ half a day)
**In one line:** The safety stage is real: it runs last, fails closed and is the same for every driver. No agent rule mentions it. Add a narrow "ask first" list and a warn-only CI check, drop throttling, and keep the calm tone.

## 1. The idea, for this repo

There are no strobes or LEDs here. The laser equivalents are where light may go (safety zones), what reaches the wire (the sanitizer), power (brightness caps), scan speed (no static beams) and flash rate (the Strobe reaction). The practice question: could an agent loosen one during a routine change unnoticed?

## 2. What already exists (file:line)

| Limit | Enforced at |
|---|---|
| Safety zone: lit lines cut at the limit and blocked areas | `animation/safety.clj:269-286`, run last by `guard-safety` (`backend/multi_engine.clj:133-149`) for the show (`:237-239`) and the test pattern (`:166-177`). An unreadable zone throws (`safety.clj:62-81`), and the laser sends an empty frame. `edge-dwell` stays 1 until a real projector is checked (zones 03 §9) |
| No NaN, nil or lit first sample | `idn/frame_rules.clj:19-31`, in every engine loop just before `:send-frame!` (`backend/streaming_engine.clj:531-535`); after an error, an empty frame (`:562`) |
| A live zone grows only after a yes; the show lock refuses growth | `events/safety_guard.clj:62-71, 299-310`; `events/show_lock.clj:188-195` |
| Scan rate 1 000–100 000 pts/s | `idn/stream.clj:551-568`, `output/driver.clj:346-362`. No guard on beam speed or a static beam |
| Below 20 fps: fewer points, then dim if allowed | `animation/fit_guard.clj:19-44`. This guards flicker; dimming is off by default |
| Test pattern at most 50 % | Only the handler (`events/handlers/projector.clj:962-966`) and the slider (`views/tabs/projectors.clj:641-642`). The engine reads it unclamped (`multi_engine.clj:75, 171`); grep finds no test pinning 50 % |
| Flash rate | Nothing. Identify flashes at 2 Hz (`animation/test_pattern.clj:16-18`). The Strobe reaction is a ⅛-beat square wave while FLASH is held (`vibes/reactions.clj:80-84`): about 17 Hz at 128 BPM |

**Bypasses: none found.** Every engine comes from `output_runtime.clj:155-168` → `multi_engine.clj:305-318`, with one frame provider for IDN, LSPS and add-ons. Drivers get only clipped, sanitized frames (`docs/OUTPUT_DRIVERS.md:136`, C-1; tested at `streaming_engine_test.clj:439`). Add-on jars can't ship `laser_show/` namespaces (`output/addons.clj:184-211`). "Driver threads never send new lit content" (C-11, `:146`) is only a contract, because an add-on is trusted code in the same JVM.

**Invariant tests** all run in CI's `:test` job (`build-and-test.yml:228`): `animation/safety_test.clj:160-252` (seeded), `backend/multi_engine_test.clj:501-552` (fails closed), `idn/frame_rules_test.clj:38`, `engine_wire_test.clj:170-215`.

**Already deferred:** audience limits (a brightness cap, a minimum scan speed, no static beams), D-31 (`plans/2026-11-19-zones/00-overview.md:95`). A limit of 3 flashes per second is only a design idea (`plans/2026-11-21-live-performance-ux/designs/10-round2-catalogue.md:24`). The real-projector check is unticked (`plans/2026-11-25-manual-checks.md` H1, P1).

**Agent rules on safety: none.** `.github/copilot-instructions.md` never mentions the safety stage. `next-plan` ranks safety first (`SKILL.md:50`). The app-repl "Ask first" section covers laser output (`SKILL.md:113-116`), not code.

## 3. Evidence of need

These were checked by running `git log` and grep. Nothing ran in a JVM.
- **No incident so far.** `safety.clj` and its test changed once (`fa15044c`), `frame_rules.clj` and its test once (`645da700`), and `guard-safety` twice (`df65be49`, `dba29bbb`). `edge-dwell`, the scan-rate bounds and the 50 % ceiling haven't changed since they were set. No `safety_guard.clj` commit loosened it: one moved a helper, and two narrowed what an Allow permits (`26350ca9`, `05e76f6a`). `a3bec4c3` deleted two tests along with the code they covered, and its message says where the coverage moved.
- **Volume is the risk.** November had 694 commits, 152 of them on 2026-11-25, all under the owner's name. A loosened tolerance or seed count in `safety_test.clj` would pass CI, and nothing would flag it.
- **The user decided the stage's trade-offs** (D-28, D-29, O2–O4, Q-Z1-5). That doctrine is in plans and docstrings, not where agents look first.

## 4. Cost and risks here

- A broad fence stalls work. Since 2026-11-20, `show_lock.clj` changed in 20 commits and its test in 42, mostly for events unrelated to safety. Keep the list narrow.
- Agents write trailers too, so a trailer check shows the change but doesn't stop it. It becomes a gate only with PR merges (19).
- "Agents never touch the limits" can't be enforced: agents have full write access and are how the one developer works.

## 5. Recommendation

**Safety guardrails for agents: ADAPT (S).**
1. Add a "Safety stage: ask first" section to the main agent instructions:
   - Files: `animation/safety.clj`, `idn/frame_rules.clj`, `events/safety_guard.clj`, `guard-safety` and `projector-frame` in `multi_engine.clj`, the sanitize call in `streaming_engine.clj`, and their tests.
   - Invariants: the zone is the last stage, every driver gets sanitized frames, and a failure goes dark.
   - Free: tightening, new tests, and refactors that leave safety assertions alone.
   - Needs the user's yes: a limit's value; a safety test's expected value, tolerance or seed count; deleting a safety test; moving a stage; anything that lets light reach somewhere new.
   - When a safety test fails: fix the code, or stop and report.
2. Add one warn-only CI step: if a change touches those paths and no commit has a `Safety-reviewed:` trailer, annotate it. Share the step with 07's `Oracle-change:` fence.
3. Pin the 50 % test-pattern ceiling with a test, and clamp it in `engine-inputs` too.

Skip CODEOWNERS and branch protection.

**Audience limits and a flash limiter: DEFER.** These are product calls the user has already deferred (D-31). Revisit them for the first rig with an audience scanner or the first public show, putting them in `guard-safety` with property tests.

**Throttling: DROP.** One user, no tags, and `release.yml:3-6` runs only on a hand-made release. Reconsider if other people install releases.

**Over-fencing and doctrine: KEEP.** The six instruction files (692 lines) contain no all-caps NEVER, ALWAYS, MUST or DO NOT. Lowercase "never" appears 10 times and "must" 6, mostly with a reason (`app-repl/SKILL.md:46`). The app-repl "Ask first" section is two well-judged bullets. Lineage is strong: plan headers, as-built notes and decision ids. Write item 1 with its "free" list so agents stay bold elsewhere on the output path.

## 6. Overlaps
- 05: its tier-2 path list includes safety; keep one list.
- 07: same fence and trailer, for outside fixtures.
- 08: an end-to-end "the zone holds on the wire" property test belongs there.
- 19: PR merges would turn the warning into a gate.
