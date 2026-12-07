# As built: lane `status` (QH8, QH7)

Branch `helper-followups/status`, from `helper-followups/integration` at f6bf833e.

## Commits

| Commit | What |
|---|---|
| d691d99e | fix(timeline): a timecode start that can't be read is a `:bad-start` problem (QH8) |
| 22a30178 | fix(views): an `:int` modulator field shows a value past the long range without throwing (QH7) |
| 5847535b | refactor: deslop (a private docstring, two rewrapped docstrings) |

## QH8

- `shows/problem-against` is a `cond`: `:no-bpm`, then `:bad-start` when `shows/tc-start` is nil (the start is set but isn't finite), then `:empty` or `:overlap`. So `timecode-problem`, `invalid-timecode-ids`, `sync-problem :mtc`, `invalid-sync-ids` and `invariant-violations` all report it. `djlink-problem` doesn't, because a CDJ show has no start to read.
- **Every consumer.** I grepped `src` and `dev` for `:reason`, `:no-bpm`, `:overlap` and the problem fns:
  - `show_table/problem-text`: "its timecode start can't be read".
  - `inspector/tc-problem-text`: "Its timecode start can't be read: set it again to follow timecode."
  - `handlers/timeline` `turn-off-reason` and `turn-off-text`: "Timecode off for 'A': its timecode start can't be read".
  - `handlers/shows/refusal-text`, both branches (not named in the plan): "'C' has a timecode start that can't be read", and "(its timecode start can't be read)" in the list.
  - `handlers/rekordbox_import/problem-text`: the new `rtc/bad-start`.
  - `rekordbox/timecode` `own-problem` had a nil default, so it didn't throw.
  - `rekordbox/apply.clj` ~158, `show_table/cdj-problem-text` and the inspector's CDJ hint read `djlink-problem` or `show-cdj-problem`, which never give `:bad-start`. They are unchanged.
- **Two changes beyond the row**, both needed for its goal:
  - `subs/show-timecode-problem` returned nil for any show that already follows. A follower with a bad start would then have no ⚠, and the Shows table couldn't say why it stays dark. It now gives `{:reason :bad-start}` for a follower whose start can't be read. That check is cheap: it reads only that show's start, not the library's ranges. For a follower, nothing else changes. Its docstring says so.
  - The import refused a show with a bad start as "The show is empty.", because `rtc/length-s` took the span of `tc-range`, and that is nil without a start. The import gives the show a new start anyway, so `length-s` and `own-problem` now ignore the old start. Such a show is now assigned.
- **Red first.**
  - Old producer: shows-test had 24 failures, subs-test 2 and rekordbox.timecode-test 6.
  - New producer with the old consumers: "No matching clause: :bad-start" in four places:
    - `turning-on-a-show-whose-start-cant-be-read-is-refused-saying-why-test` (handlers/shows);
    - `a-follower-whose-start-cant-be-read-is-turned-off-saying-why-test` (handlers/timeline, reached through the next edit of a follower loaded with a bad start);
    - `rekordbox-import-handlers-test/every-timecode-problem-has-words-test`;
    - `inspector-test/every-timecode-problem-has-words-test`.
  - On the same code, TestFX `shows-tab-test/tc-problem-tooltip-test` (new block) failed with the cljfx renderer error.
  - The import's `problem-text` can't be reached with `:bad-start` today: assigned starts are finite. Its test calls the private fn.
- **Green.** 263 unit tests in shows, subs, shows-handlers, timeline-handlers, rekordbox.timecode, rekordbox.apply, rekordbox-import-handlers, rekordbox-import-subs, show-table and inspector. TestFX: `shows-tab-test` and `shows-cdj-views-test` (19 tests), and `inspector` by name (8 tests).

## QH7

- `modulator_param_control/int-text` shows the whole part when a long holds the value (2.5 → "2", -2.5 → "-2", as before). Otherwise it shows the value as a double: "1.0E19", "Infinity", "NaN". Both `:int` fields use it: the modulator param's (`(str (long value))` before) and the static value's.
- The static field used `(str (int …))`, which also threw past 2^31. It now shows 3e9 as "3000000000".
- **One visible change:** a static `:int` NaN showed "0" and now shows "NaN", as the `:float` field already did.
- **Red:** `modulator-param-control-test/an-int-field-past-the-long-range-doesnt-throw-test` had 6 errors ("Value out of range for long" for ±1e19 and ±Inf, "integer overflow" for 3e9) and 1 failure (NaN gave "0"). Green after. TestFX `modulator-editor-test` (20 tests) is green.
- **Skipped: "spinner bounds".** No spinner is in `modulator_param_control.clj`. The `:int` spinner is `keyframe_modulator_panel/numeric-value-factory`, which isn't in this lane's files. Its `(long lo)`/`(long hi)` bounds come from a param spec in code, and the saved value is clamped into them before its cast. So no saved value throws there, which the views as-built already noted.

## Checks

- `clj -M:kondo --lint src test --parallel --fail-level warning`: 0 errors, 0 warnings.
- `clj -M:mac-arm:reflection`: passed, no file's count changed.
- No type hint or primitive was touched. No speed claim is made.

## Left alone

- `modulator_param_control.clj:322`: the unused `display-label` binding is old code, outside this diff.

## Requests for other lanes

None.
