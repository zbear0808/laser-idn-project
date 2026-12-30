# Verify 5: routing, animation, timeline, vibes, services

**Status:** Review (2026-12-30)   **Last verified against:** 120e3daba (`src/` and `test/`)

64 different breaks of `src/` in a scratch copy, each against up to 11 namespaces with nothing deleted, so a row below says which tests went red. "Red alone" means only the test that would go caught the break.

## 1. Verdicts

| Id | Test | Verdict | |
|---|---|---|---|
| **Report 08** | | | |
| F1 | `fan-out-is-contributions-for-every-laser-test` | **row first, and not the proposed `src/` change** (§ 2.1) | *Ran* |
| F1 | `fold-tables`, `example-a-alternate…`, `copy-is-drawn-once…`, `plan-points-equal…` | confirmed: none was red alone in 15 breaks of `compose` | *Ran* |
| F2 | `groups-of-is-refs-for-test`, its loop and walk | confirmed (§ 2.6 corrects the reason) | *Ran* |
| F3 | `restart-request-keeps-pulses`, `timeline-cue-stops-at-end`, `locked-tempo-ignores…` | confirmed. A Stop handler that clears the presses is caught by `engine-fuzz-test` too | *Ran* |
| F4 | `deep-copy-item-test` | confirmed | *Read* |
| F5 | `middle-policy-test`, both tables | confirmed: `fold-holds-…` red on every wrong policy | *Ran* |
| F6, F7 | labels, lists, near-copies | confirmed | *Read* |
| F8 | the six examples | confirmed. The pin leaves out `:reroute`, but other tests name it | *Read* |
| F9 | `ref-entries-unchanged-test`, `projector-multi-zone-concatenation-test` | **row first**: each is the other's only cover for one rule (§ 2.5) | *Ran* |
| F9 | the other five | confirmed | *Read* |
| **Report 09** | | | |
| F1 | `spans-are-the-items-the-pass-writes-test` | confirmed | *Read* |
| F2 | `zone-stage-reach-answers-test` | confirmed **with its own row first**: the unregistered effect was red alone in 3 breaks. The row needs `:table {… :crowd}` in it, and both `cell?` and `fx?`. Also red alone when only the lint's words counted a Reroute's `from`; I let that go, since the lint and the rule share `stage-reach` | *Ran* |
| F3 | `starter-and-unseen-slot…`, `undone-learn…` | confirmed | *Read* |
| F4 | `capture-playing-at-the-shows-beat-test` | **refuted** (§ 2.2) | *Ran* |
| F4 | `capture-the-windows-end`, `capture-empty-window`, 4 lines of `transport-stop-still…` | confirmed | *Read* |
| F5 | the three audience-group examples | confirmed: the walk was red in all 7 breaks of `groups-of` that changed a crowd laser's groups. A stale laser order is held by `refs-for-is-cached…` and `lint-names-the-automatic-group…` | *Ran* |
| F6 | `a-late-input-before-a-wrap…` | confirmed: never red alone in 5 breaks. For one of them only `stamp-examples-test` stood beside it, so keep that | *Ran* |
| F7 | labels | confirmed: `lint-effects-only-role…` and `lint-reaction-on-an-unbound-role…` hold most of the kinds' roles | *Read* |
| F8 | `plays?-examples`, `lane-items-dont-play`, `audition-of-a-missing-take…` | confirmed, with its row for `:fx?` | *Read* |
| F9 | `other-roles-untouched-test` | **row first** (§ 2.3) | *Ran* |
| F9 | `released-once`, `hit-doesnt-tap…` | confirmed: the walks caught both, a session that is stopping too | *Ran* |
| F9 | `same-input-same-output`, `hit-skips-the-tap-when-the-setting…` | confirmed | *Read* |
| F10 | `tick-carries-each-cues-step-test` | confirmed. Lost: that a playing cue without steps has no key, which nobody would see | *Read* |
| F11, F12 | preview data; the clock's repeats | confirmed; both "can't fail" claims are right | *Read* |
| F13 | `live-master-caps-a-replayed-show-test` | **row first** (§ 2.4) | *Ran* |
| F13 | the rest | confirmed | *Read* |
| F14 | 20 views in place of 100 | confirmed: the same seed's first 20 use the four zooms 3, 5, 7 and 5 times | *Ran* |
| **Report 01** | | | |
| F5 | `escape-leaves-a-clips-effects-open-test` | confirmed. The E-STOP row of `on-key-table-test` stays | *Read* |
| F6 | the three small ones | confirmed: 0.6 of -5..5 is 1.0, so B1 can't fail | *Read* |
| **Report 02** | | | |
| F3 | `a-copied-effect-keeps-its-keyframes-test` | confirmed | *Read* |
| F8 | `apply-curve-interpolation-modes-test` | **row first**: `(is (= 0.25 (curves/apply-curve 0.25 :bogus)))` into `stepped-and-curved-value-at-test`. An unknown shape held at 0 was red here alone | *Ran* |
| F8 | `onward-preserves-curved-keyword-segment-test` | confirmed with its row. Add all four named shapes, not `:sine` alone: `region_test` has none. The conversion walk caught the break too | *Ran* |
| F8 | `a-stale-override…` | confirmed: `a-colour-converts-whole…` was red too | *Ran* |
| F8 | `interpolation-fns-sine`, `the-lane-fits-its-canvas`, `a-note-takes-no-effect` | confirmed, the last with its `:note` row | *Read* |
| F9, F10 | compiled against interpreted; the notice's sentence | confirmed | *Read* |

## 2. The refuted and milder ones

### 2.1 Report 08 F1: don't point `contributions` at `fan-out`
The report is right that only the pin holds the side rule on the path the show uses. Its fix has a price it doesn't name. `contributions` is an independent second implementation, and three walks use it as their reference: `composition-invariants`, `composition-holds-from-1-to-100-lasers` and `pictures-compose-into-frames`. If it reads `fan-out`, they compare `fan-out` with itself, which is F2's fault again:

| Break in `fan-out` | Today | After the change |
|---|---|---|
| a key's first region taken, not the merged one | 3 walks and the examples red | no walk red, only examples |
| empty pictures kept | `pictures-compose-…` and the pin red | **nothing red** |

**Instead,** add a row to `side-is-kept-only-when-every-entry-agrees-test` (`compose_test.clj:158`), which already has `r` and `draws`. *Ran*: red with the first side taken, with no change to `src/`:
```clojure
(is (= 0 (second (draws [(cue {[:auto/left :auto/right] A :auto/right B})] r :p2))))
```
Then the pin can go. `contributions`, `cue-plan` and `split-sides?` stay as the walks' reference, so the `deslop-repo` lanes must not delete them. The 15 lines of `src/` are not saved.

**A gap found on the way,** which the pin doesn't cover either: `merge-pictures` keeping the first side of a picture drawn on both sides (`compose.clj:142`) turned nothing red. The middle laser would then split. Row, *Ran*, in the same test: cues `{:auto/left A :auto/right A}` and `{:auto/right B}` draw 0 regions on `:p2`.

### 2.2 Report 09 F4: keep `capture-playing-at-the-shows-beat-test`
`events/recording_handlers_test.clj:544-552`. It is the only handler test of Capture while the show plays; all the others give `runs {}`. With the handler dropping the clock's `:runs` (`handlers/recording.clj:139`) it was red alone, `recording-walk-test` and `show_clock_test` included. Capture would then not land at the playing show's beat. The pure test passes `runs` itself, so it can't see this. 9 lines stay.

### 2.3 Report 09 F9: `other-roles-untouched-test` needs a row
`vibes/watchdog_test.clj:102-111`. The walk checks what a report does, not that it was due: `check-watchdog` counts a HIT, ACCENT or FLASH report as right when its pulse id matches. With `watchdog/due` reporting every held key once one is stuck, this test was red alone. A stuck HIT would cut a FLASH held for a second. Move its first assertion (ACCENT at 9 s isn't reported) into `stuck-hold-is-released-test`: 3 lines. The rest can go.

### 2.4 Report 09 F13: `live-master-caps-a-replayed-show-test` needs a row
`services/show_clock_replay_test.clj:239-251`. The report's proof used the one case both tests share. Every other test of the Master over a show's own look has a fader curve in the show. This one removes the curves. With the effects grid dropped for a show that has a look but no curves, it was red alone, and that show played at full with the Master at 0.3.

Row for `live-master-caps-a-dimmed-replay-test` (:704), *Ran*, red on that break: `(update hot :master dissoc :automation)` at beat 2.0 with fader 1 at 0.3 is lit and at most 0.3. About 4 lines for 13.

### 2.5 Report 08 F9: two cuts that lean on each other
A group that a laser lists but the show doesn't define still reaches that laser (`rig.clj`, `ref-entries`: `(mapcat val) member-of`). A rig file opened with another show could give that. With the rule taken out, only `ref-entries-unchanged-test` and `projector-multi-zone-concatenation-test` were red, and both go. Row for `ref-entries-test` (`rig_test.clj:133`), *Ran* as a test of its own: a laser listing `:lost`, with no `:lost` in `:zone-groups`, gives `[(w 1)]` for it. 2 lines.

### 2.6 Report 08 F2: right cut, wrong reason
`fold-properties-test` never reads `groups-of`. What guards it is `audience-rule-matches-what-the-routing-reaches-test`, which compares it with the routing's own entries and was red on all but one of the breaks. The other, a laser that is off, is held by `refs-for-disabled-is-nil-test`. Deleting the walk needs the owner's yes, as the report says.

## 3. Corrected totals

| Report | Tests that go | Net lines | CI seconds |
|---|---|---|---|
| 08, § 2 | 23 (as claimed) | about 435, and none of `src/` | about 1.3 |
| 09, § 2 | 34 (claimed 35), 11 shrunk | about 465 (claimed 480) | about 2.6, from F14 |
| 01, F5 and F6 | 1 | 15 | 0 |
| 02, F3, F8, F9, F10 | 7 | about 75 | 0 |
| **Sum** | **65** | **about 990** | **about 3.9** |

Lines are the reports' own counts less the rows above; I recounted only the tests in § 2.

## 4. Cuts on a light path, for the owner

**The audience**
- 09 F2 `zone-stage-reach-answers-test`: confirmed with the unregistered-effect row.
- 09 F5 `crowd-laser-in-all-makes-all-audience`, `excluded-crowd-laser-leaves-all-alone`, `crowd-laser-at-the-left-end-makes-left-audience`: confirmed.
- 08 F2, the walk over `groups-of`, which the audience rule reads: confirmed.

**The Master**
- 09 F13 `live-master-caps-a-replayed-show-test`: only with the row in § 2.4.
- 09 F3 `starter-and-unseen-slot-use-their-own-defaults`, `undone-learn-leaves-the-master-full`: confirmed.

**Stop, BLACKOUT, a stuck key**
- 09 F4, four lines of `transport-stop-still-ends-the-session-test`: confirmed; `blackout-keeps-the-pass-test` has the same three checks.
- 08 F3 `restart-request-keeps-pulses-test` (Stop and the presses): confirmed.
- 09 F9 `other-roles-untouched-test`: only with the row in § 2.3. `released-once-test`: confirmed.
- 09 F12, the watchdog's 250 ms and its second report: confirmed.

**Which half of a laser draws**
- 08 F1: only with the row in § 2.1.
