# ILDAWave add-on: phases

**Status:** In progress (answered 2026-12-06). Each phase's Status gets its commits as it's built.

Paths as in `00-overview.md`. Work in `ADDON/` happens on branches `ildawave-addon/p<n>` of the add-on's repo; P5's host part on `ildawave-addon/p5` here. Each phase runs its own tests on every commit (`clojure -M:dev:test -n <ns>`), and the whole add-on suite once at its end (it is small, loopback only).

## P0 · The repo and the pin

**Status:** not started. **Needs:** IW-1.

1. Create `ADDON/` (IW-1: public GitHub repo `zbear0808/laser-show-ildawave-addon`, GPLv3). Copy from `FB/`, renamed: `deps.edn` (`:dev` puts `../laser-idn-project` on the classpath), `build.clj` (jar `target/ildawave-ilw-<version>.jar`; `verify-jar`'s allowlist is `ildawave/…\.clj`), `.github/workflows/build.yml`, `.gitignore`. Write `README.md` (a stub), `AGENTS.md` (the oracle rule of `01` Part C, the dependency rule of `docs/OUTPUT_DRIVERS.md` §4.4, the commands) and `resources/laser-show-addon.edn` with an empty `:drivers` until P2.
2. `tools/ilw_vectors.py` and `test/ildawave/ilw/sender_vectors.edn` (`01` Part C), generated from `ILW/` at `c545ef3`, committed on their own: the pin comes before the codec.

**Done when:** `clojure -T:build jar` and `verify-jar` pass locally and in CI; the vectors file names its ILDAWave commit.

## P1 · The wire codec

**Status:** not started. **Needs:** IW-2.

`ildawave.ilw.wire` (`00` §4): constants from `01` A.2–A.5, `config-packet`, `control-packet`, `layout`, `pps100`, `send-points!`. One datagram buffer of 3 + `:points-per-packet` × point size bytes is allocated per session and reused: each datagram is encoded, then sent, then the next, so a send allocates nothing per point.

**Tests:** `wire-test/config-packet-matches-sender-test`, `control-packets-match-sender-test`, `points-packet-matches-sender-test`, `datagrams-split-at-points-per-packet-test`, `rate-rounds-to-hundreds-and-board-limit-test`.

**Done when:** they pass against the P0 vectors, unedited.

## P2 · The driver over UDP

**Status:** not started. **Needs:** IW-3, IW-5, IW-7.

1. `ildawave.ilw.pacing`: copy `FB/src/pangolin/flashback/pacing.clj` (credit it in the ns docstring), add `start-floor`.
2. `ildawave.ilw.fake-board` (test): `01` Part A as a loopback receiver (`00` §8). Its own test first: `fake-board-test/fake-follows-the-firmware-test`.
3. `ildawave.ilw.driver`: the map of `00` §7.1 without `:discover`; `open` (resolve the host, socket, two CONFIGs, the pacer; no web API yet: `:web-api?` is read but does nothing until P3), `send-frame!` (S-5, S-6, S-7), `ready?`, `close!` (S-8), `status` (§7.6 without the board's entries), `describe`. Add the driver to the descriptor.
4. `ildawave.jar-load-test` (from `FB/test/pangolin/flashback/jar_load_test.clj`).

**Tests:** `pacing-test/*`, `driver-test/open-sends-two-configs-then-points-test`, `frames-reach-the-board-in-order-test`, `output-starts-at-every-rate-test`, `empty-frame-clears-then-streams-blank-test`, `no-output-on-unless-own-gap-test`, `huge-frame-is-cut-test`, `close-sends-two-stops-test`, `close-ends-a-stuck-send-test`, `status-reads-atoms-only-test`, `jar-load-test/jar-loads-through-the-host-loader-test`.

**Done when:** those pass, and a quick manual run of the app (`docs/OUTPUT_DRIVERS.md` §4.7, test mode) lists "ILDAWaveX16 ILW (UDP)" in Add Manual's Type picker.

## P3 · The board's web API

**Status:** not started. **Needs:** IW-4, IW-5. Lane "web API" (`00` §10).

`ildawave.ilw.json`, `ildawave.ilw.board-api` (`00` §4); the fake board gets its HTTP server. `open` calls `preflight` when `:web-api?` (`00` §7.3) and starts the monitor (§7.4); `close!` stops it; `send-frame!` throws `{:reopen? true}` when the monitor set `:reopen-reason`; `status` adds the board's entries and messages.

**Tests:** `json-test/reads-the-boards-json-test`, `board-api-test/preflight-table-test`, `monitor-table-test`, `monitor-stops-with-close-test`, and P2's `driver-test` vars still green.

**Done when:** they pass; `open` stays under `STUCK_MS` = 1000 ms when the fake's HTTP never answers (two 300 ms timeouts).

## P4 · Scan

**Status:** not started. **Needs:** IW-6. Lane "discovery" (`00` §10).

`ildawave.ilw.discovery` (`00` §4, §7.5) and the `fake-idn-responder` fixture; `:discover` in the driver map. The send port is the scan's own ephemeral socket, listening until `:timeout-ms` minus 200 ms, then the web API checks (300 ms each, in parallel, one future per board) finish before the deadline.

**Tests:** `discovery-test/ildawave-reply-becomes-a-device-test`, `other-idn-units-are-left-out-test`, `ilw-off-is-left-out-test`, and `jar-load-test` again.

**Done when:** they pass; a discover with no board on the network returns `[]` within its `:timeout-ms`.

## P5 · Docs, acceptance, the hardware check

**Status:** not started. **Needs:** P2–P4 merged; IW-8.

1. `ADDON/README.md`: install, settings, what each status means, "use the IDN card or the ILW card, not both", the hardware checklist (low power, beam stop).
2. Live acceptance on loopback (`00` §8, last paragraph), with a plorer screenshot of the card streaming and of the warning when the fake's limit is below the projector's rate.
3. This repo, branch `ildawave-addon/p5`: H13 in `plans/2026-11-25-manual-checks.md`, P2, with its row in the checklist table. Its steps, on a board with the add-on installed, at low power:
   1. Scan lists the board's ILW output; it streams at 25 k and 30 k pts/s (8-bit and 16-bit).
   2. +x is right and +y is up, with the board's mirror settings off.
   3. Dark (BLACKOUT, an empty cue) goes dark at once; the scanners move to the centre without a jump.
   4. The board's web Stop holds while the show runs; the card says so; Stop and Stream resumes.
   5. Rebooting the board while streaming: output resumes by itself within about 5 s of the board being back on the network.
   6. A projector at 30 k against a board limit of 25 k: the card warns; no packet drops (`stream_ilw_dropped`, and no cut lines).
   7. **R-1:** one hour of unbroken lit output at 30 k: note any flicker (underrun) and the delay against a beat, at the start and the end.
   8. Wi-Fi: the same at 8-bit and 64 points a packet.
4. ILDAWave fork (IW-8 ★): `ILW/docs/issue-drafts/ilw/01-config-writes-flash-when-unchanged.md`, `02-no-buffer-feedback.md`, `03-ilw-enabled-state-not-reported.md`, each citing `ilw_protocol.c`'s lines from `01` Part A and this plan.

**Done when:** the acceptance passes; H13 is on master here; the drafts are committed in the fork; this plan is marked Done and deleted (planning guide rule 11).
