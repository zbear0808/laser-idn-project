# Status you can trust: as built, P0 (the words first)

Branch `first-light/all`, worktree `../laser-idn-worktrees/first-light-all`, base master `a59fc769`. Not merged: the integrator lands it (`plans/2026-12-13-alpha-readiness-review/brief-wave2.md@3feab830`). First-light Q1 ★ asked for this phase.

## Commits

| Commit | What |
|---|---|
| `d1f50c93` | P0: `status/words.clj` (`laser-error`, `scan-summary`), `[:rig-ui :last-scan]`, the header's scan sentence, grey for off, `preview/empty-message` |

## What it does

- A card's error is `words/laser-error`'s `:short` ("Can't find host", "No answer", "Port refused", "Driver not installed", "Safety: dark"…), red; the tooltip is the sentence, what to do and the raw text: "Balcony: can't find balcony-laser.invalid on the network. Check its host name. (java.net.UnknownHostException: …)". No "Error: " prefix. A message it doesn't know is kept as it is, named once.
- The Projectors header: after a scan, `#rig-header-scan` says what it found ("Scan at 14:02 found 3 outputs, 1 new: it's Off until you tick On.") or, after an empty one with no cards, what to check, naming this computer's networks ("…Is it on a network this computer is on (en0, en7)? A firewall can block UDP port 7255. Or add it by its address: Add Manual..."). A failed scan: "Scan at 14:02 failed: <error>." (the notice stays as it was).
- The toolbar's dot is grey for `:stopped` and `:idle`.
- An empty preview pane: "Nothing playing" when no cue plays, "Nothing aimed at Left" when one plays elsewhere.

## Tests

- Red first: `laser-show.status.words-test` (the namespace didn't exist); `projector-handlers-test/scan-result-is-kept-test` (4 failures on the old handler); `views.toolbar-test/toolbar-dot-is-grey-when-off-test` (2 failures: `disconnected`, `connecting`). `preview-test/empty-message-test`, `projectors-test/rig-header-lines-test` and `card-status-text-test`'s new rows were written before the code but not run red; the UI test `rig-strip-test/an-empty-scan-says-what-to-check-test` was run green only.
- Green (mac-arm): unit `status.words`, `views.tabs.projectors`, `events.projector-handlers`, `views.toolbar`, `views.components.preview`, `subs`, `events.core`, `output.discovery`, `comments`, `docs` (257 tests); UI `rig-strip`, `preview`, `streaming-status`, `projector-drivers`, `discovery-drivers`, `toolbar`, `rig-card` (89 tests). kondo clean.
- Changed on purpose: `projectors-test/output-status-text-test` (no error line), `card-status-text-test` (the words), `core-test`'s `scan!` drops `:networks`/`:timeout-ms` (NEW `scan-result-carries-the-networks-test` pins them), `projector-drivers-test` (the nova tooltip, "E-stop active", "test: send N failed", the stuck tooltip), `streaming-status-test/projector-dot-shows-status-test` ("Can't find host", the words in the tooltip), `ui preview-test` ("Nothing aimed at Left/Right/Center").

## Deviations

1. `discovery/scan` returns `:networks` and `:timeout-ms` itself (the plan put `:networks` in the effect). The effect reading the interfaces a second time broke `discoverers-get-broadcast-addresses-test`'s "one interface snapshot".
2. The scan sentence is a second header label, `#rig-header-scan`, beside the count; with no cards it takes the hint's place.
3. `UnknownHostException`'s sentence names the card's host: the JDK's message is "x: unknown host".
4. A busy device keeps its own words as `:short` ("In use by ShowCtl on 10.0.0.3").

## What's left

P1 (the band; `connection-status`'s errors in words), P2, P4's strip, P5, as the plan says. FL3 (`plans/2026-12-13-first-light/@5ad5a88d`) extends `scan-summary` with the OS's reason.
