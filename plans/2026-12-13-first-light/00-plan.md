# From install to first light: a scan that says what it found, an address that answers, a table of what works

**Status:** In progress: FL1, FL2, FL3 and FL0 built on `first-light/all` (`406cb4b5`, `533c273e`, `198a7f26`, `2d4dd5c5`; [as-built-fl0-fl3.md](as-built-fl0-fl3.md)), not merged; the manual-check rows of §8 FL0 wait for the integrator   **Last verified against:** a59fc769 (as-built-fl0-fl3.md re-finds the citations)
**Depends on:** honest-status/P1, honest-status/P3, honest-status/P4, safe-by-default/P2, tech-debt/07-idn-hello/P3 (Q2), release-build/P3, release-build/P5, and the branch `license-exception/notices` (no plan folder)   **Supersedes:** none
**Related findings:** alpha-readiness 04 F1, F6, F8; 05 #3, #6, #11; 01 F5, F6, F7; ux-review FR-2, FR-3, RS-6; 06 F7, F8

Tier 2: path rule 2 (IDN is a wire format). FL1 sends the scan request to more addresses, and FL2 sends the existing Hello requests to one laser's address. No other byte changes, and no saved file, add-on API or safety-stage file is touched. The contract is `01-contract.md`. Nothing made by an earlier build has to keep working (AGENTS.md § No Users Yet), and the alpha's file and API versions (owner, 2026-12-13) don't apply here, since nothing here is saved or crosses the add-on API. Paths are under `src/laser_show/` unless they start with `test/`, `docs/` or `plans/`.

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

Built on `first-light/all` (as-built-fl0-fl3.md): honest-status's words first (its P0, Q1), then FL1, FL2, FL3 and FL0. FL0 went in before `license-exception/notices` and release-build P5 (wave 2's brief: the release lane owns README's install section, this lane the hardware table and First light), so the integrator resolves README where they meet.

A stranger's first hour goes: install, launch, Scan, see a laser, tick On, Stream, see light. Today each step can fail without a word, or say the wrong thing (§1). Other plans already cover much of this, and this plan doesn't plan their parts again:

| Item (the brief's) | Who builds it | This plan's gap |
|---|---|---|
| A scan that finds nothing says so | honest-status P3 (`[:rig-ui :last-scan]`, `words/scan-summary`, §7.6) | FL3: the OS's reason (macOS Local Network, a firewall), and "it answers when asked directly" |
| Scan each interface's broadcast | tech-debt/07 P3 (after its P1 and P2) | FL1: the small part now, if the owner says so (Q2) |
| A Hello ping after Add Manual and at Stream on, shown on the tile | nobody (honest-status decision 10 reserves `:reply` for a later IDN-RT plan) | FL2: all of it |
| "Streaming" / "Sent" honesty | honest-status P4 (captions, tiles), decision 10 | FL2: "answers / didn't answer" on the card, and as P4's `:reply` |
| Plain words instead of Java class names | honest-status P1 (`words/laser-error`, §7.3) | FL3: probe and scan failures; macOS's "No route to host" |
| The red "Not streaming" at launch | honest-status P1 (grey for off) | none (Q1 asks for it to go first) |
| "No Preview" panes | honest-status P4 (`empty-message`); default-project P3 (starter content) | none (Q1) |
| Hardware table, a DAC add-on link | nobody | FL0 |
| macOS Local Network / Windows firewall: an empty scan with no reason | release-build P3 (the Info.plist's `NSLocalNetworkUsageDescription`) and P5's `INSTALL.md` (the firewall prompt, Gatekeeper, SmartScreen) | FL3 words, FL0 docs, manual-check rows |
| New lasers come in On | safe-by-default P2 | none; FL2 runs on the laser it adds, either way |

Read §1, then `01-contract.md`, then §7.

### Questions for the owner

**Q1. Do honest-status's words go before its status band?** The alpha's must-fix list (05 §3) needs the scan result in words, laser errors in sentences, grey for "off" and empty panes that say why. In honest-status those come with P1's band (M), P2's problems list (M) and P4's laser strip (M).
- ★ **A words-first phase in honest-status:** its P3 (the scan in words), the `words/laser-error` slice of P1 (the card's `:short`, with the raw text in the tooltip), the grey `status-indicator-off` class, and P4's `empty-message`. Each is S, and the band, the problems list and the strip follow as planned. Cost: honest-status's plan gets a "P0" line and its P1 shrinks. FL3 then needs only that phase. Why ★: these four are the alpha blockers, and they don't need the band.
- Build honest-status in its order (P1, P2, P3, P4). Cost: three M phases before an empty scan says anything, and FL3 waits for all of them.
- This plan writes its own scan line in `rig_strip/header-text` now, and honest-status P3 replaces it. Cost: words written twice.
- *Blocks:* FL3, and when the alpha's cut line is met.

**Q2. Scan every network now, or wait for the IDN Hello refactor?** A laptop on Wi-Fi with the DAC on Ethernet sends the scan out of one interface only, so it finds nothing (01 F6). tech-debt/07 P3 fixes this as part of a rewrite of discovery, after its P1 (a golden) and P2 (a split into new namespaces).
- ★ **The slice now (FL1, S):** `hello/discover-devices` sends the same 4-octet scan request to each address and lists each unit-and-address pair once. tech-debt/07 P3 then moves this code and keeps its behaviour (its §7.1 table already expects "A once"). Cost: tech-debt/07 P2 moves one more function; its P3's "every address gets one scan request" test is already green. Why ★: it's an alpha blocker, and the chain in front of it is three phases long.
- Wait for tech-debt/07 P1, P2 and P3. Cost: S + S + S–M before a two-interface laptop finds a DAC. Add Manual is the only way round it until then.
- *Blocks:* FL1.

**Q3. When does the app check a laser's address?** "Check" means one IDN-Hello scan request sent to that laser's address and port, with the answer awaited for at most 1 s, plus its service map (IDN-Hello §4.1: a scan "can be sent as … unicast … for reachability checks"). Nothing goes out while you only look at the card.
- ★ **After Add Manual (IDN), after its host or port changes, for each IDN laser that is On when Stream starts, and from the card's menu (Check address).** Cost: one 4-octet packet plus its answer per laser at each of those moments.
- The same, plus every 5 s while streaming. Cost: more traffic, and it overlaps the later IDN-RT acknowledge plan (honest-status decision 10), which does this properly from inside the stream.
- Only from the menu. Cost: the stranger who most needs it never finds it.
- *Blocks:* FL2.

**Q4. What does "didn't answer" do?** A firewall can drop a laser's answers to the app while the laser still receives the show, since streaming only sends.
- ★ **It only says so:** an amber line on the card ("No answer from 10.0.0.5"), a notice at Stream on naming the lasers that didn't answer, and a tooltip that says a firewall can cause it. It never turns a laser off, never stops Stream, and never asks first. Why ★: a false "dead" would block a working laser in a show.
- Stream on asks "Truss didn't answer. Stream anyway?" Cost: a dialog in the performance path (honest-status rejects that, its §9), and a false alarm behind a firewall.
- *Blocks:* FL2.

**Q5. Which DAC add-on does the alpha link?** There is no Helios or Ether Dream add-on anywhere (checked 2026-12-13: none in `github.com/zbear0808`'s 40 public repos, none on this machine). The ones that exist: `laser-show-ildawave-addon` (public; ILDAWaveX16 over its UDP protocol ILW; network, not USB; "not yet run on a board"; its jar is a CI artifact, with no release) and `laser-show-pangolin-addon` (private; FlashBack 3 over USB through libusb, whose USB transfers were seen on a real device; FB4 over TCP, unverified). Note that Ether Dream is a network DAC, not a USB one. Helios is the common USB DAC.
- ★ **The alpha links the ILDAWave add-on (after a release on its repo) and idn-mock-receiver (a laser you can try without one), and its README lists Helios and Ether Dream as "not yet".** A Helios add-on follows in its own repo, as a Future plan reusing the pangolin add-on's libusb layer (M–L). Cost: most hobby owners still can't light anything with the alpha, and the table says so plainly. Why ★: a driver nobody has run on a DAC is worse than an honest "not yet". Do you own a Helios or an Ether Dream? If you do, the Helios add-on can come before the alpha, checked on yours.
- A Helios add-on before the alpha, unchecked on hardware. Cost: M–L, native libusb for three OSes, and a first beam on a stranger's laser from code that never drove one.
- Publish the pangolin add-on. Cost: it's private on purpose, FB4 is unverified, and it rests on reading BEYOND's protocol (your call to make public).
- *Blocks:* FL0's table rows, and the link.

Reply all ★, or name the ids you'd change.

### Phases

| Phase | Branch | What the user gets | Size | Tier | Needs |
|---|---|---|---|---|---|
| FL0 | `first-light/fl0` | README: a Supported hardware table, a First light walkthrough (idn-mock-receiver for "no laser yet"), the network troubleshooting steps; new manual-check rows | S | 0 (docs) | `license-exception/notices` and release-build P5 merged (both rewrite README); Q5 |
| FL1 | `first-light/fl1` | Scan sends to 255.255.255.255 and to each network's broadcast; a unit seen twice is listed once | S | 2 (IDN) | Q2 ★ |
| FL2 | `first-light/fl2` | Check address: after Add Manual, a host or port edit, Stream on, and the card's menu. The card says "Answers · Truss" or "No answer from 10.0.0.5", and Stream on's notice names the lasers that didn't answer | M | 2 (IDN) | Q3, Q4; FL1 merged (both edit `hello.clj`) |
| FL3 | `first-light/fl3` | The OS's reason in words: macOS's Local Network switch, a firewall on Windows and Linux, "not on this computer's networks", and "the scan found nothing, but Truss answers when asked directly" | S | 1 | FL2; honest-status P3 and `words/laser-error` (Q1) |

## 1. Current behaviour

All confirmed at HEAD by reading the code. *Ran* marks what a reviewer reproduced (05's probe, 04's grep). *Inferred* marks OS behaviour this repo can't run.

**Scan.**
- The rig header's **Scan** sends `:projectors/scan-network` (`views/components/rig_strip.clj:87`), as start-up does (`app.clj:226`).
- The handler (`events/handlers/projector.clj:69-74`) gives the effect `[:projector-ui :broadcast-address]`, which defaults to `"255.255.255.255"` (`state/domains.clj:306`) and is set by no UI (grep).
- `effect-projectors-scan` (`events/core.clj:302-314`, registered at `:773`) runs `discovery/scan` on the effects pool.
- `scan` (`output/discovery.clj:152-169`) passes `:broadcast-addresses (broadcast-addresses (interfaces))` (`:157-158`), but IDN's discoverer `idn-devices` (`:48-66`) reads only `:broadcast-address` (`:49`), so it calls `hello/discover-devices-with-services broadcast-address timeout-ms 1000` (`:62`). **Confirmed 01 F6.** `docs/OUTPUT_DRIVERS.md:233` says `:broadcast-addresses` "lets a network driver reach devices on both Ethernet and Wi-Fi", which is true for an add-on and not for IDN.
- `hello/discover-devices` (`idn/hello.clj:220-253`) opens one socket with broadcast on, sends one scan request (`send-scan-request`, `:88-96`, port always `stream/IDN_PORT`), and reads replies until one second passes with none (`receive-packet … 1000`, `:233`). Its `timeout-ms` is unused. Then `discover-devices-with-services` (`:302-318`) asks each unit for its service map, one after another, through `enumerate-device-services` (`:255-292`), each on a new socket.
- **The result:** `handle-projectors-scan-complete` (`projector.clj:145-164`) sets `[:rig-ui :scanned?]` (`:158`) and posts a notice only for warnings or for moved and upgraded lasers (`:159-162`). `header-text` (`rig_strip.clj:62-71`) never reads `:scanned?`: with no cards it says "No lasers yet: Scan finds them, or add one with Add Manual..." before a scan and after an empty one. **Confirmed 05 #3** (05's probe shot 05, *Ran*).
- **A failed scan** (`projector.clj:166-174`) says "Could not scan the network: <error>", where `<error>` is `u/error-text` of the exception (`events/core.clj:312`), so a class name and a message.

**Add Manual.**
- The dialog (`views/dialogs/add_projector_manual.clj`) holds Type, Host and Port; `:projectors/submit-manual-form` (`projector.clj:258-263`) calls `handle-projectors-add-manual` (`:202-230`). That adds the laser with `:enabled? true` (`:217`, `:227`; safe-by-default P2 makes it false) and `:service-id nil` (`make-projector-config`, `:38-67`), selects it, and closes the dialog. Nothing is sent to the address.
- The card then reads "Not found in the last scan" (orange) once any scan has run (`card-status-text`, `rig_strip.clj:48-60`; `subs/rig-cards`' `:found?`, `subs.clj:1331`), even when the address is right (05 #13).
- A host edit (`handle-projectors-update-settings`, `projector.clj:281-302`) also sends nothing.

**Stream.**
- The toolbar's Stream button sends `:idn/start-multi-streaming` (`views/toolbar.clj:277`). Its handler (`events/handlers/connection.clj:7-10`) sets `[:backend :streaming :running?]` and returns `:multi-engine/start` (`events/core.clj:747`, `effect-output-sync`).
- A projector's state is `:streaming` once a frame was sent (`backend/output_runtime.clj:193-221`). The built-in IDN driver has no `:status` and reads nothing back (`idn/driver.clj`). **Confirmed 05 #3** "green for a dead address". The preview's tooltip says so (`views/components/preview.clj:164`).
- `output-errors/message` (`backend/output_errors.clj:29-38`) gives "java.net.UnknownHostException: …", and the card prefixes "Error: " (`rig_strip.clj:45`). **Confirmed 05 #3.**
- Add-on drivers can report what their device says through `:status` (`docs/OUTPUT_DRIVERS.md:56`, §1.9). The ILDAWave add-on does ("checks every 2 s that it takes the points"). IDN has no such check.
- IDN-Hello's ping (0x08, `hello.clj:12-13`) exists only as a constant: `ping-device` was deleted (tech-debt/07 P1's deletions). The scan request may be sent unicast "for reachability checks" (IDN-Hello draft 2022-03-27 §4.1, `docs/IDN-Hello-2022-03-27-draft.pdf`), and its reply carries the unit's name and id, which a ping's doesn't.

**Launch.** The toolbar's pill is red for `:stopped` (`toolbar.clj:217-221`; "Not streaming", `subs.clj:651`), and an empty preview pane reads "No Preview" (`preview.clj:96`, `:124`). **Confirmed 05 #11.** honest-status P1 and P4 fix these (Q1).

**Hardware and docs.**
- README lists IDN and LSPS as built in, and "more drivers as add-on jars" (`README.md:116`), with no table of DACs. **Confirmed 04 F1 and 05 #6.** `grep -ri "helios\|etherdream\|lasercube" src README.md docs/OUTPUT_DRIVERS.md` finds nothing (04's grep, *Ran*).
- The add-ons that exist (checked 2026-12-13): `zbear0808/laser-show-ildawave-addon` (public, 0 releases) and `laser-show-pangolin-addon` (private, "Private add-on" in its README). No Helios or Ether Dream add-on exists. idn-mock-receiver (public, 0 releases, CI artifacts) answers IDN-Hello scans and shows what it receives.
- README:77 leaves ILDA and Text out of the presets, and ILDA import and export aren't mentioned (04 F8, confirmed by reading `README.md:68-88`).

**OS permissions.**
- `docs/MACOS_SETUP.md:284-285` mentions the Local Network prompt only for Carabiner. `plans/2026-11-25-manual-checks.md:98` has it for the CDJs only. **Confirmed 01 F5.**
- `release.yml` gives jpackage no Info.plist (06 F7).
- *Inferred* (Apple TN3179): a command-line tool run from Terminal is allowed automatically, so `clj -M…` never meets the prompt and a packaged `.app` always does. The system may deny "immediately, before the user answers the alert", so the start-up scan can fail while the prompt is up. Unsigned code "is tracked unreliably". A denied send fails with `EHOSTUNREACH` ("No route to host", errno 65; Flutter #150131, JDK-8345902 show it for Java's `NoRouteToHostException`). That makes a scan fail with a raw "No route to host" rather than come back empty, and honest-status §7.3 would word it "doesn't answer: check its power and cable", which is wrong on a Mac.
- *Inferred:* on Windows, clicking Cancel on the firewall prompt blocks inbound UDP for the app, so the answers to a broadcast scan never arrive: the scan comes back empty with no error. On Linux, ufw and firewalld drop the answers to a broadcast, since an answer from 192.168.1.50 doesn't match a request sent to 192.168.1.255. A unicast check's answer does match its request, so a stateful firewall lets it through. That makes "the check answers, the scan doesn't" a firewall's signature.

## 2. Root cause

1. **IDN's scan ignores what the scan gives it.** The interface list is computed and passed, but `idn-devices` predates it.
2. **Nothing asks one address whether it's there.** Discovery is broadcast-only, and the stream never listens, so an address typed by hand stays untested until the laser lights or doesn't.
3. **No words know the OS.** The same errno means "unplugged" on Linux and "not allowed" on a Mac, and the scan's result and its sentences don't carry which OS they came from.
4. **The docs never say what hardware works,** and the add-ons that exist have no releases to link.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `discovery/broadcast-addresses`, `discovery/interfaces` (`output/discovery.clj:39-46`, `:28-37`) | FL1's addresses; FL3's "this computer's networks" |
| `interface-data` (`output/discovery.clj:19-26`) | FL3 adds each IPv4 address's prefix length, beside `:broadcasts` |
| `hello/create-packet-header`, `send-packet`, `receive-packet`, `parse-packet-header`, `parse-scan-response`, `parse-service-map-response`, `filter-laser-services` (`idn/hello.clj:29`, `:60-68`, `:70-86`, `:117`, `:144`, `:190`, `:294-300`) | FL2's check: the same requests and parsers the scan uses |
| `async/submit!` with `:on :pool` (`events/effects/async.clj:61-70`), as `effect-projectors-scan` uses it (`events/core.clj:302-314`) | FL2's `:projectors/check` effect |
| the scan's request id, `current-scan?` (`projector.clj:76-78`) | FL2's `:check-id`: a stale answer changes nothing |
| `h/show-notice` (`events/helpers.clj:64`) | FL2's Stream-on notice |
| `card-status-text`, `card-menu-items` (`rig_strip.clj:48-60`, `:264-284`) | FL2's card line and its menu item |
| `app-dirs/platform` (`common/app_dirs.clj:10`; was `addons/current-platform`), `{:os :macos\|:windows\|:linux\|:other}` | FL3's `:os`, read in the effects, never in a sub |
| idn-mock-receiver (`test/laser_show/test_support/fake_dac.clj`, pinned in `deps.edn:105`) | FL2's oracle: a real Hello server on loopback |
| honest-status's `[:rig-ui :last-scan]`, `words/scan-summary`, `words/laser-error`, `:reply` slot (its §4 P3, §7.3, §7.5–7.6) | FL3 extends them; FL2 fills `:reply` |

**NEW, and why:** `hello/check-unit` (FL2), because `send-scan-request` always sends to port 7255 and a manual laser can have another port; `[:rig-ui :reach]` (FL2), because nothing holds a per-laser answer outside the engines; `subs/projector-reach` (FL2), for the card and honest-status P4's tiles. No new namespace.

## 4. Changes per namespace

**FL0 (docs)**
- `README.md`: a **Supported hardware** section under "Output" (`:108-116`), with the rows of §7.5; a **First light** section after Installation (`:26-43`, which release-build P5 cuts to a download table): Scan or Add Manual, the card's On, Stream, a cue, and how to try without a laser (idn-mock-receiver, Add Manual `127.0.0.1`); **If Scan finds nothing**, the steps of §7.4. It also adds ILDA and Text to the presets line (`:77`), and ILDA import and `.ild` export (04 F8). `license-exception/notices` edits README's licence lines, and release-build P5 its Installation; FL0 lands after both.
- `docs/MACOS_SETUP.md:284`: the Local Network paragraph covers IDN scans and the packaged app, not just Carabiner.
- `plans/2026-11-25-manual-checks.md`: the rows of §8 FL0, which the integrator adds (planners don't edit it).

**FL1 (scan every network)**
- `laser-show.idn.hello` (existing, `:220-253`): `discover-devices [addresses timeout-ms]` takes a collection. It sends one scan request to each distinct address on its one socket, skips an address whose send throws while another succeeds, rethrows the first error when all throw, and keeps the first reply of each `[unit-id address]`. `discover-devices-with-services` (`:302-318`) takes the same collection.
- `laser-show.output.discovery` (existing): `idn-devices` (`:48-66`) passes `(into [broadcast-address] broadcast-addresses)`, and its log line names them all.
- `docs/OUTPUT_DRIVERS.md:233`: true for IDN too.

**FL2 (check an address)**
- `laser-show.idn.hello`: NEW `(check-unit host port timeout-ms)` → §7.2's result map. It resolves host, sends `create-packet-header CMD_SCAN_REQUEST 0 1` to `host:port`, waits up to `timeout-ms` for a scan response from that address, then sends the service map request to it and waits as long again. A failed resolve or send is returned as `{:state :failed :error (u/error-text e) :class "<exception class>"}`, never thrown.
- `laser-show.events.core` (existing): NEW effect `:projectors/check [{:projector-id :check-id :host :port} …]`, registered beside `:projectors/scan` (`:773`). For each entry it submits one pool task that runs `hello/check-unit host port CHECK_TIMEOUT_MS` (NEW const, 1000) and dispatches `:projectors/check-result` with the result, `:os` (`app-dirs/platform`) and `:networks` (`discovery/interfaces`).
- `laser-show.events.handlers.projector` (existing):
  - `h/with-checks` (NEW, below) is called from `handle-projectors-add-manual` (`:202-230`), IDN branch, and from `handle-projectors-update-settings` (`:281-302`) when `:host` or `:port` was applied.
  - NEW `:projectors/check-address {:projector-id}` (the menu) and NEW `:projectors/check-result`: stores the result only when `:check-id` matches and the projector still exists. When the result's `:batch` is a Stream-on batch, the result is `:silent` or `:failed`, and output is running, it posts the notice of §7.3.
  - The routing `case` (`:562-604`) gains both.
- `laser-show.events.helpers` (existing): NEW public `(with-checks result projector-ids batch)` → the handler's result with `[:rig-ui :reach id] {:state :checking :check-id … :batch …}` written in its `:state` and a `:projectors/check` effect per id (a vector under one key, as `:dispatch-n` holds several). It skips any id that isn't an IDN projector with a host. It lives in helpers because two handler namespaces call it.
- `laser-show.events.handlers.connection` (existing, `:7-10`): `handle-start-multi-streaming` also calls `h/with-checks` for every enabled IDN projector with a host, under one NEW batch id. Nothing else on the Stream path changes: `:multi-engine/start` is returned as today.
- `laser-show.subs` (existing): NEW `projector-reach` → `{id reach}` for the projectors that exist; `rig-cards` (`:1298-1340`) gives each card `:reach`, and an `:answering` reach makes `:found?` true.
- `laser-show.views.components.rig-strip` (existing): NEW pure `reach-text [reach card]` → `{:text :tooltip :tone}` (§7.3). `card-status-text` (`:48-60`) uses it when the card isn't streaming or failing, and adds " · no answer" to a streaming card whose reach is `:silent`. `card-menu-items` (`:264-284`) gains **Check address** for an IDN card with a host (`rig-card-check-<id>`).
- `laser-show.state.domains` (existing): NEW `:reach` in `defstate rig-ui` (`:348-357`), default `{}`, with its doc.

**FL3 (the OS's reason)**
- `laser-show.output.discovery`: `interface-data` adds `:networks [{:address "192.168.1.20" :prefix 24}]`; NEW pure `(on-networks? ip interfaces)` → true, false, or nil when the address isn't IPv4.
- The scan effect (`events/core.clj:302-314`) adds `:os` to both results (honest-status P3 adds `:networks`).
- honest-status's `words/scan-summary` takes `:os` and the reach map (§7.4). NEW `words/check-sentence [reach os]` replaces FL2's `reach-text` body, which then calls it. The scan-failed sentence uses the same `:os` rule.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:rig-ui :reach id]` NEW, §7.2's map | UI state, the session's (rig-ui is never saved or undone, `domains.clj:348-350`; New and Open keep it, `persistent.clj:215-232` doesn't reset `:rig-ui`) | `h/with-checks` (from `:projectors/add-manual`, `:projectors/submit-manual-form`, `:projectors/update-settings`, `:projectors/check-address`, `:idn/start-multi-streaming`) and `:projectors/check-result` | no |
| a check's socket | a local in `hello/check-unit`, on the effects pool, closed in `finally` | the `:projectors/check` effect | — |
| `[:rig-ui :last-scan]` | honest-status P3's; FL3 adds `:os` | `:projectors/scan-complete`, `-failed` | no |

The view reads reach through `subs/projector-reach` (into `subs/rig-cards`, consumed by `rig-strip/card-status`); honest-status P4's `laser-tiles` reads it as `:reply` (`01-contract.md` §3). A result is matched to its request by `:check-id`. A removed projector's entry is dropped by `projector-reach`, and by `:projectors/remove` (`projector.clj:418-440`), which dissocs it.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:projectors/scan-network` | yes (`projector.clj:69-74`) | Scan (`rig_strip.clj:87`), start-up (`app.clj:226`) | yes; unchanged |
| `:projectors/scan` effect | yes (`core.clj:302-314`) | that handler | effect; FL1 changes what IDN's discoverer sends, FL3 adds `:os` |
| `:projectors/add-manual`, `:projectors/submit-manual-form` | yes (`projector.clj:202`, `:258`) | the dialog's Add (`add_projector_manual.clj:132`) | yes; FL2 adds `:projectors/check` |
| `:projectors/update-settings` | yes (`projector.clj:281`) | the inspector's host and port fields | yes; FL2 adds a check on a host or port change |
| `:idn/start-multi-streaming` | yes (`connection.clj:7-10`) | Stream (`toolbar.clj:277`) | yes; FL2 adds one check per On IDN laser |
| `:projectors/check-address {:projector-id}` | NEW | the card menu (`rig_strip.clj` `card-menu-items`) | yes |
| `:projectors/check [{:projector-id :check-id :host :port} …]` effect | NEW (`events/core.clj`) | `h/with-checks`, from the handlers above | effect: one socket per entry on the pool, ≤ 2 × 1000 ms each |
| `:projectors/check-result {:projector-id :check-id :reach :os :networks}` | NEW | the effect's `:done` | yes |

The show lock refuses `:projectors/add-manual` and `:projectors/update-settings` already (`events/show_lock.clj:26`). It refuses neither NEW event, since neither changes the show.

## 7. Data examples and invariants

### 7.1 FL1: which addresses the scan asks

| `:broadcast-address` | `:broadcast-addresses` | Scan requests go to |
|---|---|---|
| `"255.255.255.255"` | `["192.168.1.255" "10.0.0.255"]` | 255.255.255.255, 192.168.1.255, 10.0.0.255 |
| `"255.255.255.255"` | `[]` (no network up) | 255.255.255.255 |
| `"192.168.1.255"` | `["192.168.1.255"]` | 192.168.1.255, once |

| Replies | Listed |
|---|---|
| unit A from 192.168.1.50, twice (it heard 255.255.255.255 and 192.168.1.255) | A at 192.168.1.50, once |
| A from 192.168.1.50 and from 10.0.0.50 (two cables) | two rows, one per address (the rig's matching decides, as today) |
| the send to 10.0.0.255 throws, the others go | whatever answered the others; the scan doesn't fail |
| every send throws | the first send's exception, as today (`scan-failed`) |

### 7.2 FL2: what a check returns (`[:rig-ui :reach id]`)

```clojure
{:state :checking :check-id #uuid "…" :batch nil :host "10.0.0.5" :port 7255}
{:state :answering :check-id #uuid "…" :batch #uuid "…" :host "10.0.0.5" :port 7255
 :address "10.0.0.5" :unit-name "StageMate Truss" :unit-id "…" :outputs [{:service-id 1 :name "Laser"}]}
{:state :silent :check-id … :host "10.0.0.5" :port 7255 :address "10.0.0.5"}
{:state :failed :check-id … :host "truss.local" :port 7255
 :error "java.net.UnknownHostException: truss.local" :class "java.net.UnknownHostException"}
```

`:outputs` lists laser outputs only (`filter-laser-services`); a unit whose service map never comes is `:answering` with `:outputs []`. A projector with `:service-id` that isn't in a non-empty `:outputs` gets `:missing-output 3` added: the unit answers but has no laser output 3.

### 7.3 FL2's words on the card (before FL3)

| Card | Reach | Card line (tone) | Tooltip |
|---|---|---|---|
| not streaming | `:checking` | Checking 10.0.0.5… (muted) | |
| not streaming | `:answering` | Answers · StageMate Truss (muted) | 10.0.0.5 answered an IDN-Hello check at 14:02: 1 laser output |
| not streaming | `:answering`, `:missing-output 3` | Answers, but has no output 3 (amber) | its outputs: 1 Laser |
| not streaming | `:silent` | No answer from 10.0.0.5 (amber) | Nothing answered within 1 s. Check the laser's power, cable and address. A firewall can block answers even when the laser receives. |
| not streaming | `:failed` | Couldn't check truss.local (amber) | the raw `:error` (FL3 makes this a sentence) |
| streaming 60 fps | `:answering` | Streaming · 60.0 fps (as today) | + "Answered at Stream on" |
| streaming 60 fps | `:silent` | Streaming · 60.0 fps · no answer (amber) | as `:silent` above |
| error (any) | any | the error, as today (honest-status P1's words) | |
| never checked, scan ran, not found | nil | Not found in the last scan (as today) | |
| never checked, not found, then `:answering` | `:answering` | Answers · StageMate Truss: `:found?` is true | |

**Stream-on notice** (warning, one per batch, rewritten as each result comes in): with Truss and Balcony silent, "2 lasers didn't answer at Stream on: Truss, Balcony. They may not get the show: check their cables, or a firewall."; one: "Truss (10.0.0.5) didn't answer at Stream on…". Nothing is posted when every laser answers.

### 7.4 FL3: the OS's reason (extends honest-status §7.6)

| Situation | Sentence |
|---|---|
| `:macos`, scan or check failed with `NoRouteToHostException`, or "No route to host" in the error | macOS is keeping Laser Show off the local network. Turn Laser Show on in System Settings → Privacy & Security → Local Network, then Scan again. |
| `:windows`, scan found none | (honest-status's empty-scan sentence) + Windows Firewall may be blocking the answers: allow Laser Show on Private networks (Windows Security → Firewall & network protection → Allow an app). |
| `:linux`, scan found none | … + A firewall (ufw, firewalld) may drop the answers: allow UDP from port 7255. |
| `:macos`, scan found none, no error | … + If macOS asked about the local network, allow it in System Settings → Privacy & Security → Local Network. |
| scan found none, and a card's reach is `:answering` | The scan found nothing, but Truss (10.0.0.5) answers when asked directly: a firewall is probably dropping the scan's answers. |
| check `:silent`, and `on-networks?` is false | 10.0.0.5 isn't on this computer's networks (192.168.1.x on en0). Put the laser and this computer on one network, or check its address. |
| check `:failed`, `UnknownHostException` | Can't find truss.local on the network: check its name, or use its IP address. |
| `:other` OS, or an unknown error | honest-status's sentence, with the raw text in the tooltip |

`on-networks?` examples: `("192.168.1.50" [{:networks [{:address "192.168.1.20" :prefix 24}]}])` → true; `("10.0.0.5" same)` → false; `("fe80::1" same)` → nil (no sentence).

### 7.5 FL0: the Supported hardware table

| Hardware | How | Status (README's words) |
|---|---|---|
| Any DAC that speaks IDN (IDN-Hello + IDN-Stream) | built in: Scan, or Add Manual → IDN | Checked against idn-mock-receiver; not yet run on a real DAC (manual check H1) |
| ILDAWaveX16 V1/V2 | built in (IDN), or the ILDAWave add-on (ILW, UDP) | add-on: checked against a fake board, not yet run on one |
| No laser: idn-mock-receiver | Add Manual → IDN, `127.0.0.1` | shows what each laser would get, on screen |
| Anything with an SDK | an LSPS bridge you write (`docs/OUTPUT_DRIVERS.md` §3) | one-way UDP, any language |
| Helios, Ether Dream, LaserCube, Pangolin FB3/FB4 | not yet (Q5) | — |

The README names no DAC as "working" until its manual-check row is ticked. It claims nothing about third-party IDN adapters, which nobody here has run.

### 7.6 Invariants (these become tests)

1. **A check never starts or stops light.** `:projectors/check-result` and `:projectors/check-address` change only `[:rig-ui :reach]` and `[:ui :notice]`. `h/with-checks` never touches `:enabled?`, `[:backend :streaming]` or the engines.
2. A check sends only IDN-Hello's scan request and service map request, 4 octets each (`01-contract.md` §1), to the projector's `host:port`, from its own socket. No IDN-RT byte changes.
3. A result whose `:check-id` isn't the stored one, or whose projector is gone, changes nothing.
4. At most one check per projector is current; a new one replaces the old (`:check-id`).
5. "No answer" is never shown as an error, and never claims the laser receives nothing (Q4).
6. FL1: every scan address gets exactly one request, and each `[unit-id address]` is listed once.
7. `[:rig-ui :reach]` is never saved or undone.
8. The OS is read in effects only (`app-dirs/platform`); subs and words get it as data.

## 8. Tests (named test vars + fixtures)

No hardware and no network beyond loopback. Hello tests use a redefined `hello/send-packet` and `hello/receive-packet` (as `hello_test.clj:162-169` does), or idn-mock-receiver on loopback (`fake-dac`'s `dac/start!`).

**FL0.** `laser-show.docs-test` stays green (`doc-code-names-resolve` and `prose-names-resolve` read README.md). Rows to add to `plans/2026-11-25-manual-checks.md`, for the integrator:
- the packaged macOS app's first Scan: the Local Network prompt appears; Deny gives FL3's sentence; Allow, then Scan, finds the DAC;
- Windows: Cancel on the firewall prompt, then Scan finds nothing and Check address answers (FL3's firewall sentence); Allow fixes the Scan;
- a laptop on Wi-Fi with the DAC on Ethernet: Scan finds it once (FL1);
- unplug a DAC's cable, press Stream: the notice names it within 2 s (FL2).

**FL1** (the pin first, on today's code: `01-contract.md` §2)
- NEW `laser-show.idn.hello-test/scan-requests-as-before-test`: one address gives one `10 00 00 01` to it, port 7255. Recorded before the change, green after.
- NEW `hello-test/every-address-gets-one-scan-request-test`, `a-unit-heard-twice-is-listed-once-test`, `one-failing-address-skips-only-itself-test`, `every-address-failing-rethrows-test`.
- NEW `laser-show.output.discovery-test/idn-scans-every-interface-test`.
- Changed on purpose (they pin the call): `test/laser_show/events/core_test.clj:1010`, `:1127`; `test/laser_show/ui_test/discovery_drivers_test.clj:100` expect `[["255.255.255.255" "192.168.1.255" "10.0.0.255"] 3000 1000]` (or the redefined interfaces' list).
- Focused: `clj -M:<platform>:test -n laser-show.idn.hello-test -n laser-show.output.discovery-test -n laser-show.events.core-test`; `clj -M:test-ui:<platform>:test-ui-headless -n laser-show.ui-test.discovery-drivers-test`.

**FL2**
- NEW `hello-test/check-unit-answers-test` (idn-mock-receiver on loopback, its port: `:answering` with its unit name and outputs), `check-unit-silent-test` (a bound loopback socket that never answers: `:silent` within 2 × the timeout), `check-unit-unknown-host-test` (`"x.invalid"`: `:failed` with the class), `check-sends-only-hello-requests-test` (the recorded datagrams are `10 00 00 01`, then `12 00 00 01`, to host:port).
- NEW `laser-show.events.projector-handlers-test/add-manual-checks-the-address-test`, `host-edit-checks-again-test`, `stale-check-result-changes-nothing-test`, `check-result-for-a-removed-laser-changes-nothing-test`, `check-never-turns-a-laser-on-or-off-test` (every result state × enabled true/false: `:enabled?` and `[:backend :streaming]` are equal before and after), `stream-on-notice-names-the-silent-lasers-test`.
- NEW `laser-show.events.connection-handlers-test/stream-on-checks-each-on-idn-laser-test` (a NEW test namespace, since none tests `connection.clj` yet; two On IDN lasers, one Off, one LSPS: two checks, one batch; `:multi-engine/start` unchanged).
- NEW `laser-show.views.tabs.projectors-test/reach-text-test` (§7.3's table), `laser-show.subs-test/answering-reach-counts-as-found-test`.
- Changed on purpose: `projector_handlers_test.clj:1453` `add-manual-idn-unchanged-test` (the projector map is unchanged; the result also holds `:projectors/check`), and `:230`, `:245` if they compare the whole result.
- NEW UI `laser-show.ui-test.rig-strip-test/add-manual-says-whether-it-answers-test` (idn-mock-receiver on loopback: Add Manual `127.0.0.1` and the mock's port; `ui/wait-for!` "Answers · …"); `check-address-menu-item-test` (`#rig-card-check-<id>`).
- Focused: the namespaces above, plus `laser-show.ui-test.setup-dialogs-test`.

**FL3**
- NEW `laser-show.status.words-test/os-scan-sentences-test` (§7.4's rows), `check-sentence-test`; `laser-show.output.discovery-test/on-networks-test` (the three examples); `laser-show.events.core-test/scan-result-carries-the-os-test`.
- Error fixtures come from real exceptions: `(u/error-text (java.net.NoRouteToHostException. "No route to host"))`. The macOS text that a packaged app really gets is *inferred* until the manual check.

**Not needed:** a contact sheet (no frame changes), the output-runtime walk (no engine or driver lifecycle change: `:multi-engine/start` is returned as before), `Safety-reviewed:` (no safety-stage file), `Oracle-change:` (no oracle file, and idn-mock-receiver's pin doesn't move).

## 9. Out of scope / alternatives considered

- **IDN-Hello ping (0x08) instead of a unicast scan.** A ping proves reachability only, while a scan reply also names the unit and leads to its service map. The spec offers the scan for this (§4.1). Rejected.
- **A check inside the IDN driver** (`:status` with a reader thread, as add-ons do). That's the engine lifecycle (tier 2, rule 4) and belongs to the later IDN-RT acknowledge plan, honest-status decision 10. Rejected here.
- **A periodic check while streaming:** Q3's second option.
- **The installer adds a firewall rule** (Windows MSI custom action, Linux packaging). It needs elevation and belongs to release-build. Rejected for the alpha; FL0 documents the manual steps.
- **A network picker** (the `:broadcast-address` no UI sets). FL1 makes it unneeded for the common case. Later, with tech-debt/07.
- **A first-run checklist or Go Live control** (simple-ux S1, 01 F7). It's the path to light inside the app; FL0's README walkthrough is the alpha's stand-in. Unplanned here.
- **Detecting the macOS Local Network state directly.** There's no Java API for it; the errno is the only signal (*inferred*).
- **Replace or refactor (rule 12):** a refactor in place. FL1 widens `discover-devices`' argument (callers: `discover-devices-with-services`, `hello.clj:311`; `idn-devices`, `output/discovery.clj:62`; idn-mock-receiver's interop test, outside this repo, which follows in its own repo as tech-debt/07 P2 already plans). FL2 adds a function and an effect. No saved file, add-on API or driver map changes, so `persistent_test` and the add-on tests aren't at risk.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| docs | `first-light/fl0` | `README.md` (its Output section, a First light section after Installation, the presets line), `docs/MACOS_SETUP.md:284` | `laser-show.docs-test` | `license-exception/notices`, release-build P5 |
| scan | `first-light/fl1` | `idn/hello.clj` (`discover-devices*`), `output/discovery.clj` (`idn-devices`), the three call pins | §8 FL1 | the owner's Q2 |
| check | `first-light/fl2` | `hello/check-unit`, the `:projectors/check` effect, `projector.clj`'s check handlers, `connection.clj`'s start, `subs/projector-reach`, `rig_strip.clj`'s `reach-text` and menu, `domains.clj` `:reach` | §8 FL2 | FL1 |
| words | `first-light/fl3` | `output/discovery.clj` (`interface-data`, `on-networks?`), the scan effect's `:os`, `words/check-sentence` and `scan-summary`'s `:os` | §8 FL3 | FL2, and honest-status's words (Q1) |

**Seams.**
- **tech-debt/07:** P2 moves `discover-devices`, `check-unit` and the sockets into `idn/discovery.clj` and `idn/udp.clj`, carrying FL1's and FL2's tests with them. P3 rewrites `discover-devices`, keeping §7.1. Whichever lands second rebases. If its P1 golden lands first, FL1's pin is a golden entry, not a new test.
- **honest-status:** P1 rewrites `card-status-text`'s error branch; FL2 adds its reach branch, and the later one rebases. P4's `laser-tiles` reads `subs/projector-reach` as `:reply` (`01-contract.md` §3). P2 can make the Stream-on notice a problem row.
- **safe-by-default P2:** it makes Add Manual add Off and words the dialog "It's added off"; the check runs either way.
- **release-build P3 and P5:** P3's Info.plist `NSLocalNetworkUsageDescription` (its §4) is what makes macOS ask at all in a packaged build; FL3's sentence is for when the answer was no. P5 writes `INSTALL.md` and cuts README's Installation (`README.md:26-42`) to a download table; FL0's First light section goes after that table and links `INSTALL.md` for the firewall and Gatekeeper steps rather than repeating them.
