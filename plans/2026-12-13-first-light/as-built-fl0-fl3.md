# From install to first light: as built, FL0–FL3

Branch `first-light/all` (the light lane of `plans/2026-12-13-alpha-readiness-review/brief-wave2.md`), base master `a59fc769`. Not merged: the integrator lands it. honest-status's words-first phase (Q1 ★) came first: `plans/2026-12-03-honest-status/as-built-wording.md`.

## Commits

| Commit | What |
|---|---|
| `406cb4b5` | FL1: Scan asks every network |
| `533c273e` | FL2: Check address |
| `198a7f26` | FL3: the OS's reason in words |
| `2d4dd5c5` | FL0: README's First light, If Scan finds nothing, Supported hardware; MACOS_SETUP's Local Network |
| `46c3d1a9` | deslop of the lane's diff |

## Where it is (citations at the lane's HEAD)

- FL1: `hello/discover-devices` (`idn/hello.clj:232`) takes one address or several; private `send-scan-requests` (`:221`) skips an address whose send throws and rethrows the first error when all do; replies are kept once per `[unit-id address]`. `discovery/idn-devices` (`output/discovery.clj:49`) asks `[broadcast-address & broadcast-addresses]`. `docs/OUTPUT_DRIVERS.md`'s `:broadcast-addresses` paragraph says so.
- FL2: `hello/check-unit` (`idn/hello.clj:342`); `helpers/with-checks` (`events/helpers.clj:75`); the `:projectors/check` effect (`events/core.clj:333`, `CHECK_TIMEOUT_MS` 1000); `:projectors/check-address` and `:projectors/check-result` (`events/handlers/projector.clj:322`, `:351`; the notice `:339`); Add Manual (`:216`) and a host or port edit (`:295`) check; Stream on (`events/handlers/connection.clj:10`) checks each On IDN laser under one batch; Remove drops the laser's reach. `[:rig-ui :reach]` (`state/domains.clj:351`); `subs/projector-reach` (`subs.clj:1330`), `rig-cards`' `:reach` and `:found?`; the card's line (`rig_strip/card-status-text`, `:55`) and the menu's **Check address** (`#rig-card-check-<id>`, `:290`).
- FL3: `discovery/interfaces` gives `:networks [{:address :prefix}]` (`interface-data`, `output/discovery.clj:19`); the scan effect adds `:os` (`app-dirs/platform`, `events/core.clj:312`) to both results, kept in `[:rig-ui :last-scan]`; `words/scan-summary` (`status/words.clj:115`), `words/on-networks?` (`:158`) and `words/reach-line` (`:186`).
- FL0: README `## First light` (after Installation, with **If Scan finds nothing**), `### Supported hardware` (under Output), the presets line (ILDA file, Text) and ILDA export; `docs/MACOS_SETUP.md`'s Local Network paragraph.

## Tests

- FL1. Pin first, green on the old code: `hello-test/scan-requests-as-before-test`. Red first: `every-address-gets-one-scan-request-test`, `a-unit-heard-twice-is-listed-once-test`, `one-failing-address-skips-only-itself-test`, `every-address-failing-rethrows-test` (4 failures); `discovery-test/idn-scans-every-interface-test` (2, with the old `discovery.clj` checked out). Changed on purpose: `core-test` `scan-runs-every-discoverer-test` and `idn-only-scan-unchanged-test`, `ui discovery-drivers-test` (the call's address list).
- FL2. Red first: `hello-test/check-sends-only-hello-requests-test`, `check-unit-answers-test` (idn-mock-receiver, no redefinitions), `check-unit-silent-test`, `check-unit-unknown-host-test` (no var); `projector-handlers-test` `add-manual-checks-the-address-test`, `host-edit-checks-again-test`, `check-address-menu-event-test`, `stale-check-result-changes-nothing-test`, `check-result-for-a-removed-laser-changes-nothing-test`, `check-never-turns-a-laser-on-or-off-test` (every result × On/Off × Stream on/off), `answering-without-its-output-is-marked-test`, `stream-on-notice-names-the-silent-lasers-test` (61 failures); NEW `connection-handlers-test/stream-on-checks-each-on-idn-laser-test` (2). Written first but run green only: `words-test/reach-line-test`, `projectors-test/card-status-shows-the-address-check-test`, `subs-test/answering-reach-counts-as-found-test`, `core-test/check-effect-dispatches-each-result-test`, UI `rig-strip-test/add-manual-says-whether-it-answers-test` (Add Manual to idn-mock-receiver: "Answers · StageMate Truss", exactly `0x10`, `0x12`) and `check-address-menu-item-test` (a silent mock: "No answer from 127.0.0.1", still Off).
- FL3. Red first: `words-test` `on-networks-test`, `os-scan-sentences-test`, `check-sentence-test` (no var); `discovery-test/interfaces-are-data-test`, `core-test/scan-result-carries-the-os-test`, `projector-handlers-test/scan-result-is-kept-test` (6).
- FL0: `docs-test` green.
- Green at the end (mac-arm): unit `status.words`, `views.tabs.projectors`, `views.toolbar`, `subs`, `idn.hello`, `output.discovery`, `events.core`, `events.projector-handlers`, `events.connection-handlers`, `events.show-lock`, `events.output-sync`, `events.dark-contract`, `events.rig-autosave`, `events.history-handlers`, `events.chain-params-handlers`, `events.rig-handlers`, `events.ui-handlers`, `state.rig-store`, `state.history-walk`, `backend.output-lifecycle`, `backend.output-runtime-walk` (its default seeds), `backend.engine-wire`, `test-support.fake-dac`, `output-watch`, `comments`, `docs`; UI `rig-strip`, `setup-dialogs`, `streaming-status`, `projector-drivers`, `rig-card`, `discovery-drivers`, `reentry`, `addons-settings`, `main-window`, `app-lifecycle`, `clipboard`, `calibration-editor`, `toolbar`, `preview` (the namespaces that add, edit, stream or remove a laser). kondo clean on `src test scripts`; the reflection check passes.

## Deviations, and why

1. **Words in `status/words.clj` from FL2 on:** the card's check line is `words/reach-line`, not a `rig_strip/reach-text` that FL3 would move; `on-networks?` is in `words` too (pure, beside `network-names`), not in `output.discovery`, so the pure `status/` needn't require a namespace that sends packets.
2. **`card-status-text` returns `:tone`** (`:fault`, `:attention` or nil), and the card colours from it.
3. **After Stream off, a card keeps its check's line** ("Answers · IDN Mock"), as §7.3's not-streaming rows say. `streaming-status-test`'s two "no status after Stop" waits changed to that.
4. **UI tests check loopback only:** `fixtures/with-app` redefines `hello/check-unit` so a non-loopback host is `:silent` without a packet (`loopback-checks-only`). Add Manual's tests type 10.0.0.5.
5. **`fake-dac/app-and-check-commands`:** with-checked-dac and the walk's and lifecycle's violation checks let a DAC that Stream on reaches see the check's Hello requests; `app-commands` stays the stream's set for `wire/check`.
6. **FL0 went in before `license-exception/notices` and release-build P5**, as the wave-2 brief splits README between the lanes. First light doesn't link `INSTALL.md` (not on this branch).
7. **Not built:** a macOS "No route to host" from a streaming laser (`words/laser-error`) still says "doesn't answer": its card has no OS. Only the scan and the check name macOS's switch.
8. First light's "a new laser comes in off" is true for Add Manual once safe-by-default P2 lands (sbd lane); today Add Manual adds it On.

## Manual-check rows, for the integrator (`plans/2026-11-25-manual-checks.md`)

- The packaged macOS app's first Scan: the Local Network prompt appears; Don't Allow gives "macOS is keeping Laser Show off the local network…"; Allow, then Scan, finds the DAC.
- Windows: Cancel on the firewall prompt, then Scan finds nothing and **Check address** answers ("…a firewall is probably dropping the scan's answers"); allowing the app fixes Scan.
- A laptop on Wi-Fi with the DAC on Ethernet: Scan finds it once (FL1).
- Unplug a DAC's cable, press Stream: the notice names it within 2 s (FL2).

## What's left

The rows above (hardware); the ILDAWave add-on's release, then README's link to it; honest-status P4's `laser-tiles` mapping of `:reach` to `:reply` (`01-contract.md` §3), whichever of the two lands second.
