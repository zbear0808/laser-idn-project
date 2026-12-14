# As built: lane dialogs (05 F7, Q2)

Branch `tech-debt/dialogs`, base `tech-debt-review/review` (b151dc39).

## Commits
- `05733eaa` Question dialogs open with their default button focused
- `851c36c7` Scan-limited status test: no live fps, so no :flaky-mac
- deslop commit (`u/seek` in `focus-default-button!`)
- this note

## (a) Enter cancels a question off macOS
Cause: JavaFX `ButtonBehavior` maps ENTER (pressed/released) to fire the
*focused* button on every platform but macOS (the mapping is disabled by
`PlatformUtil.isMac()`), and consumes it, so the scene's default-button
accelerator never runs. A question's first focus-traversable node is Cancel
(`confirm-cancel`, `unsaved-cancel`, `rig-setup-not-now`), which takes the
scene's initial focus, so Enter cancelled on Windows and Linux. On macOS Enter
isn't consumed by the focused button and reaches the default button.

Fix: `dialog-stage` gains `:focus-default-button?` (documented in
`docs/VISUAL_EDITORS.md` § Shared components). It wraps the content so that,
once the root enters its scene, the first `Button` with `isDefaultButton`
requests focus; `Scene.focusCleanup` then keeps it (it only picks an initial
node when the owner is nil). `confirm`, `unsaved-confirm` and `rig-report` set
it. A first try with the stage's `:on-shown` didn't focus (the stage is created
already showing, before the handler is set), hence the scene listener.

Test: `question-dialogs-keep-enter-and-escape-test` drops `:flaky-windows` and
`:flaky-linux` (it was already `^:os-specific`) and now asserts, on every OS,
that each question opens with its default button focused, which is the
platform-independent precondition for Enter taking it.
- Red (mac-arm, before the fix): 4 failures, confirm ×2 and unsaved ×2 (the
  rig report's Close is both default and cancel, so it passed).
- Green after.

## (b) streaming_status_test.clj:215 `^:flaky-mac`
The fps text is `rig-strip/output-status-text`, already table-tested in
`views/tabs/projectors_test.clj`; it gains a row with a non-round fps, the
scan-rate note and a warning. The TestFX test drops the tag and the
`2[456]\.\d` fps regex: it waits for the line's shape with any fps
(`Streaming · \d+\.\d fps (limited by scan rate)`). The scan-limited decision
itself is pinned in `backend/streaming_engine_test.clj:130-164`.

## Tests run (focused, mac-arm, headless)
- `laser-show.ui-test.dialogs-test`: 7 tests, 134 assertions, 0 failures.
- `rig-report-test`, `setup-dialogs-test`, `safety-editor-test`: 40 tests, 0 failures.
- `laser-show.ui-test.streaming-status-test`: 10 tests, 0 failures.
- `laser-show.views.tabs.projectors-test`: 8 tests, 0 failures.
- `docs`, `comments` unit tests: 0 failures.
- kondo `src test scripts` at warning: 0/0. Reflection check: passed.

## Deviations / left
- Not verified on Windows or Linux here (macOS only): the integrator's CI
  Linux and Windows UI jobs are the real check that Enter confirms there.
- Other dialogs with a Cancel before a default button (`quantize_settings`,
  `ilda_export`, `rekordbox_import`) have inputs first, so initial focus lands
  on a combo box, not Cancel; left unchanged. Setting the prop on them is a
  one-line follow-up if their Enter should also take OK.
- Workflow `.github/workflows/build-and-test.yml` keeps its `:flaky-*` skip
  lines (now matching nothing); they're the mechanism, not this tag.
