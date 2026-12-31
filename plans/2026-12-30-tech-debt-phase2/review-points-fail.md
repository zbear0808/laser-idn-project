# Review: `04-points.md`, failure and going dark

**Read:** `git diff tech-debt-phase2/plan...tech-debt-phase2/points`, as merged at `ee4da8581`. Line numbers are that commit's, in `src/laser_show/animation/effects.clj`.
**Ran:** one headless probe on the new `effects.clj` and on the plan branch's, each chain run as a show, a calibration and a test pattern, with reports on and off (`/tmp/points-fail-review/probe.clj`, `new.txt`, `old.txt`; not kept in the repo). No test namespace was run.

No failure lights a laser, and none is silent. One case goes dark that shouldn't, and the same case floods the log in a show.

## Findings

### 1. should-fix: an effect is failed for a count it never meets (`:490` `pairs-after`, `:480` `remade-or-throw`) — *Ran*

After a count change, `pairs-after` makes **every** later effect for the new count, including those behind another count-changing effect. One that can't be made for that in-between count throws, though it would run at a different one.

Input 13 points; `g7` gives 7 points, `g20` gives 20, `f7` can't be made for 7. Chain `g7, g20, f7`:

| | Before | Now |
|---|---|---|
| Calibration, test pattern | lit | dark: "Its calibration failed, so it stays dark: f7 couldn't be made for 7 points" |
| Show, 60 ticks | drawn, no log lines | drawn right, by the one-by-one run, with **60 WARN and 60 INFO** "recovered" lines |

`g7, g13, f7`, where the count returns to the first one, does the same.

- **Why it matters:** § 7 says a chain draws what its effects draw in one chain each, and that a failure is for a "count it meets"; `f7` alone after `g20` works. In a show, `remade` reports `[:effect id]` and the one-by-one run then clears it, so each tick is a first failure with a stack and the 10 s log limit never applies.
- **Reach:** it fails towards dark, and § 4 knows no built-in effect that fails for some counts only. It needs an add-on effect behind two count-changing ones.
- **Fix:** after a count change, make the later effects only up to and including the next frame-op, and the rest when that op has run, for the count it leaves. Each effect is then made again at most once per count it meets, which also removes the repeated remaking § 10 accepts. The unknown-effect check before the run stays as it is.
- **Test:** a case in `effects-static-test/a-chain-makes-its-effects-for-the-count-they-meet-test`: `g7, g20, f7` is `:clean?`, with an empty `output-errors/snapshot`. Today it is red.

### 2. nit: the "couldn't be made for n points" sentence ignores the user's name for the effect (`:485`) — *Read*

It uses the registry's name. `multi_engine.clj`'s `effect-name` prefers the item's own, so every other card message says "Balcony pin" where this says "Corner Pin", and with two pins the card doesn't tell which. It shows only for § 5's row 2 and finding 1.
**Fix:** `(or (phrases/own-name effect) …)`, as `effect-name` does.

## § 5, row by row (*Ran*)

| Row | Show | Calibration and test pattern |
|---|---|---|
| Throws every time for the new count | the rest drawn at 7 points; real cause kept; 1 log line in 60 ticks | dark, "failed at f7" |
| Throws once, then works | drawn; the snapshot is empty after | dark for that frame, the `run-stages` sentence |
| Couldn't be made for the first count | skipped, not tried again | dark, named |
| Unregistered in mid-chain | skipped, no hang | dark, "uses an effect this version doesn't have" |
| Unknown from the start | `[]` | dark, the same sentence |

If row 2's effect fails once on *every* tick, it floods as in finding 1. That is a stub's behaviour, not a finding.

## Also tried, no finding

- **nil, `[]` or `()` in mid-chain:** the later effects are made for 0 points; clean and empty, as before. One that can't be made for 0 points is now named. Before, it wasn't noticed.
- **A vector, number or string in mid-chain:** dark. The card names the effect after the bad one, exactly as the old code did.
- **The op itself throws:** it is named, and the later effects are made for the count they do meet. With `g7, opthrows, f7`, both failures are named.
- **A `StackOverflowError` at the new count only:** caught, dark, named.
- **`f7` before and after a return to a good count** (`ok, g7, f7, g20, f7`): only the one that meets 7 fails.
- **Reports off:** dark in every case that is dark with them on. The decision reads the stage, not the reports.
- **Healing:** once the count is good again, the next frame clears `[:effect id]` and `[:projector-effects id]` and the card reads `:streaming`; when it fails again, it is dark and named again. A show's error clears the same way.
- **An error that never clears:** none found.

VERDICT: land after fixes
