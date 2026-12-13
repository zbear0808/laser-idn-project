# Review: p2-smpte quality (wave 1)

Read at `8234e6bd` (the merge; P2 diff `b270de9e...e7532b50`). Line numbers are at `e7532b50`. `protocols/integration` has since moved to `6c153d52`; the one later commit that touches P2 code is `807238cc` (the toolbar request). Lenses: the quality-review skill and the deslop checklist. Ran: kondo on the P2 src and test files with `:unused-binding` on (0 warnings), `clj -M:callgraph dead`, `clojure -e` probes of `long` on bad values, and pypdf over `specs/complete-midi-96-1-3.pdf`. No test suites run.

Checks that don't fit: no src file crosses 1,000 lines (`subs.clj` 2473→2517 and `events/core.clj` were over before). Dependency direction is clean: the views require only `subs`, and `timecode-hub` is in kondo's `device-io`.

## Findings

### 1. should-fix: a bad saved LTC channel throws in the Timecode card (Read + Ran)
`views/components/timecode_settings.clj:89,109-110` (`channel-item`, `(inc (long channel))`, `(range (max … (inc (long channel))))`) reads `[:config :timecode :ltc :channel]` raw from the opened show. Probe: `(long ##Inf)` throws IllegalArgumentException and `(long "1")` throws ClassCastException. A nil (an `:ltc` map with no `:channel`) throws an NPE. So with source `:ltc`, Settings fails to render. `open-sweep-test` makes this field bad, but it only ticks the show clock, which never reads the channel. The channel has three readers: `events/handlers/timecode.clj:36-42` (`channel?`, else 0), `input/devices.clj:193` (`(long channel)`), and the view.
**Fix:** one reader, the `saved-line` rule, used by the handler and by a subscription (`subs/timecode-config` hands the view a checked `:ltc`). Add a TestFX or subs test that opens with channel `##Inf`, `"1"` or missing.

### 2. should-fix: MMC spec is on disk, and the as-built says it isn't (Ran)
`as-built/p2-smpte.md` "Specifications used", "Questions for the owner" Q2, and `input/midi.clj:86`. The as-built says RP-013 is behind midi.org's login and wasn't read. But `specs/complete-midi-96-1-3.pdf` contains *MIDI Machine Control Recommended Practice 1.00, RP-013, January 1992* as scanned pages, which is why pdftotext found no text there. It starts on PDF p.198, which is the contents page.
- The command bytes check out against §5's command list (PDF p.199): 01 STOP … 09 PAUSE, 44 LOCATE. So the `RP-013 §5` citation is right.
- Device Identification (p.3, PDF p.204): commands are addressed to a device, a group (00–7E) or all-call 7F. That is the rule owner Q1 asks about.
- Command Message Syntax (p.6, PDF p.207): `<command string> ::= <command> | <command string> <command>`, with a `00` extension prefix. `mmc-command` (`midi.clj:99-111`) reads only `(d 3)`, so a second command in the same SysEx is dropped silently, which §7.7 doesn't allow.

**Fix:** correct the as-built's sources and drop Q2. Keep Q1, quoting p.3. Either parse the whole command string (skip variable-length commands by their count), or write it up as a case not followed.

### 3. should-fix: the timecode and clock positions ignore the tick's `now-ns` (Read)
`services/show_clock.clj:250` (`timecode-hub/current`) and `:183` (`midi-clock/current`) read `System/nanoTime` themselves, though `tick!` is handed `now-ns`. `resolve-position` and `midi-clock/position` already take `now-ns`. Today a replay or test tick with a synthetic time reads the decoders against the real clock.
**Fix:** call `(timecode-hub/resolve-position cfg {:mtc … :ltc … :artnet (timecode-hub/artnet-decoder)} now-ns)` and `(midi-clock/position (midi-clock/decoder) now-ns)`. Then both `current` fns can be deleted: once the show clock stops calling them they are pass-throughs.

### 4. should-fix: the offset and freewheel ranges are written three times (Read)
- `events/handlers/timecode.clj:109-110`: `-500 500` and `500 5000`.
- `input/timecode_hub.clj:79,82`: `-500.0 500.0 0.0` and `500.0 5000.0 500.0`.
- `timecode_settings.clj:172,178`: the unit text.

They agree today. djlink already names its range once (`djlink/latency-range`).
**Fix:** define `offset-range` and `freewheel-range` in the hub and use them in the handler. The view's text can stay as a literal or come through a sub.

### 5. should-fix: `timecode-hub` owns pure SMPTE arithmetic (Read)
`timecode_hub.clj:53-61`: `next-frame` and `missing-drop-frame?` are frame arithmetic that `ltc.clj` and the hub share. They belong in `timeline/timecode.clj`, which already owns `drop-frame?`, `tc->seconds` and `seconds->tc`. The hub is a device-io ns, which pulls them out of the pure layer.
**Fix:** move both, with their tests.

### 6. nit: smaller deslop items (Read)
- `midi_clock.clj:57`: the `_now-ns` argument of `step-mmc` is never read.
- `menu.clj:230`: `:opened? true` on `:timecode/sync` is never read.
- `handlers/timecode.clj:125`: the no-op branch returns `{:state state}` where `{}` will do.
- `subs.clj:363`: `(timecode-source-words source (timecode-source-words :mtc))` defaults a value whose default is already set in `domains`.
- `timecode_hub.clj:71`: the parameter is named `positions` but holds decoders.
- Reflow the long lines in the docstrings: `mtc.clj:9`, `show_clock.clj:7`, `devices.clj:27`.
- `mtc.clj:33`: `resync-ns` was tied to the freewheel default and is now a bare `500000000`.
- `midi_clock/initial-decoder` could be private.
- `devices.clj:191-213`: `open-ltc!` is nested 6–7 levels deep; split out the same-line and channel checks.

### 7. nit: one UI assertion that can't fail (Read)
`ui_test/timecode_settings_test.clj:52-53` selects "Any input" while `:mtc-input` is already nil, then checks `(is (nil? …))` outside `ui/wait-for!`. No source change makes it fail.
**Fix:** write `available-devices`, pick a named input and wait for it, then pick "Any input" and wait for nil.

### 8. plan item: MIDI Clock has no input choice (Read)
`midi.clj:144-145`: every connected input feeds the one clock decoder. That is the Q-PR-2-e interleave problem for tempo: two clock sources skew the mean. It is outside the P2 plan.

### 9. plan item: copies (Read)
- `hub/mirror-status` and `midi-clock/mirror-status` are the same throttle (100 ms, 250 ms).
- The Settings card style string is now in 7 views.
- `close?` and `rand-nth*` are private test helpers copied again: `ltc_test:30`, `timecode_hub_test:15`, `midi_clock_test:65`.

**Aside, not P2 (Ran callgraph at the tree):** after `807238cc`, `subs/link-sync-enabled?` (`subs.clj:1662`) has no caller. Delete it.

## Copies, grouped
- LTC channel reader: handler, devices, view (finding 1).
- Offset and freewheel ranges: handler, hub, view (finding 4).
- Status throttle: the hub and midi-clock.
- Settings card style: 7 views.

VERDICT: p2-quality fix-first
