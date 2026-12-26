# Status you can trust: one band, honest laser tiles, a problems list

**Status:** In progress: P0 (`d1f50c93`), P1 (`58ad3daca`) and P2 (`9a2b671bc`) built, P3 was P0's; P4 and P5 open ([as-built-wording.md](as-built-wording.md), [as-built-status.md](as-built-status.md))   **Last verified against:** 9a2b671bc (§7.1, §7.2 and §8's P1, P2; §1–§6's line numbers are 426648c2's)
**Depends on:** none   **Supersedes:** none   **Related findings:** 08 ER-2, ER-3, ER-4, ER-5, ER-9, ER-10, ER-11; 04 LV-3, LV-7, LV-9; 01 FR-2, FR-3, FR-4, FR-11, FR-12; 05 RS-6, RS-12; 06 IN-8; 07 HX-1; 09 TA-9, TA-13

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. First-light Q1 ★: this plan's wording (P3, the plain-words part of P1, grey for off, P4's empty-pane text) is built first, as a phase of its own.

One **status band** under the toolbar, on every tab, says the state of the whole show: BLACKOUT, NO OUTPUT, OUTPUT OFF, DEGRADED, STARTING, SHOW LOCK, LIVE or LASERS OFF. One pure function derives it from app state (§7.1), names what is wrong in plain words and links to where it is fixed. Failures stop being 6-second notices: they go into a **problems list** that stays, beside the live conditions that clear themselves (§7.2). Laser errors, Open, Save, the OSC port and the scan say what happened in sentences, with the raw text a hover away (§7.3). A **laser strip** in the preview header shows each laser's real state in rig order, "off" is grey everywhere, and a lost MIDI input, a dropped Link or a lost CDJ network turns the band amber.

Nothing here changes the output path, a saved file's format or the safety stage. IDN reachability on the wire (the IDN-RT acknowledge, 04 MR5) is a later Tier 2 plan; its slot is reserved here (§7.5).

P0, the words first, is built (first-light Q1 ★): the scan's result in words on Projectors, a card's laser error as a sentence, grey for off on the toolbar's dot, and empty preview panes that say why. P1 (the band) and P2 (the problems list) are built, and P3 with them: [as-built-status.md](as-built-status.md) says where the build differs from §4–§10. Next is P4 (the laser strip) or P5 (input devices), whichever the owner picks. P5 is smaller than §4 says: the device worker already lists the MIDI inputs every 3 s and keeps `:pulled-devices`, so its MIDI row only needs `status.problems` to read it. Read the as-built note, then §7.

### Decisions for the owner

1. **Where the band goes.** ★ A 28 px full-width band between the toolbar and the tab bar, on every tab. It takes over the toolbar's streaming pill and words and the LOW FPS chip; their node ids move with them. The toolbar keeps the Stream button, and the OUTPUT OFF chip beside ■, which is the transport's own feedback and dark-means-dark's to word. *Otherwise:* under the tab bar, closer to the content but with the tabs between the controls and the state; or the toolbar keeps its status too, so two places say the same thing and dark-means-dark's toolbar BLACKOUT has about 200 px less room.
2. **The states and their order.** ★ BLACKOUT, then NO OUTPUT because every laser fails, OUTPUT OFF (Stop holds cues), NO OUTPUT because nothing can go out while cues play, DEGRADED, STARTING, SHOW LOCK, LIVE, LASERS OFF (§7.1). A waiting learn (a chip, then controls-map's learn bar under the band) and the show lock stay visible whatever the state. *Otherwise:* for example SHOW LOCK above DEGRADED, so a failing laser under the lock shows only in the problems chip; or NO OUTPUT by a setting in grey rather than amber, calmer while someone programs with Stream off, but quieter for the operator who forgot Stream.
3. **State colours** (HX-1). ★ State tokens in `theme.clj`: live green, attention amber (DEGRADED, NO OUTPUT by a setting, OUTPUT OFF), failure red (failures only), BLACKOUT vermillion `#D55E00` (the design language's), SHOW LOCK violet, off grey. Perform's SHOW LOCK switch turns violet. *Otherwise:* today's four accents; BLACKOUT and a failure stay the same red.
4. **A laser below its minimum fps makes the show DEGRADED** (design E's OVERLOADED). ★ Yes: "Stage Left draws 14 fps (its minimum is 20)". *Otherwise:* only a problem row and its tile; the band stays LIVE.
5. **Do failures still flash in the status bar?** ★ Yes: a new stored problem also shows its sentence in the notice slot for 6 s, where the eye may be, and the slot no longer shrinks first; the row stays in the list after the notice goes. Feedback that isn't a failure ("Show lock is on: Move Cell refused…", "Nothing to paste here", "Offset list copied: 3 tracks.") stays a notice only. *Otherwise:* failures go to the list only. That is quieter, but a new failure is easy to miss.
6. **A MIDI input that vanishes.** ★ While one is connected, the device worker lists the inputs every 3 s. One that is gone is "lost": the band is DEGRADED and what its keys held lets go. It reconnects by itself, with a notice, when it is listed again. *Otherwise:* it stays lost until Reconnect is clicked; nothing reopens unasked. Either way, whether the OS's Java Sound lists an unplug or a replug while the app runs is *inferred* until the hardware check (§8 P5).
7. **Stored problems last the session.** ★ They live in `[:ui :problems]`: never saved, never undone, kept across New and Open (they are about this machine), at most 20, each dismissed with ✕ or Clear all. Live rows can't be dismissed; they go when fixed. *Otherwise:* New and Open clear them, and a failed save of the last show vanishes with it.
8. **The preview panes.** ★ Keep the saved layout and targets. Add the laser strip above the panes, give a pane that shows a laser that laser's state, and say why a pane is empty ("Nothing aimed at Left"). *Otherwise:* panes default to one per laser in rig order (TA-9). That changes a saved pref's default (`state/domains.clj:293-298`) and needs a rule for rigs bigger than the layout.
9. **Perform's two red banners.** ★ NO OUTPUT's goes: the band says it on every tab, errors included, and on Perform it is 34 px with 18 px words, readable from 2 m. BLACKOUT's stays, as dark-means-dark words it, so Perform says BLACKOUT twice, once in the band and once on the instrument. *Otherwise:* both go and only the band says BLACKOUT on Perform, which takes dark-means-dark's banner words into the band's text.
10. **IDN reachability** (overview Q13). ★ Yes, in a later Tier 2 plan: the IDN-RT acknowledge, at most once a second. This plan reserves the `:reply` key and the words "Sent", "Answering" and "No answer for 3 s". *Otherwise:* the tiles say "Sent" for good; honest, but a switched-off laser still looks healthy.

**Free tightening, not a decision:** the band and the problems list never start light. Their actions open a card, a tab or a file chooser, cancel a learn, retry a write or a connection, rescan, or turn a laser **off** (§7.7, invariant 1). Stream stays the toolbar's button.

### Phases

| Phase | Branch | What the user gets | Size | Tier |
|---|---|---|---|---|
| P0 ✓ | `first-light/all` | the words first (first-light Q1): the scan's result in words (P3's whole), laser errors in sentences on the cards (P1's `words/laser-error`), grey for off (P1's `status-indicator-off`), empty panes that say why (P4's `empty-message`) | S | 1 |
| P1 ✓ | `kept-plans/status` | the band on every tab; plain words for laser errors; grey for off; NO OUTPUT when every laser fails | M | 1 |
| P2 ✓ | `kept-plans/status` | the problems list; Open, Save, OSC, MIDI, Carabiner, add-on, scan and rig failures stay, with their reasons | M | 1 |
| P3 ✓ | P0 and P1 | the scan's result in words on Projectors and in the band | S | 1 |
| P4 | `honest-status/p4` | the laser strip; laser panes with their state; empty panes that say why; plain card captions | M | 1 |
| P5 | `honest-status/p5` | lost MIDI inputs, a dropped Link, a lost CDJ network; one Controllers line on Perform and Settings | M | 1 |

Each phase ships alone and needs only P1 (P3 and P5 also use P2's words and rows). Phase details, files and tests: §8.

### Where this plan meets the other four

- **dark-means-dark** owns what BLACKOUT, ■, Escape and Stream do, and their words. The band reads one input for them, `:dark`, shaped as that plan's `subs/dark-status` (its §5): `{:state :blackout|:stopped :held n :chip "…" :line "…"}`, or nil. Until `dark-status` exists, P1's private `dark-today` in `subs.clj` builds the same shape from `subs/vibe-blackout?` (`subs.clj:2295-2298`), `subs/held-cue-count` (`:351-357`) and `vibe-header`'s banner (`:2337-2341`); dark-means-dark's P3 swaps the reader and nothing else. The toolbar's OUTPUT OFF chip and Perform's BLACKOUT banner stay where they are, theirs. Without this plan their BLACKOUT works as it does; with it, it shows in the band.
- **controls-map** owns learn and exports `subs/learn-status` and the component `learn-bar/learn-bar` (its §7.6, §10). While that bar has something to say, the band mounts it as a second line under its own, never instead of it; the band's main line keeps its state. Until controls-map lands, P1 shows a waiting learn as a chip on the main line, from the private `binding-learn` (`subs.clj:199-203`), whose ✕ sends the existing `:input/cancel-learn` with the attempt's `:learn-id` and `:document-id` (`events/handlers/input.clj:428-435`, `:776`). Device status ("MIDI APC40 gone", "MIDI off") is this plan's (P5).
- **safe-by-default** adds its `subs/rig-problems` to this plan's `subs/problem-sources` (P1), in group `:rig`, which colours the problems chip (P2) and never the band (§7.2). Its rows use this plan's row shape (§7.2).
- **audition** owns the editors' previews; this plan owns the main Preview Grid: its header strip, the panes' state and their empty-pane words. A pane tag that wants to know whether a laser was just sent light can call `tiles/lit-frame?` on `output-runtime/thumbnail-observation`, as the tiles do (P4).

## 1. Current behaviour

**The output status.** The status thread polls each engine's driver and publishes `:output/status` at most every 250 ms, when it differs from app state (`backend/output_runtime.clj:33`, `:340-352`). The `:output/write-status` effect stores it at `[:backend :streaming :status]` (`events/handlers/connection.clj:28-34`, `events/core.clj:1105`), shaped `{:engines :wanted :pending? :projectors {id {:state :streaming|:starting|:error …}}}` (`output_runtime.clj:285-330`). A projector's state comes from its engine's stats and error keys only: `:streaming` once a frame was sent (`:256-283`). The IDN driver has no `:status` and reads nothing back (`idn/driver.clj:201-236`, `:283-299`), so "Streaming" means the last driver call returned (ER-2, LV-3, FR-3). The card thumbnail's tooltip admits it (`views/components/preview.clj:225-227`). `idn/hello.clj` has the acknowledge request and reply codes (`:29`, `:33`) and `ping-device` (`:520`); nothing calls them while streaming.

**The toolbar.** `subs/connection-status` (`subs.clj:663-728`) turns that status into a state (`:stopped :stopping :starting :mixed :streaming :error :idle`), a text ("Streaming to 3 of 4 · 1 error") and error strings "<name>: <error>". The toolbar shows a pill, the text with the errors only in its tooltip, a Projectors… link only in `:idle`, and Stream/Stop (`views/toolbar.clj:277-315`). The pill is red for both `:stopped` and `:error` (`:239-243`, `css/layout.clj:56-63`; ER-11, HX-1). Beside it are the OUTPUT OFF chip while Stop holds cues (`toolbar.clj:245-257`) and the LOW FPS chip, the only status that opens a laser's card (`:259-275`, `:ui/reveal-projector`, `events/handlers/ui.clj:20-28`).

**Perform.** Two 28 px red banners: BLACKOUT (`views/tabs/perform.clj:25-36`, text from `subs.clj:2323-2342`) and NO OUTPUT, which fires only for `:stopped`, `:stopping` and `:idle` and only once vibe mode has played (`subs.clj:2920-2931`, `perform.clj:38-50`). "0 of 4 streaming · 4 errors" shows no banner (ER-3). The status line says "Output: …" in grey and "MIDI: <names> ✓" (`perform.clj:161-188`). The SHOW LOCK switch turns red, as BLACKOUT does (`css/vibes.clj:88-102`). Other tabs show none of this (LV-7).

**The status bar.** One notice slot, `[:ui :notice] {:id :text :level}` (`state/domains.clj:168-169`), written by `h/show-notice` and cleared after `notice-ms` = 6000 or on a click (`events/helpers.clj:69-87`, `events/handlers/ui.clj:87-94`). A new notice replaces the last (`h/merge-notice` joins two in one turn, `helpers.clj:91-127`). The notice has no minimum width, so it gives way with Output's value, the only other item without one (`views/status_bar.clj:46`, `:61-84`, `:227`): "Could no…" in `screens/extra/open-broken-project.png`. New and Open clear it (`state/persistent.clj:325`). About 30 call sites use `h/show-notice`; the failures among them:

| Failure | Where | What it says |
|---|---|---|
| Open | `events/handlers/menu.clj:276-280` | "Could not open friday.zip": no reason |
| Save | `menu.clj:309-315` | "Could not save friday.zip": no reason |
| why | `state/persistent.clj:412-425`, `:443-486`; `events/core.clj:343-369` | `read-project` returns nil and `write-project!` false; the reason is only logged, and the effects pass only `:file-path` |
| scan failed / warnings | `events/handlers/projector.clj:270-272`, `:278-288` | "Could not scan the network: …" / the warnings |
| rig unreadable at start | `app.clj:205-212`, `events/handlers/rig.clj:144-150` | the recovery sentence, for 6 s; the startup scan can replace it (`app.clj:276-278`) |
| rig not written | `rig.clj:122-132` | "Rig not saved: <reason>" (also the Projectors line with Retry, `views/components/rig_file_status.clj:27-39`) |
| OSC port | `events/handlers/input.clj:200-223`, `input/devices.clj:167-182` | "Could not listen for OSC on port 9000": not that it is in use |
| MIDI connect | `input/devices.clj:146-148`, `input.clj:69-75` | "Could not connect to MIDI input X" |
| Carabiner | `events/handlers/timing.clj:400-401` | "Could not connect to Carabiner", only for a Connect by hand |
| CDJ network | `events/handlers/djlink.clj:193-194` | the connection's sentence ("Lost the CDJ network. Check the cable…", `input/djlink.clj:69-91`) |
| add-on install | `events/handlers/addons.clj:63-66` | "Could not install x.jar: <reason>" |

**Words.** A laser's error is `output-errors/message`: an ex-info's message as it is, any other Throwable's class and message, by design (`backend/output_errors.clj:23-34`). The card prefixes "Error: " and cuts at three lines (`views/components/rig_strip.clj:68-84`, `:205-247`), so "java.net.UnknownHost Exception: …" hides the host (`screens/extra/projectors-laser-error.png`; ER-4, RS-12). The card's dot is red for an error and muted when off (`rig_strip.clj:52-66`, `:229-233`). Thumbnail captions are "Driver frame", "Empty frame", "Unknown", "Stale" (`preview.clj:215-223`). The rig writer already turns exceptions into reasons (`state/rig_store.clj:61-70`); the project path doesn't.

**Scan.** Scan reads "Scanning..." until the result (`rig_strip.clj:125-130`). A result with no warnings or moves posts nothing (`projector.clj:270-273`); `[:rig-ui :scanned?]` is set (`:267`) but the header ignores it: "No lasers yet: Scan finds them…" before and after (`rig_strip.clj:105-114`; ER-10, FR-2, RS-6). IDN scans one broadcast address for `TIMEOUT_MS` = 3000 (`output/discovery.clj:22-25`, `:62-84`), and `discovery/interfaces` already reads the machine's networks (`:38-48`).

**Input devices.** The device worker answers requests only (`input/devices.clj:1-32`, `:194-209`). `[:backend :input :midi :connected-devices]` changes only on Connect and Disconnect (`events/handlers/input.clj:127-165`); nothing lists the inputs again, so an unplugged pad keeps its ✓ (`perform.clj:177-182`; LV-9, IN-8). MIDI switched off keeps the ✓ too (`input.clj:86-92`). A Carabiner that drops turns Link off silently unless the connect was by hand (`timing.clj:383-402`; ER-9).

**Preview panes.** Default panes are Master, Left, Right and Center (`state/domains.clj:293-298`). A group pane shows only cues aimed at that group, and every empty pane says "No Preview" (`preview.clj:148-181`; FR-11). A laser's pane shows its frame before calibration and safety, with nothing saying so or saying it fails (`preview.clj:4-10`, `:472-517`; TA-9).

## 2. Root cause

1. **No single answer to "what state is the show in?".** Each view derives its own slice from different subscriptions: the toolbar from `connection-status`, Perform from `vibe-output-banner` (three states), the status bar from `output-health-text` (`status_bar.clj:187-212`), the cards from `output-status-text`. Each drops something, and the error case falls between them.
2. **A failure has one home, and it is temporary.** `[:ui :notice]` holds one text and a timer. There is no place for a failure that should stay, nor for a condition that is true until it is fixed.
3. **Reasons are lost below the handlers.** The project I/O returns nil or false, and its effects forward only the path.
4. **No sentence layer.** Raw `class: message` text, correct for the log, goes straight to the views.
5. **Presence is never re-checked.** The device worker only answers requests, and the Link handler only tells a connect it was asked for.
6. **No state colours.** The theme has intent accents (`css/theme.clj:79-86`), so each component maps its states onto success, warning and danger, and off falls on danger.
7. *(Out of scope.)* Nothing reads a laser's reply on the wire (ER-2); §7.5 reserves its slot.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `subs/connection-status` (`subs.clj:663-728`) | the band's output input; its `:status-text` stays the count label, word for word |
| `subs/held-cue-count`, `subs/playing-cues`, `subs/playing-shows` (`subs.clj:351-357`, `:392-404`, `:3205-3219`) | OUTPUT OFF, and "cues play" for NO OUTPUT; not the private `lit-cue-count` (`:2312-2315`), which dark-means-dark removes |
| `subs/vibe-blackout?`, `vibe-header`'s banner (`subs.clj:2295-2298`, `:2337-2341`) | BLACKOUT and its words, through `:dark`, until `subs/dark-status` exists |
| `subs/vibe-show-lock` (`subs.clj:2905-2910`), private `binding-learn` (`:199-203`) | the SHOW LOCK state and chip; the learn chip |
| `subs/low-fps-projectors`, `load-warning/low-fps-text` (`subs.clj:615-630`, `toolbar.clj:259-275`) | DEGRADED's low-fps reason and its row |
| `subs/rig-cards` (`subs.clj:1885-1937`) | the strip's order, names, positions and On boxes |
| `preview/thumbnail-presentation`, `output-runtime/thumbnail-observation` (`preview.clj:229-259`, `output_runtime.clj:103-119`) | the tiles' ring: a fresh, lit driver frame |
| `h/show-notice` (`helpers.clj:73-87`) | the 6-s echo of a new stored problem (decision 5) |
| `:ui/reveal-projector`, `:projectors/set-enabled`, `:ui/set-active-tab`, `:projectors/scan-network`, `:file/open`, `:file/save-as`, `:rig/retry-write`, `:input/midi-connect-device`, `:timing/carabiner-connect`, `:addons/open-folder`, `:input/cancel-learn` (`ui.clj:20-28`, `projector.clj:545-554`, `ui.clj:15-18`, `projector.clj:115-125`, `menu.clj:633`, `:638`, `rig.clj:134-142`, `input.clj:111-117`, `timing.clj:372-381`, `addons.clj:68-72`, `input.clj:428-435`) | every action a band or problem row offers: no new action events |
| `rig-store/reason` (`state/rig_store.clj:61-70`) | moves into `status.words` as `file-reason`; the rig writer calls it there |
| `discovery/interfaces` (`output/discovery.clj:38-48`) | the scan result names this computer's networks |
| `:dispatch-later`, `:input/midi-list`, request ids (`events/core.clj:273-281`, `:1093`; `input.clj:49-62`) | the MIDI poll: a chained event and the existing list request, with a kind of its own |
| `:input/midi-disconnect-device` and its answer's `:trigger/retire :source :midi` (`input.clj:138-144`, `:153-165`) | a lost input's dead port closes and its holds let go, as a disconnect's do |
| `djlink`'s sentences (`input/djlink.clj:69-91`) | the CDJ row's text, as it is |

## 4. Changes per namespace

Three NEW pure namespaces in a NEW folder, `src/laser_show/status/`: the derivations are plain data in, plain data out, testable without cljfx, and `subs.clj` (3219 lines) only calls them. `status` joins the `core-code` and `pure-code` groups in `.clj-kondo/config.edn:58-59`, so kondo keeps it free of UI, device and `state.core` requires, and AGENTS.md's directory table gets a row ("`status/`: the status band, the problems list, laser tiles and the words for failures. Pure").

**P1, the band**
- `laser-show.status.band` (NEW): `(band inputs)` → the band map (§7.1); `(learn-label target)` → "Cue C2", "Effect D1", "HIT", "Fader 1", "Map pad Odd / Even".
- `laser-show.status.words` (NEW): `(laser-error status card)` → `{:short :text :fix :raw}` for a projector's status and its card (`:name :host :port`) (§7.3).
- `laser-show.status.problems` (NEW): `(live snapshot)` → the live rows (§7.2); P1 has the output rows only.
- `laser-show.subs` (existing): NEW `band-inputs`, `status-band`, `live-problems`, `problem-sources` (the vector of subscription fns `live-problems` reads with `fx/sub-ctx`: P1's output rows, then each plan's, as safe-by-default's `subs/rig-problems`) and private `dark-today` (the `:dark` input until `subs/dark-status` exists). `connection-status` (`:663-728`) words its `:errors` with `words/laser-error` and adds `:first-error` (the id the band links to). `vibe-output-banner` (`:2920-2931`) is deleted; its one caller is `perform.clj:42`.
- `laser-show.views.components.status-band` (NEW view): left, the dot, word, text and count; right, the learn and lock chips; under it, controls-map's learn bar when that exists. `connection-indicator` moves here from `toolbar.clj:230-243` with its ids (`streaming-indicator`, `streaming-status-label`, `streaming-projectors-link`) and a NEW `status-indicator-off` class for `:stopped` and `:idle`.
- `laser-show.views.toolbar` (existing): `connection-status` keeps only the Stream button (`toolbar.clj:305-315`); `low-fps-chip` (`:259-275`, `:333`) goes, because the band's DEGRADED says it. `output-held-chip` (`:245-257`) stays.
- `laser-show.views.root` (existing): the top v-box becomes header, toolbar, band, tab bar (`root.clj:227-230`).
- `laser-show.views.tabs.perform` (existing): `output-banner` goes (`perform.clj:38-50`, `:200`); `status-line` drops "Output:" (`:173-176`). `banner` (BLACKOUT) stays.
- `laser-show.views.components.rig-strip` (existing): `output-status-text` and `card-status-text` (`rig_strip.clj:68-99`) show `:short`, with `:text`, `:fix` and `:raw` in the tooltip; no "Error: " prefix.
- `laser-show.css.theme` (existing): NEW state tokens (decision 3) in `base-colors` and `semantic-colors` (`theme.clj:32-86`); `laser-show.css.layout` gets the band's classes and `.status-indicator-off`; `css/vibes.clj:101-102` turns SHOW LOCK violet.

**P2, the problems list**
- `laser-show.status.problems`: `(add-stored rows row now)` (one row per `:key`, newest first, at most 20), `(dismiss rows id)`, `(resolve rows key)`, `(list-rows live stored)` and `(summary rows)` → `{:count :worst :notes}`. `live` gains the rig file's row (`[:rig-file :status] :write-failed`).
- `laser-show.status.words`: `file-reason` (moved from `state/rig_store.clj:61-70`, whose one caller is `:181`), `open-failure`, `save-failure`, `listen-failure`, `connect-failure`.
- `laser-show.events.helpers` (existing): NEW `(report-problem state row now)` → `{:state}` with the stored row and `show-notice`'s echo (decision 5), `now` the event's `:time` (`h/current-time-ms`, `helpers.clj:12-19`); NEW `(resolve-problem state key)`.
- `laser-show.state.domains` (existing): NEW `:problems {:default {:stored []}}` with its doc in `defstate ui` (`domains.clj:160-253`).
- `laser-show.state.persistent` (existing): NEW `read-project-or-reason` → `{:files m}` or `{:reason s}`, and `write-project-or-reason!` → `{:written? true}` or `{:reason s}`. `read-project` and `write-project!` become one-line wrappers with unchanged contracts (`persistent.clj:412-425`, `:443-486`). The zip, its members and `persistent-state-mapping` don't change.
- `laser-show.events.core` (existing): `effect-load-project` and `effect-save-project` (`core.clj:343-369`) pass `:reason` with `:on-failed`.
- Failure handlers call `h/report-problem` instead of `h/show-notice`: `menu.clj:276-280`, `:309-315` (and the catches at `:265-274`, `:294-307` pass `:reason`); `projector.clj:270-272`, `:278-288`; `rig.clj:144-150`; `input.clj:69-75`, `:218-222`; `timing.clj:400-401`; `addons.clj:63-66`, and `handle-loaded` (`:16-26`) for each `:failed` add-on. Successes resolve their key: scan-complete, `:input/osc-started`, `:input/midi-connected`, `:timing/carabiner-connected`, `:project/mark-clean` (`events/handlers/files.clj:12`) and an Open that goes ahead (`menu.clj:261-274`).
- `laser-show.input.devices` (existing): `connect!` and `start-server!` build their sentences with `words/connect-failure` and `listen-failure` from the exception (`devices.clj:146-148`, `:180-182`), so "in use" survives.
- `laser-show.events.handlers.ui` (existing): NEW `:problems/dismiss`, `:problems/clear-all`; `events/handlers.clj:65` routes "problems" there.
- `laser-show.views.components.status-band`: the problems chip, a MenuButton with one row per problem (§10).
- `laser-show.views.status-bar` (existing): `notice-status` (`status_bar.clj:61-84`) keeps a minimum width of 360 px, or its whole text when shorter.

**P3, the scan in words**
- `events/core.clj` `effect-projectors-scan` (`:481-493`) adds `:networks (discovery/interfaces)` to its result.
- `projector.clj` scan-complete and scan-failed (`:228-288`) write `[:rig-ui :last-scan]`, NEW in `defstate rig-ui` (`domains.clj:505-513`).
- `status.words`: NEW `(scan-summary last-scan cards now)` (§7.6); `rig_strip.clj` `header-text` (`:105-114`) and the band's LASERS OFF text use it.

**P4, the laser strip**
- `laser-show.status.tiles` (NEW): `(tile inputs)` → `{:tone :word :tooltip}`; `(lit-frame? points)`.
- `subs`: NEW `laser-tiles`, from `rig-cards` (`subs.clj:1885-1937`), the output status, `calibrating-projector-id` (`:1133`), `[:projector-ui :identify]` and the band's dark reasons.
- `views/components/preview.clj`: NEW `laser-strip` under the header in `preview-grid-panel` (`:580-590`). Each tile's ring is set by a 10 Hz sampler, `clock-view/ext-clock-redraw` as `output-thumbnail` uses it (`:299-331`), which reads its projector id from the tile's `:user-data` when it samples (`docs/STALE_CLOSURES.md`), type-hinted as the file requires, so the reflection baseline doesn't rise. `preview-cell` (`:472-517`) gives a laser pane its tile's word and tone; `redraw-cell!` (`:163-181`) uses NEW pure `empty-message`; `thumbnail-looks` and `thumbnail-tooltip` (`:215-227`) get plain words (§7.5).

**P5, input devices and sync**
- `events/handlers/input.clj`: NEW `:input/midi-poll`. `handle-midi-listed` (`:102-109`) also takes a poll's answer: a connected input that isn't listed joins `:lost-devices` and is disconnected through the existing `:input/midi-disconnect-device` (`:138-144`), whose answer retires its holds (`:153-165`) and closes the dead port, so a replug is a fresh connect, not one `connect!` takes for connected (`devices.clj:131-132`). A lost input listed again is reconnected with `:input/midi-connect-device` (decision 6). `handle-midi-connected` (`:127-136`) starts the poll and drops a reconnected name from `:lost-devices`; `:input/midi-disconnect-device` on a lost name only forgets it (the row's Forget).
- `events/handlers/timing.clj`: `handle-timing-carabiner-connected` (`:383-402`) sets `[:backend :link :dropped-at]` when Carabiner drops while Link and BPM sync are on, and clears it when it connects; turning BPM sync off clears it too (`:139-142`, `:333-336`).
- `status.problems/live`: rows for a lost MIDI input, a dropped Link and a CDJ `:error`.
- `state/domains.clj`: NEW `:lost-devices #{}` and `:poll-id nil` in the MIDI defaults (`:561-567`), `:dropped-at nil` in the Link defaults (`:586-595`).
- `views/tabs/perform.clj` `status-line` (`:161-188`) and the top of `views/tabs/settings.clj` (`:35-45`) show one Controllers line from NEW `subs/controllers-line`; `midi_settings.clj` `midi-device-row` (`:36-57`) reads "Lost · Reconnect" for a lost input.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| band, live problems, tiles | derived (subs), never stored | — | — |
| `[:ui :problems :stored]` NEW, `[row …]` newest first, ≤ 20 | UI state, session | `h/report-problem` from the failure handlers (§4 P2), `h/resolve-problem` from their successes, `:problems/dismiss`, `:problems/clear-all` | no: `:ui` isn't a document root (`state/history.clj:68-71`) or in `persistent-state-mapping`; `reset-session` leaves it (decision 7) |
| `[:rig-ui :last-scan]` NEW | UI state | `:projectors/scan-complete`, `:projectors/scan-failed` | no (`[:rig-ui]`, `domains.clj:505-513`) |
| `[:backend :input :midi :lost-devices]` NEW, `#{name}` | backend status, plain data | `:input/midi-listed` (a poll's answer adds), `:input/midi-connected` (a reconnect removes), `:input/midi-disconnect-device` on a lost name (Forget removes) | no: `[:backend]` isn't a document root |
| `[:backend :input :midi :poll-id]` NEW, uuid or nil | backend | `:input/midi-connected` (starts a chain), `:input/midi-poll` (ends it) | no |
| `[:backend :input :midi :requests :poll]` NEW | backend | `:input/midi-poll` through `request` (`input.clj:49-54`) | no |
| `[:backend :link :dropped-at]` NEW, ms or nil | backend | `:timing/carabiner-connected`; BPM sync off (`:timing/toggle-link-sync`, `:timing/link-set-sync-enabled`) | no |
| a tile's ring | not app state: a painter samples `output-runtime/thumbnail-observation` on the FX thread, ≤ 10 Hz | the engines | — |

Each async result is matched to its request: the poll by `:requests :poll` (`latest?`, `input.clj:56-62`) and `:poll-id`, a scan by `[:projector-ui :scan-id]` (`projector.clj:127-133`), a learn's cancel by `:learn-id` and `:document-id`.

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:problems/dismiss {:id}`, `:problems/clear-all` | NEW | the list's ✕ and Clear all (`status_band` view) | yes |
| `:input/midi-poll {:poll-id}` | NEW | `:dispatch-later` (`events/core.clj:273-281`) from `:input/midi-connected` and from itself; a stopped app's is dropped (`guard-all`, `:1002-1015`) | yes |
| `:input/midi-list {:request-id}` effect | exists (`core.clj:1093`) | `:input/midi-poll` (kind `:poll`) | effect: the device worker (`devices.clj:198`) |
| `:input/midi-listed` | exists (`input.clj:102-109`) | the device worker (`devices.clj:198`) | yes; now also a poll's answer |
| `:input/midi-connect-device {:device-name}` | exists (`input.clj:111-117`) | a lost row's Reconnect; `:input/midi-listed` for a lost input that is listed again | yes |
| `:input/midi-disconnect-device {:device-name}` | exists (`input.clj:138-144`) | `:input/midi-listed`, once, when an input is first found lost (its answer retires the MIDI holds, `:153-165`); a lost row's Forget | yes |
| `:file/project-load-failed {:file-path :reason}` | exists; `:reason` NEW | `effect-load-project` (`core.clj:360-369`), `menu.clj:274` | yes |
| `:file/save-failed {:file-path :reason}` | exists; `:reason` NEW | `effect-save-project` (`core.clj:343-358`), `menu.clj:307` | yes |
| `:projectors/scan-complete {… :networks}` | exists; `:networks` NEW | `effect-projectors-scan` (`core.clj:481-493`) | yes |
| `:input/cancel-learn {:learn-id :document-id}` | exists (`input.clj:776`) | the band's learn chip ✕ | yes |
| `:ui/reveal-projector`, `:projectors/set-enabled` (`false` only), `:ui/set-active-tab`, `:projectors/scan-network`, `:file/open`, `:file/save-as`, `:rig/retry-write`, `:timing/carabiner-connect`, `:addons/open-folder` | exist (§3) | band and row actions | yes |
| `:output/status`, `:output/write-status` | exist, unchanged | `output_runtime.clj:350`; `connection.clj:28-34` | yes / effect |

No new effect. The only new I/O is the poll's MIDI listing (existing effect) and `discovery/interfaces` inside the scan's existing future.

## 7. Data examples and invariants

### 7.1 The band: app state → one state

*Corrected as built (2026-12-25).* Dark-means-dark and E-STOP landed after this was written, so `:dark` is today's `subs/dark-status`: `:state` is `:estop`, `:blackout` or `:stopped`, and the words are its own. E-STOP is a state of its own and comes first. Stop reads STOPPED, not OUTPUT OFF; BLACKOUT says what brings the light back; "vibe keys off" and "▶ resumes them" are gone. The table and examples below are what is built.

`band-inputs`, as plain data (the sub reads each part narrowly):

```clojure
{:connection {:running? true :state :error :status-text "Streaming to 3 of 4 · 1 error"
              :errors ["Balcony: can't find balcony-laser.invalid on the network"] :first-error :balcony}
 :lasers 4 :enabled 4      ; in the rig / On
 :lit 2                    ; grid cues and shows that play (playing-cues, playing-shows)
 :dark nil                 ; or, shaped as dark-means-dark's subs/dark-status:
                           ; {:state :estop :held 0 :chip "E-STOP" :line "E-STOP · hold E-STOP 1 s to clear it"}
                           ; {:state :blackout :held 1 :chip "…" :line "BLACKOUT · 1 cue held · Space brings them back"}
                           ; {:state :stopped :held 2 :chip "…" :line "STOPPED · 2 cues held"}
 :locked? false
 :learn nil                ; or {:target {:type :trigger-cue :target [2 1]} :learn-id #uuid "…" :document-id #uuid "…"}
 :live [{:id [:laser :balcony :error] :group :output :level :error :text "Balcony: can't find …"
         :go {:event/type :ui/reveal-projector :projector-id :balcony}
         :actions [{:label "Open card" :event {:event/type :ui/reveal-projector :projector-id :balcony}}
                   {:label "Turn off" :event {:event/type :projectors/set-enabled :projector-id :balcony :enabled? false}}]}]
 :last-scan nil}           ; P3
```

`(band inputs)` → `{:state :tone :word :text :action :count :dot :chips}`. `:count` is always `:status-text`, word for word, and `:dot` is `:connection :state`. The first rule that holds wins:

| # | Rule | State · tone | Word |
|---|---|---|---|
| 1 | `:dark :state` is `:estop` or `:blackout` | that state · dark | E-STOP / BLACKOUT |
| 2 | running, settled, wanted ≥ 1, none streaming, all failing | `:no-output` · fault | NO OUTPUT |
| 3 | `:dark :state` is `:stopped` (it has cues held) | `:held` · attention | STOPPED |
| 4 | `:lit` > 0 and (not running, or wanted = 0) | `:no-output` · attention | NO OUTPUT |
| 5 | a live row in `:output`, `:input` or `:sync` at `:warning` or `:error` | `:degraded` · attention | DEGRADED |
| 6 | `:connection :state` is `:starting`, `:mixed` or `:stopping` | `:starting` · off | STARTING / STOPPING |
| 7 | `:locked?` | `:locked` · lock | SHOW LOCK |
| 8 | running and all wanted streaming | `:live` · live | LIVE |
| 9 | otherwise | `:off` · off | LASERS OFF |

Chips, right to left of the problems chip: SHOW LOCK while `:locked?` and the state isn't `:locked`; LEARNING while `:learn` (until controls-map's learn bar takes that place as the band's second line). For E-STOP, BLACKOUT and STOPPED the word is `:dark :line` up to its first " · " and the text is the rest, so their words stay `dark-status`'s. Examples (the rows the questions ask for), in today's words:

| Situation | Band, as it reads | Click on the text |
|---|---|---|
| first run: no laser, Stream off | LASERS OFF · No laser yet: Scan finds one, or Add Manual… · Not streaming | Projectors tab |
| lasers, none On, Stream on, nothing plays | LASERS OFF · No laser is On · No projectors enabled | Projectors… |
| the same while a cue plays | NO OUTPUT · A cue plays, but no laser is On · No projectors enabled | Projectors… |
| Stream off while 2 cues play | NO OUTPUT · 2 cues play, but Stream is off · Not streaming | — |
| Stream off, nothing plays, lasers On | LASERS OFF · Stream is off · Not streaming | — |
| all streaming | LIVE · Streaming to 4 of 4 | — |
| one erroring | DEGRADED · Balcony: can't find balcony-laser.invalid on the network · Streaming to 3 of 4 · 1 error | Balcony's card |
| all erroring | NO OUTPUT · Balcony: can't find balcony-laser.invalid on the network (+3) · 0 of 4 streaming · 4 errors | Balcony's card |
| Stop holds 2 cues | STOPPED · 2 cues held · Streaming to 4 of 4 | — |
| E-STOP | E-STOP · hold E-STOP 1 s to clear it · Streaming to 4 of 4 | — |
| BLACKOUT, nothing held | BLACKOUT · start something to bring the light back · Streaming to 4 of 4 | — |
| BLACKOUT, a cue held | BLACKOUT · 1 cue held · Space brings them back · Streaming to 4 of 4 | — |
| show lock on, all well | SHOW LOCK · Edits are refused; playing isn't. Unlock it on Perform · Streaming to 4 of 4 | Perform tab |
| show lock on, Balcony failing | DEGRADED · Balcony: can't find … · Streaming to 3 of 4 · 1 error, chip 🔒 SHOW LOCK | Balcony's card |
| a learn waiting, all well | LIVE · Streaming to 4 of 4, chip LEARNING · Cue C2 · press a key or pad ✕ | ✕ cancels it |
| a MIDI input lost (P5) | DEGRADED · MIDI: APC40 is gone · Streaming to 4 of 4 | Settings tab |
| Stage Left below its minimum | DEGRADED · Stage Left draws 14 fps (its minimum is 20) · Streaming to 4 of 4 | its card |
| Stream just pressed | STARTING · Starting… | — |

More than one DEGRADED reason: the first by group (`:output` in rig order, then `:input`, `:sync`) and "(+N)"; the tooltip lists them all. A click on the text sends that row's `:go`, which only navigates (a card, the Settings or Projectors tab); the row's buttons stay in the list. A failure goes before a warning, whatever their order in the rig. With no laser in the rig and a cue playing: "A cue plays, but there is no laser yet". "No laser is On" becomes "The lasers that are On have no host" when some are On but none is wanted (`output_runtime.clj:56-69`). A learn for a fader reads "LEARNING · Fader 1 · move a fader or knob". Once a scan ran and found none, "No laser yet: …" becomes "No laser answered the scan at 14:02", or "The scan at 14:02 failed" (the Projectors tab's own title, `words/empty-rig-title`).

### 7.2 Where a problem comes from

*As built:* the keys, words and actions that differ are in [as-built-status.md](as-built-status.md) § P2. The three rows marked P5 aren't built.

| Problem | Live or stored | From | Level · group | Actions | Goes when |
|---|---|---|---|---|---|
| a laser fails | live | `[:backend :streaming :status :projectors id]` `:error`, while running | error · output | Open card, Turn off | it streams, is off, or Stream stops |
| a laser below its minimum fps | live | the same, `:low?` | warning · output | Open card | it's back at its minimum |
| a skipped calibration effect, a driver's warning | live | the same, `:warning` | warning · output | Open card | the warning goes |
| the rig file not written | live | `[:rig-file :status] :write-failed`, `:error` | error · file | Retry, Projectors tab | a write succeeds |
| a MIDI input lost (P5) | live | `[:backend :input :midi :lost-devices]` | warning · input | Reconnect, Forget | it is back, or forgotten |
| Link dropped while the app followed it (P5) | live | `[:backend :link :dropped-at]` | warning · sync | Connect, Settings | Carabiner connects, or BPM sync is off |
| the CDJ network failed (P5) | live | `[:backend :djlink :state] :error` | warning · sync | Settings | online, or switched off |
| a rig check row (safe-by-default) | live | its `subs/rig-problems`, in `subs/problem-sources` | its own · rig | its own | its own |
| Open failed | stored, key `[:file :open path]` | `:file/project-load-failed` | error · file | Open… | ✕, or that file opens |
| Save failed | stored, `[:file :save path]` | `:file/save-failed` | error · file | Save As… | ✕, or that file is saved |
| the rig file unreadable at start | stored, `[:rig :startup]` | `:rig/startup-notice` | warning · file | Projectors tab | ✕ |
| a scan failed, a scan's warnings | stored, `[:scan :failed]`, `[:scan :warnings]` | the scan's handlers | error / warning · scan | Scan again | ✕, or a scan without them |
| OSC couldn't listen | stored, `[:osc :listen port]` | `:input/osc-started` with `:error` | error · input | Settings | ✕, or the server starts |
| MIDI couldn't connect | stored, `[:midi :connect name]` | `:input/midi-connected` with `:error` | error · input | Settings | ✕, or it connects |
| Carabiner, a Connect by hand | stored, `[:link :connect]` | `:timing/carabiner-connected` | warning · sync | Connect | ✕, or it connects |
| an add-on refused at start, an install that failed | stored, `[:addon file]` | `:addons/loaded`, `:addons/install-failed` | warning / error · addon | Add-ons folder | ✕ |

Only `:output`, `:input` and `:sync` rows move the band; `:file`, `:scan`, `:addon` and `:rig` rows only colour the problems chip. Under SHOW LOCK a row's Turn off is refused, as the card's On box is (`:projectors/set-enabled` is in `events/show_lock.clj:60`), and the lock's notice says so; whether the lock should let a laser be turned off is dark-means-dark's and safe-by-default's question, not this plan's. A stored row:

```clojure
{:id #uuid "…" :key [:file :open "/Users/sam/LaserShowProjects/ux-tour-broken.zip"]
 :group :file :level :error :at-ms 1764781200000 :count 1
 :text "ux-tour-broken.zip couldn't be opened: it isn't a zip file, so it isn't a Laser Show project."
 :raw "zip END header not found"
 :actions [{:label "Open…" :event {:event/type :file/open}}]}
```

A second report with the same `:key` replaces the row and counts it (`:count 2`, "×2" on screen). Action events carry stable ids (a projector id, a path), and their handlers read the current state, so a stale row's action does what today's state allows (`docs/STALE_CLOSURES.md`).

### 7.3 Exception → sentence

The status keeps `output-errors/message`'s text (`class: message`, by design, for the log); `words` reads the class name at its start, so nothing on the output path changes. OS message texts are *inferred*; the class decides, the message only refines.

| Raw text, or the exception's cause | Sentence (`:text`) | `:short` on the card | Fix |
|---|---|---|---|
| `java.net.UnknownHostException: balcony-laser.invalid` | Balcony: can't find balcony-laser.invalid on the network | Can't find host | Check its host name · Open card |
| `SocketException` "Network is unreachable" | Balcony: no network on this computer reaches 10.0.0.5 | Can't reach it | Check the cable or Wi-Fi |
| `java.net.NoRouteToHostException`, or `SocketException` "Host is down" | Balcony: 10.0.0.5 doesn't answer | No answer | Check its power and cable, and that it's on this computer's network |
| `java.net.PortUnreachableException` | Balcony: 10.0.0.5 refuses port 7255 | Port refused | Check its port and IDN input |
| `SocketException` "Permission denied" | Balcony: this computer won't send to 10.0.0.5 | Not allowed | A firewall may block UDP 7255 |
| `No host` (`output_runtime.clj:158`) | Balcony has no host address | No host | Open card |
| `Output driver :acme/nova is not installed` | Balcony: its driver, :acme/nova, isn't installed | Driver not installed | Add-ons folder |
| `:kind :stuck` | Balcony: its driver isn't responding | Driver not responding | Turn off |
| `:kind :safety` | Balcony: its safety check failed, so it is dark | Safety: dark | Open card (`:detail` in the tooltip) |
| `:busy? true`, "In use by ShowCtl on 10.0.0.3" | Balcony: in use by ShowCtl on 10.0.0.3 | In use by ShowCtl | — |
| `The streaming thread ended` | Balcony's output stopped unexpectedly | Output stopped | Turn off and on |
| an ex-info message ("E-stop active") | Balcony: E-stop active | E-stop active | — |
| anything else | Balcony: <raw> | <raw, cut> | — |
| Open: a `ZipException` in the cause | friday.zip couldn't be opened: it isn't a zip file, so it isn't a Laser Show project. | | Open… |
| Open: ex-data `:member` (`persistent.clj:96-100`) | friday.zip couldn't be opened: it's damaged (content.edn at [:chains :cue-chains] is not a map). | | Open… |
| Open: the file is gone | friday.zip couldn't be opened: it isn't there any more. | | Open… |
| Save: `AccessDeniedException` (`file-reason`) | friday.zip wasn't saved: no permission to write friday.zip. The copy on disk is as it was. | | Save As… |
| Save: `FileSystemException` with a reason | friday.zip wasn't saved: No space left on device. The copy on disk is as it was. | | Save As… |
| Save: the dry run fails (`menu.clj:294-300`) | friday.zip wasn't saved: this version couldn't open it again (<message>). | | — |
| OSC: a `BindException` in the cause | Couldn't listen for OSC on port 9000: another program is using it. Pick another port in Settings. | | Settings |
| MIDI connect | Couldn't connect MIDI input APC40: <reason> | | Settings |
| Carabiner by hand | Couldn't connect to Carabiner. Is it running on this computer? | | Connect |
| add-on refused at start | Add-on acme-nova.jar didn't load: <its error, as `output/addons.clj` words it> | | Add-ons folder |

### 7.4 Problems list: examples

```clojure
(problems/add-stored [] open-row 1000)            ;=> [open-row(:at-ms 1000 :count 1)]
(problems/add-stored [open-row] open-row' 2000)   ;=> [open-row'(:at-ms 2000 :count 2)]  same :key: one row
(problems/add-stored rows-of-20 new-row 3000)     ;=> 20 rows: new-row first, the oldest dropped
(problems/resolve rows [:osc :listen 9000])       ;=> rows without it; the others as they were
(problems/summary [{:level :warning} {:level :error}]) ;=> {:count 2 :worst :error :notes 0}  chip "⚠ 2 problems", red
(problems/summary [{:level :info}])                   ;=> {:count 0 :worst nil :notes 1}     chip "No problems · 1 note", grey
```

### 7.5 Laser tiles, and the slot for a reply

`(tiles/tile inputs)`, first match wins; the ring is painted separately: white while the last driver frame is fresh (`RETURN_FRESH_MS`, `preview.clj:210-213`) and `lit-frame?`.

| Laser | Word | Tone | Tooltip |
|---|---|---|---|
| not On | Off | off | Tick On on its card to send it the show |
| On, Stream off | Stream off | off | Stream sends it the show |
| starting | Starting… | off | |
| `:error` | its `:short` ("Can't find host") | fault | `:text`, `:fix`, `:raw` |
| test pattern on it, or Identify | Test pattern / Identify | attention | It draws the test pattern, not the show |
| `:low?` | 14 fps · heavy | attention | Stage Left draws 14 fps (its minimum is 20) |
| `:warning` | 60 fps ⚠ | attention | the warning |
| streaming | 60 fps | live | Sent: the app hands its driver the show, after its calibration and safety zone. The laser doesn't say what it drew. |
| dark while streaming | 60 fps, no ring | live | Dark: BLACKOUT / Stop holds the cues / nothing plays / nothing is aimed at it |

The reserved slot (decision 10): a later Tier 2 plan adds `:reply` to a projector's status in `engine-status` (`output_runtime.clj:256-283`). This plan reads it already and treats `nil` as today:

```clojure
{:state :streaming :fps 59.8}                                         ; tooltip "Sent: …" (today)
{:state :streaming :fps 59.8 :reply {:state :answering :age-ms 180}}  ; "Answering" in the tooltip and the card caption
{:state :streaming :fps 59.8 :reply {:state :silent :age-ms 3400}}    ; tile "No answer" (attention); live row
                                                                      ; "Balcony hasn't answered for 3 s: check its power and cable" (warning · output)
```

The band, the rows and the tiles need no new shape for it: a `:silent` reply is one more live `:output` warning.

Card captions (`preview.clj:215-223`) become: Sent, Sent dark, Sent dark (recovering), Waiting, Not sent lately, Off; the tooltip is the "Sent" sentence above.

### 7.6 The scan in words

`[:rig-ui :last-scan]` after a scan, and what the Projectors header says:

```clojure
{:at-ms 1764770520000 :failed? false :found 3 :new 1 :moved 0 :broadcast "255.255.255.255"
 :networks [{:name "en0" :broadcasts ["192.168.1.255"]} {:name "en7" :broadcasts ["10.0.0.255"]}] :warnings []}
;; "Scan at 14:02 found 3 IDN outputs, 1 new: it is Off until you tick On."
{… :found 0 :new 0}  ; and no lasers in the rig
;; "Scan at 14:02: no laser answered within 3 s. Is it on, with IDN output on? Is it on a network this
;;  computer is on (en0, en7)? A firewall can block UDP port 7255. Or add it by its address: Add Manual…"
{… :found 0 :new 0}  ; 3 lasers in the rig
;; "Scan at 14:02 found nothing new. 3 lasers weren't found (amber)."
{… :failed? true :error "Network is unreachable"}
;; "Scan at 14:02 failed: Network is unreachable."
```

### 7.7 Invariants (these become tests)

1. **The band and the list never start light.** Every event they can send is one of `:ui/reveal-projector`, `:ui/set-active-tab`, `:projectors/set-enabled` with `:enabled? false`, `:projectors/scan-network`, `:file/open`, `:file/save-as`, `:rig/retry-write`, `:input/midi-connect-device`, `:input/midi-disconnect-device`, `:timing/carabiner-connect`, `:addons/open-folder`, `:input/cancel-learn`, `:problems/dismiss` and `:problems/clear-all`.
2. The band is a pure function of `band-inputs`: equal inputs, equal band. A publish that changes only fps or load leaves it equal, so the band doesn't re-render.
3. Exactly one state. BLACKOUT wins whatever else is true. Fault NO OUTPUT never shows while a wanted laser streams. Off (`:stopped`, `:idle`) is never red. BLACKOUT's and OUTPUT OFF's words come only from `:dark`.
4. `:count` is `connection-status :status-text` unchanged, so "Streaming to N of M" reads as it does today.
5. A live row exists exactly while its condition holds in state. Stored rows change only by report, resolve, dismiss and clear: at most 20, one per `:key`, newest first.
6. Nothing under `[:ui :problems]` is saved or undone; New and Open keep it.
7. Every sentence keeps its `:raw` text, in the row and in the tooltip.
8. At most one MIDI poll chain runs (`:poll-id`), only while an input is connected or lost. A lost input is disconnected, and its holds retired, once, not at every poll.

## 8. Phases and tests

Fixtures: unit tests use plain maps or `fx/create-context`; UI tests use `fixtures/with-toolkit` (once) and `fixtures/with-app` (each), the fake DAC and `with-unresolvable` as in `test/laser_show/ui_test/streaming_status_test.clj:25-50`, and no hardware or network. Error fixtures are made by the real code: `(output-errors/message (java.net.UnknownHostException. "balcony-laser.invalid"))`.

**P0 · `first-light/all` · the words first · S · Tier 1 · built (`d1f50c93`).** First-light Q1 ★ took these out of P1, P3 and P4 so the alpha's blockers didn't wait for the band:
- NEW `status/words.clj` (pure; `status` joined kondo's `core-code` and `pure-code` groups, and AGENTS.md's table): `laser-error` (§7.3's laser rows; the card's `:short`, its tooltip the sentence, the fix and the raw text) and `scan-summary` (§7.6). `rig_strip/card-status-text` uses `laser-error`; `output-status-text` no longer words errors.
- `[:rig-ui :last-scan]` (NEW in `defstate rig-ui`, `state/domains.clj:351`), written by `handle-projectors-scan-complete` and `-scan-failed` (`events/handlers/projector.clj:154`, `:179`). `discovery/scan` (`output/discovery.clj:152`) returns the `:networks` it read and `:timeout-ms`, so `effect-projectors-scan` (`events/core.clj:311`) is unchanged. `rig_strip/header-lines` puts the sentence beside the count (`#rig-header-scan`), or in the hint's place with no cards.
- `.status-indicator-off` (`css/layout.clj:47`) on the toolbar's dot for `:stopped` and `:idle` (`views/toolbar.clj:258`).
- `preview/empty-message` (`views/components/preview.clj:118`): "Nothing playing", "Nothing aimed at Left", "Show clock stalled".
- Not in P0, still P1's: `connection-status`'s `:errors` (the toolbar tooltip) stay raw, since the band rewords them; the card's dot colour; the theme's state tokens.
- What's left for each phase: P1 drops `words/laser-error` and `.status-indicator-off` from its list; P3 is done but for the band's LASERS OFF text, which P1 builds from `scan-summary`; P4 drops `empty-message`.

Citations at a59fc769 for what P1–P5 still build (§1–§6 give 426648c2's):

| Thing | Now |
|---|---|
| `subs/connection-status` | `subs.clj:693` (its pure core `connection-status-of` `:650`) |
| `subs/held-cue-count`, `playing-cues`, `playing-shows` | `subs.clj:389`, `:451`, `:2276` |
| `subs/dark-status` (dark-means-dark P3, on master) | `subs.clj:404`: the band's `:dark` reads it, so P1's `dark-today` isn't needed |
| `subs/vibe-show-lock`, private `binding-learn` | `subs.clj:2050`, `:126` |
| `subs/low-fps-projectors`, `projector-output-status`, `rig-cards`, `vibe-output-banner` | `subs.clj:608`, `:593`, `:1330`, `:2063` |
| toolbar `connection-indicator`, `output-held-chip`, `low-fps-chip`, `connection-status`, `#stream-btn` | `views/toolbar.clj:258`, `:271`, `:283`, `:292`, `:316` |
| Perform `banner`, `output-banner`, `status-line` | `views/tabs/perform.clj:20`, `:28`, `:186` |
| `h/show-notice`, `notice-ms`, `merge-notice` | `events/helpers.clj:64`, `:60`, `:81` |
| `[:ui :notice]` in `defstate ui` | `state/domains.clj:132` (`defstate ui` `:126`) |
| `output-runtime/projector-status`, `thumbnail-observation` | `backend/output_runtime.clj:193`, `:76` |
| preview `thumbnail-looks`, `output-thumbnail`, `preview-cell`, `preview-grid-panel` | `views/components/preview.clj:163`, `:218`, `:349`, `:455` |
| `persistent/read-project`, `write-project!` | `state/persistent.clj:396`, `:440` |
| `handle-midi-listed`, `handle-midi-connected`; `handle-timing-carabiner-connected` | `events/handlers/input.clj:73`, `:93`; `events/handlers/timing.clj:314` |
| `handle-start-multi-streaming` | `events/handlers/connection.clj:7` |

**P1 · `honest-status/p1` · the band · M · Tier 1.** Files: `status/band.clj`, `status/words.clj`, `status/problems.clj` (NEW); `subs.clj`, `views/components/status_band.clj` (NEW), `views/toolbar.clj`, `views/root.clj`, `views/tabs/perform.clj`, `views/components/rig_strip.clj`, `css/theme.clj`, `css/layout.clj`, `css/vibes.clj`, `.clj-kondo/config.edn` (the two groups), AGENTS.md (the table row).
- NEW: `laser-show.status.band-test/band-table-test` (every row of §7.1), `band-invariants-exhaustive-test` (every consistent combination of running?, the 7 connection states, lit, `:dark`'s three states, held, locked?, learn and a live row's group, at most 2 016: invariants 1 and 3; small enough to enumerate, so no seed), `dark-words-come-from-dark-test` (any `:chip` and `:line` show as given), `learn-label-test`; `laser-show.subs-test/dark-today-matches-dark-status-shape-test`; `laser-show.status.words-test/laser-error-sentences-test` (§7.3's laser rows), `unknown-message-is-kept-test`; `laser-show.subs-test/status-band-follows-state-test`, `status-band-ignores-fps-test` (the harness, `test/laser_show/views/harness.clj`: no band body runs for an fps-only publish); `laser-show.css.theme-test/state-tokens-contrast-test` (each state's word on its band background ≥ 4.5:1).
- NEW UI, `laser-show.ui-test.status-band-test`: `band-is-on-every-tab-test`, `band-names-the-failing-laser-and-opens-its-card-test`, `band-says-no-output-when-every-laser-fails-test`, `band-is-grey-when-off-test`, `band-says-output-off-while-stop-holds-cues-test`, `band-shows-blackout-and-a-grid-cue-test`, `band-shows-show-lock-and-a-waiting-learn-test` (✕ ends the attempt), `^:os-specific band-fits-at-1280x800-test` (4 lasers, both chips: the word, count and chips are never cut, `ui/shown-text`; the text gives way first).
- Changed: `streaming_status_test/low-fps-chip-names-the-laser-and-opens-its-card-test` (becomes the band's DEGRADED reason), `streaming_status_test/projector-dot-shows-status-test` (`:155-156`: the sentence, the raw text in the tooltip), `streaming_status_test/status-bar-labels-are-never-cut-off-test` (`:121-123`: "Stuck one: its driver isn't responding"), `subs_test/connection-status-follows-published-projector-states-test` (`:1058-1059`: "Laser L has no host address"), `rig_card_test` (`:367`), `perform_test/no-output-banner-test` (the band), `subs_test/vibe-output-banner-sub-test` (deleted with its sub; band-table-test covers it), `views/tabs/projectors_test/card-status-text-test` and `output-status-text-test`. Unchanged and green: `toolbar-shows-streaming-n-of-m-test`, `toolbar-counts-errors-test`, `no-projectors-enabled-links-to-the-projectors-tab-test`, `toolbar-follows-published-start-progress-test` (the ids moved with the nodes; "Laser R: open failed" is an unknown message, kept as it is), `toolbar_test/stop-shows-output-off-and-held-cells-test` and `perform_test/blackout-pad-shows-banner-and-dims-the-rest-test` (their chip and banner stay), and `cache_working_set_test/the-grid-and-both-editors-fit-in-half-the-cache-test` (the band adds a handful of entries).
- **Height, measured first.** The band takes 28 px from every tab. On Projectors, `default-divider` keeps the inspector's 430 px and takes it from the strip (`views/tabs/projectors.clj:779-800`), down to the strip's minimum, its cards. P1's first step mounts the band and runs `projectors_layout_test/setting-up-a-laser-needs-no-scrolling-test` (`^:os-specific`, 1200 × 800). If the inspector then loses room, the band is 22 px with 12 px words on Projectors only, where each card already says its laser's state. The Vibes tab's Faders block (IN-20) sits 28 px lower; its column scrolls (`views/tabs/vibes.clj:385-396`), so nothing becomes unreachable.

**P2 · `honest-status/p2` · the problems list · M · Tier 1.** Files: `status/problems.clj`, `status/words.clj`, `events/helpers.clj`, `state/domains.clj`, `state/persistent.clj`, `state/rig_store.clj`, `events/core.clj`, `events/handlers/{menu,projector,rig,input,timing,addons,ui,files}.clj`, `events/handlers.clj`, `input/devices.clj`, `views/components/status_band.clj`, `views/status_bar.clj`.
- Pins first, on the old code: `laser-show.state.persistent-test` and `rig_store_test` as they are; then NEW `persistent-test/read-project-or-reason-test` (equal files for every good fixture; a reason for a non-zip, a damaged member, a missing file) and `write-project-or-reason-test` (a read-only folder: a reason, the old file untouched).
- NEW: `laser-show.status.problems-test/stored-rows-test` (§7.4), `list-rows-and-summary-test`; `laser-show.status.words-test/file-and-port-sentences-test`; `laser-show.events.helpers-test/report-problem-test` (the row and the echo), `resolve-problem-test`; `laser-show.events.menu-file-handlers-test/open-failure-says-why-test`, `save-failure-says-why-test`; `laser-show.events.handlers.input-test/osc-port-in-use-is-a-problem-test`; `laser-show.events.ui-handlers-test/dismiss-and-clear-all-test`.
- NEW UI, `laser-show.ui-test.problems-test`: `failed-open-stays-in-the-problems-list-test`, `a-live-row-goes-when-the-laser-streams-test`, `row-actions-open-the-card-and-turn-off-test`, `^:os-specific notice-keeps-its-width-at-1280x800-test`.
- Changed: `status_bar_test/failed-open-shows-a-notice-until-clicked-test` and `notice-goes-by-itself-after-6-s-test` (the new sentence). Kept as they are: the add-on install and scan-warning notice texts (`addons_settings_test.clj:192`, `discovery_drivers_test.clj:198`). Green with the notice's minimum width: `status-bar-labels-are-never-cut-off-test`.

**P3 · `honest-status/p3` · the scan in words · S · Tier 1.** Files: `events/core.clj` (the scan effect), `events/handlers/projector.clj`, `state/domains.clj`, `status/words.clj`, `views/components/rig_strip.clj`, `status/band.clj`.
- NEW: `laser-show.events.projector-handlers-test/scan-result-is-kept-test` (and a stale `:scan-id` keeps nothing); `laser-show.status.words-test/scan-summary-test` (§7.6); `laser-show.status.band-test/no-laser-yet-says-the-scan-found-none-test`; UI `laser-show.ui-test.rig-strip-test/an-empty-scan-says-what-to-check-test` (dispatch `:projectors/scan-complete` with the current `:scan-id` and `:devices []`).
- Changed: `views/tabs/projectors_test/rig-header-text-test`.

**P4 · `honest-status/p4` · the laser strip · M · Tier 1.** Files: `status/tiles.clj` (NEW), `subs.clj`, `views/components/preview.clj`, `css/layout.clj`.
- NEW: `laser-show.status.tiles-test/tile-table-test` (§7.5), `reply-slot-test` (the three `:reply` examples), `lit-frame-test`; `laser-show.views.components.preview-test/empty-message-test`, `thumbnail-words-test`.
- NEW UI, in `laser-show.ui-test.preview-test`: `laser-strip-in-rig-order-opens-a-card-test`, `laser-pane-shows-its-error-test`, `empty-pane-says-why-test`, `^:os-specific strip-fits-at-1280x800-test` (6 lasers: names give way, numbers and words don't).
- Changed: `rig_card_test/thumbnail-draws-the-last-driver-frame-test` and `thumbnail-says-not-streaming-test` (the captions); `preview_test/thumbnail-freshness-boundary-test` stays.
- *Unverified* cost: 8 tiles sampled at 10 Hz on the FX thread, each `lit-frame?` over up to 3 000 points. Probe first: time `redraw` for 8 tiles with 3 000-point frames on the FX thread (the profiler, `docs/PROFILING.md`); it must stay under 0.5 ms a sample.

**P5 · `honest-status/p5` · input devices and sync · M · Tier 1.** Files: `events/handlers/input.clj`, `events/handlers/timing.clj`, `state/domains.clj`, `status/problems.clj`, `subs.clj`, `views/tabs/perform.clj`, `views/tabs/settings.clj`, `views/components/midi_settings.clj`.
- NEW: `laser-show.events.handlers.input-test/a-poll-finds-a-lost-input-test` (answers shaped as the worker sends them, `devices.clj:187-209`: the input is lost and disconnected once, its holds retired by the disconnect's answer), `a-returning-input-reconnects-test`, `forget-ends-a-lost-input-test`, `one-poll-chain-test` (a second connect starts none; with no input the chain ends), `a-stale-poll-answer-changes-nothing-test`; `laser-show.events.timing-handlers-link-test/a-dropped-link-is-kept-until-it-connects-test`; `laser-show.status.problems-test/input-and-sync-rows-test`.
- NEW UI: `laser-show.ui-test.status-band-test/a-lost-midi-input-turns-the-band-amber-test` (state written with `events/write-state!`, no device); `perform_test/controllers-line-says-midi-off-and-lost-test`.
- *Unverified* cost: one event and one `midi/list-devices` every 3 s on the `input-devices` thread. Probe first: time `midi/list-devices` (`input/midi.clj:23-33`) with 0, 1 and 3 inputs on macOS, Windows and Linux; above 200 ms, poll every 10 s instead.
- Hardware check, added to `plans/2026-11-25-manual-checks.md`: on each OS, connect a MIDI controller, unplug it while the app runs, then plug it back in. Within 6 s the band says "MIDI: <name> is gone", and after the replug it works again with "MIDI input <name> is back". Where the OS keeps listing a dead device, the app can't tell, and says nothing false.

## 9. Alternatives considered

- **A dialog or a stack of toasts for failures.** A dialog stops the show and takes the focus (r04 rule 1: no performance control opens one); toasts still vanish while the operator looks at the room. Rejected for the list that stays.
- **Status in the bottom status bar only.** It is the first strip to shrink and the farthest from the controls, and it already carries the notice and fps. Rejected; the band sits under the toolbar, and the status bar keeps fps and the notice.
- **A banner per tab, as Perform has.** That is the root cause (§2.1): each tab derives its own slice and they drift. Rejected for one derivation, one component.
- **Classify errors at the source** (the engine adds `:cause :unknown-host`). Cleaner than reading the class name, but it changes `engine-status`'s shape in the engine lifecycle file, while `output-errors/message`'s text is already documented as `class: message`. Rejected for now; the reachability plan, which edits `engine-status` anyway, may move it there without changing `words`' output.
- **Default panes per laser** (TA-9). See decision 8: a saved pref's default, and no rule for rigs larger than the layout. The strip gives each laser a tile at any rig size.
- **A rolling log file** (ER-5 quick win) instead of a list. Complementary, not a replacement: an operator doesn't read logs at 11 pm. Later work.

**Replace or refactor (rule 12).** Refactor in place: `connection-status`, `rig-strip`'s status text, `status-bar`, Perform's BLACKOUT banner, the OUTPUT OFF chip and the rest of the toolbar keep their roles. Replaced, because each has a narrow seam: `vibe-output-banner` and Perform's NO OUTPUT banner (one caller each, `perform.clj:42`, `:200`) by the band; the toolbar's status nodes and LOW FPS chip (`toolbar.clj:290-304`, `:333`) move into the band with their ids. Their named tests pass on the old code first and are then rewritten in the same phase (P1's list). `rig-store/reason` moves to `words` with its one caller. `read-project` and `write-project!` stay, as wrappers. No saved file or add-on API changes, so `persistent_test`, `rig_shows_test` and the add-on tests stay green as they are.

## 10. Screens

**The band at 1280 × 800** (28 px and 13 px words; on Perform 34 px and 18 px). Left: dot, word, text (gives way first, "…"), count. Right: chips, then the problems chip.

```
┌ toolbar: ■ ⟳ Trigger [Default] │ BPM [120.0] ▮▮▮▮ TAP │ Link ············································· [⧉ Stream] ┐
│▲ DEGRADED  Balcony: can't find balcony-laser.invalid on the netw…  Streaming to 3 of 4 · 1 error │ LEARNING · Cue C2 · press a key or pad ✕ │ 🔒 SHOW LOCK │ ⚠ 2 problems ▾│
└ Grid │ Vibes │ Perform │ Shows │ Effects │ Projectors │ Zone Groups │ Settings ────────────────────────────────────────┘
```

| Part | Width at 1280 | Exact words | Id |
|---|---|---|---|
| dot | 10 px | (colour only, `status-indicator-*`) | `streaming-indicator` |
| word | ~90 px, never cut | LIVE · DEGRADED · NO OUTPUT · OUTPUT OFF · BLACKOUT · SHOW LOCK · STARTING · STOPPING · LASERS OFF | `status-band-word` |
| text | the rest, ≥ 120 px, cut first | §7.1 | `status-band-text` (a link when it has an action) |
| count | ~190 px | `connection-status :status-text` | `streaming-status-label` |
| Projectors… | 70 px, only with "No laser is On" | Projectors… | `streaming-projectors-link` |
| learn chip | ~240 px, until controls-map lands | LEARNING · Cue C2 · press a key or pad ✕ | `status-band-learn`, `status-band-learn-cancel` |
| learn bar (controls-map) | a second full-width line under the band, only while it has something to say | its own (controls-map §7.7) | `learn-bar` |
| lock chip | ~110 px | 🔒 SHOW LOCK | `status-band-lock` |
| problems chip (P2) | ~120 px | ⚠ 2 problems ▾ (amber; red with an error) · No problems (grey) | `problems-chip` |

**The problems list** (the chip's menu, 560 px wide; live rows first, then stored ones, newest first):

```
⚠ 2 problems ▾
┌──────────────────────────────────────────────────────────────────────────────┐
│ ● Balcony: can't find balcony-laser.invalid on the network     [Open card] [Turn off] │
│   Check its host name.  java.net.UnknownHostException: balcony-laser.invalid         │
│ ● ux-tour-broken.zip couldn't be opened: it isn't a zip file, so it        22:14  [Open…] [✕] │
│   isn't a Laser Show project.                                                         │
│                                                                         [Clear all]  │
└──────────────────────────────────────────────────────────────────────────────┘
```

**The laser strip** (preview header, second row; 96 px tiles, names cut first, then 56 px tiles with number, dot and word):

```
Preview Grid                                              [2x2 ▾]
[1 Stage Left ◯60 fps] [2 Truss Center ◯60 fps] [3 Stage Right ◯60 fps] [4 Balcony ✕ Can't find host]
```

A laser pane's label: "Balcony ▾ · Can't find host" in red, with a dashed border; an empty pane reads "Nothing playing" or "Nothing aimed at Left". The Projectors header after an empty scan: §7.6's second sentence, beside Scan and Add Manual…. Perform's status line and the top of Settings (P5): "Controllers: MIDI APC40 ● · OSC listening on 9000 · Link 2 peers · CDJs off"; a lost input reads "MIDI APC40 gone" in amber, and MIDI off reads "MIDI off".

| Other changed screen | Before | After |
|---|---|---|
| toolbar, right end | pill · "Streaming to 3 of 4 · 1 error" · LOW FPS chip · Stop | Stop only (its words are dark-means-dark's); the OUTPUT OFF chip stays beside ■ |
| Perform, top | red "BLACKOUT" and "NO OUTPUT: press Stream" banners | BLACKOUT's stays (dark-means-dark's words); NO OUTPUT's is gone: the band says it, 34 px |
| Perform, status line | "Output: Streaming to 3 of 3   MIDI: APC40 ✓" | P1: "MIDI: APC40 ✓"; P5: the Controllers line |
| a rig card's status | "Error: java.net.UnknownHost Exception: …" (red, 3 lines) | "Can't find host" (red), tooltip "Balcony: can't find balcony-laser.invalid on the network. Check its host name. (java.net.UnknownHostException: balcony-laser.invalid)" |
| a rig card's caption | Driver frame · Empty frame · Unknown · Stale | Sent · Sent dark · Waiting · Not sent lately (P4) |
| Settings → MIDI, a lost input's row | ● APC40 [Disconnect] | ● APC40 · Lost [Reconnect] [Forget] (P5) |
| status bar notice | "Could no…" | at least 360 px: "ux-tour-broken.zip couldn't be opened: it isn't a zip file…" (P2) |

Mockups, styled with the live-performance kit (`plans/2026-11-21-live-performance-ux/mockups/kit.css@5257d6b5`): `mockups/h1-grid-degraded-1280.png`, the Grid at 1280 × 800 with the band DEGRADED, both chips, the strip, a failing laser's pane and the notice echo; `mockups/h2-band-states.png`, every band state, the Perform size, the problems list open, the tiles, the empty-scan header and the Controllers line.

## 11. Lanes and merge order

| Lane | Branch | Owns | Focused tests | Merges after |
|---|---|---|---|---|
| band | `honest-status/p1` | `status/band.clj`, `words.clj` (laser rows), the band view, toolbar, root, Perform, theme | P1's | — |
| problems | `honest-status/p2` | `problems.clj` stored rows, `helpers.clj`, the failure handlers, `persistent.clj` wrappers | P2's | P1 |
| scan | `honest-status/p3` | the scan effect and handlers, `scan-summary`, rig header | P3's | P2 |
| strip | `honest-status/p4` | `tiles.clj`, `preview.clj` | P4's | P1 (parallel to P2, P3) |
| inputs | `honest-status/p5` | MIDI poll, Link, Controllers line | P5's | P2 |

With dark-means-dark and controls-map: this plan merges first (overview §5); they meet it only at `band-inputs`' `:dark` (shaped as `subs/dark-status`) and `:learn`, at the band's second line (controls-map's `learn-bar/learn-bar`), and at `subs/problem-sources`. P1's toolbar edit leaves the Stream button (`toolbar.clj:305-315`) and the OUTPUT OFF chip (`:245-257`) to dark-means-dark.

## 12. Later work (not in this plan)

- IDN reachability on the wire, Tier 2 (decision 10; 04 MR5, H1 step 1): the acknowledge every second, `:reply` in `engine-status`, an engine-lifecycle walk step.
- IDN scanning every network interface and a network picker (05 RS-6 second half, 08 R-18, P-11).
- A rolling log file under `~/LaserShowProjects/logs` and Help → Open Log Folder (ER-5).
- Gamepad presence (IN-16), MTC lost while a show chases, a pane's "as sent" view (TA-9).
- The words of Stream, ■ and BLACKOUT (dark-means-dark); learn's countdown and Map mode (controls-map); the rig check (safe-by-default).

## 13. What works well (kept)

- "Streaming to N of M", the count words, stay exactly as they are; so do "OUTPUT OFF · N cues held" and the held cells' dashes (04 §4).
- The LOW FPS link to a laser's card becomes the pattern for every failure: each band reason and row opens where it is fixed (`:ui/reveal-projector`).
- The output log's 10-s rate limit (`output_errors.clj:55-69`) and the engines' self-healing reopen (08 §4): a laser that comes back clears its row by itself.
- Sentences already written for people stay word for word: the CDJ network's, the rig file's, the show lock's refusals, the add-on loader's.
- The rig file line with Retry on Projectors (`rig_file_status.clj`); its row in the list is the same sentence, on every tab.
