# Rekordbox and CDJ sync — overview

**Written:** 2026-11-25   **Status:** Built on branch `rekordbox-cdj-sync` (2026-12-01), R1–R5 on simulated decks and fixtures; the hardware checks (R0 k4–k6, R5's checklist) are still owed. Q-1, Q-2, Q-3 answered 2026-11-25: as proposed. Q-9 answered 2026-11-25: no CDJs to test on yet, so it must work across player types (RK-14), and R0's hardware probes wait for hardware   **Last verified against:** `63240576` (master is now `385b6bac`: `show_time.clj`, `app.clj`, `events/core.clj`, `input/link.clj`, `state/domains.clj` and `state/history.clj` changed, so line numbers there are re-checked as each phase starts)
**Supersedes / Superseded by:** none
**Depends on:** `plans/2026-11-25-timeline-shows/` (built, on `master` since `99447455`). That plan adds the show library at `[:chains :shows]`, `:show/info`, `[:show id]` playback keys and the Shows tab's TC column (its TS-1, TS-2, TS-4, TS-6). This plan builds on its S2 and S4.
**Related:** `plans/2026-11-21-live-performance-ux/research/08-music-aware-and-audio-reactive-shows.md:245` (feasibility level 3, "CDJ / rekordbox data"; its open question at :260, bridge or embed, is answered here: embed).

Paths are under `src/laser_show/` unless they start with `test/`, `plans/` or `docs/`. **NEW** marks anything that doesn't exist yet.

| Doc | What |
|---|---|
| `00-overview.md` | This doc: current behaviour, design, decisions, state, events, data examples, risks, questions |
| `01-research.md` | What the web research found (with URLs): sync methods, Pro DJ Link, beat-link, the USB formats, track identity |
| `02-phases.md` | Phases R0–R6: changes per namespace, tests, and how to check each is done |

## Start here

**Built (2026-12-01, branch `rekordbox-cdj-sync`, merged with `master` at `2ffe380b`; 2455 unit and 491 UI tests):**
- **R1.** `rekordbox/read.clj` `read-source` reads a stick (export.pdb, OneLibrary or both, merged) or an XML export; `with-analysis` adds each playlist track's first downbeat and signature.
- **R2–R3.** File → **Import from rekordbox…** reads a stick or an XML, matches a playlist against the Shows library and applies it as one undo step, with a sync choice: timecode one hour per track (default) or back to back, follow the CDJs, or leave as is; Copy offset list. See `02` R2/R3 "As built".
- **R4.** Settings → CDJ network, with simulated decks (`input/djlink_sim.clj`; REPL helper in `dev/user.clj`). A deck's track finds its show in `[:chains :shows]` through the import's matcher, again whenever the library's track identities change.
- **R5.** A show's sync is Off · TC · CDJ (Shows table, inspector). A CDJ show plays at the driving deck's track position (RK-10), dark when paused; the now-playing bar says "CDJ 2" and nudges alignment ±10 ms / ±1 beat. End to end: `T/services/cdj_follow_test.clj` (`imported-playlist-follows-simulated-deck-test` goes from the XML fixture to a playing deck). See `02` R5 "As built" and "Views as built".
- **Still owed:**
  - Hardware: R0 k4–k6 (offline signature vs a CDJ's, position jitter, network failure modes and the macOS Local Network prompt) and R5's done-when checks on real CDJs.
  - A real stick: OneLibrary's `content.length` units and master IDs (R0 k2).
  - After an error the connection doesn't retry by itself.
  - A deck's `:caps` aren't consulted by the follow (a deck with no position entry just stays dark).
  - R6.

**What you asked for:** put the CDJ stick in the computer, and the app assigns a laser show to each song and sets each one's timecode offset.

**What the research says** (`01` §1):
- Per-song timecode offsets are still common. But the timecode comes from a bridge program that reads the CDJs over the network (ShowKontrol, TimecodeLink, Beat Link Trigger) and turns each track's position into timecode at that track's offset.
- Apps that read the CDJs themselves skip offsets entirely: Resolume, ChamSys and SoundSwitch identify the track, then follow its position.
- This app already ships the library that reads the CDJs: **beat-link 8.0.0 is on the classpath today** (`01` §6).

So this plan does both, in this order:

1. **Import from rekordbox (R1–R2).** Point the app at a CDJ stick (or a rekordbox XML export) and pick a playlist. Each track is matched to a show you already have, or gets a new empty show filled with its title, artist, BPM, key and length. The show's beat 0 is lined up with the track's first downbeat from rekordbox's beat grid.
2. **Timecode offsets, set for you (R3).** For setups where something else sends timecode (ShowKontrol, Beat Link Trigger, TimecodeLink, a desk), the import sets each show's TC start from its place in the set list, e.g. one hour per track. Today's MIDI timecode chase then plays it.
3. **Follow the CDJs directly (R4–R5).** The app joins the CDJ network. When a deck plays a track that has a show, that show plays at the track's position: no timecode, no offsets, any order. The deck is followed through pitch changes, and on CDJ-3000s through loops and jumps too.

| Phase | What you get | Size |
|---|---|---|
| R0 | Probes on a real stick and real CDJs: read both libraries, the signature computed offline vs live, position jitter, macOS network permission. Nothing visible | ~1 d (needs a stick; CDJs for half) |
| R1 | Pure readers: a USB stick (`export.pdb`, `exportLibrary.db`) or an XML export becomes one plain-data library: tracks, playlists, first downbeat, signature | ~2 d |
| R2 | **File → Import from rekordbox…**: pick a playlist, review the matches, apply as one undo step. Shows get track identity, BPM and alignment | ~2.5 d |
| R3 | The import can also **assign timecode** (one hour per track, or back to back), turning on MTC follow. An offset list you can copy into ShowKontrol and the like. Nudge alignment | ~1 d |
| R4 | **Settings → CDJ network**: connect, see the decks, what's loaded, which show matched | ~2.5 d |
| R5 | **Shows follow the CDJs.** A show's sync is Off, Timecode or CDJ; the deck rule picks the deck; a latency setting | ~2.5 d |
| R6 | Later: phrase and cue markers in the editor, global BPM from the master deck, two-deck blends, OneLibrary players live | not sized |

R1 → R2 → R3 are worth having on their own, even with no CDJs on the network. R4 can be built alongside R1–R3. R5 needs R2 and R4.

**Scope of the first build (2026-11-25):** the parts that don't need the Shows library: the R1 readers, the pure R2/R3 core (`rekordbox.match`, `rekordbox.apply`, `rekordbox.timecode`, the `:nudge-alignment` op) and R4 (the CDJ connection, Settings, the simulated deck). The import dialog (rest of R2–R3) and the CDJ follow (R5) wait until `plans/2026-11-25-timeline-shows/` S2 and S4 are in. The pure core is key-agnostic (a show key is opaque), so it serves either.

**Decisions to answer before R2:** Q-1 (the deck rule), Q-2 (the hour-per-track default) and Q-3 (where beat 0 goes for shows you already aligned). The rest can wait.

## 1. Current behaviour (file:line)

**Timeline shows follow MIDI timecode with a per-show offset.**
- A timeline cue's optional keys include `:timeline/tc-start` (timecode of beat 0, in seconds), `:timeline/tc-fps` and `:timeline/chase` (nil or `:mtc`) (`timeline/model.clj:462-467`).
- They are edited by ops `:set-tc-start` (:677), `:set-tempo` (:674) and `:set-chase` (:681). **`:set-chase` accepts only `:mtc`.**
- `playback/chases-mtc?` (`timeline/playback.clj:55-58`) picks the followers.
- `chase-beat` (:82-86) is `(seconds − tc-start)` converted to beats at the show's tempo.
- `apply-chase` (:88-125) **sets** the position each tick (it doesn't integrate). A show is active only while timecode runs or freewheels inside `[0, length)`.
- The show clock thread reads `mtc/current` once per tick (`services/show_clock.clj:281`) and passes it to `show-time/step` (`animation/show_time.clj:345-372`), whose `chase` step (:230-257) calls `apply-chase` over `[:chains :cue-chains]` (:244).
- The MTC decoder is a runtime atom fed from the MIDI thread (`input/mtc.clj:210-223`); a pure `position` reads it (:152). Its status is mirrored to `[:backend :input :mtc]` (`state/domains.clj:556`; `mtc/mirror-status` :194).
- The timeline-shows plan moves timelines into `[:chains :shows]` and keys them `[:show id]` (its TS-1, TS-4). There, the TC column turns `:timeline/chase :mtc` on and refuses overlapping or tempo-less shows (TS-6).

**The app knows nothing about songs, rekordbox or CDJs.**
- A show has `:name`. The timeline-shows plan adds `:show/info {:artist :album :key :genre}` and uses `:timeline/tempo-bpm` as BPM (TS-2).
- Nothing in `src/` imports `org.deepsymmetry.beatlink` or `org.deepsymmetry.cratedigger`.
- The only Pioneer mention is the comment that sync modes need a VirtualCdj (`input/link.clj:133-135`).
- beat-carabiner (`deps.edn:21`) pulls in beat-link 8.0.0, crate-digger 0.2.1 and a SQLCipher-capable sqlite-jdbc (`01` §6). Its Timbre logging is configured at `app.clj:236-240`.

**Files and dialogs.**
- `:fx/show-file-chooser` (`events/core.clj:699-756`) takes `:mode :open | :save` (:704, :741-742). **There is no directory chooser.**
- File menu items are built in `views/components/title_bar.clj:61`.
- Settings has an EXTERNAL SYNC section holding Link (`views/tabs/settings.clj:47-53`; `link-settings-section` `views/components/link_settings.clj:150`).

**Devices.**
- MIDI and OSC are owned by one worker thread with a registry atom. Results come back as events with request ids (`input/devices.clj:1-32`). That is the pattern for a new network device.
- Device settings live under `[:config …]`. `:midi` and `:osc` are prefs: saved, but not undoable (`state/history.clj:56`).

**No audio playback.** Live audio playback is a stated non-goal (`README.md:192-203`), so a show can't be checked against its song inside the app. Today that check needs a timecode source playing the song; after R5 it needs a CDJ.

## 2. Root cause

- **A show has no link to a song.** Nothing records which recording a show was written for. So nothing can find the show for a track on a stick or on a deck, and aligning shows is manual: you type each TC start.
- **Timecode is the only way in.** The chase step only knows MTC (`playback.clj:55-58`, `model.clj:681`). Following a CDJ means putting a second program (and on MTC, a MIDI interface) between the decks and the app, even though the app already contains the library that reads the decks.
- **Offsets are typed one by one.** Nothing turns a set-list order into TC starts, or a track's first downbeat into beat 0.

## 3. Design in one page

```
  USB stick / XML ──R1 readers (pure, worker thread)──▶ library {tracks playlists}
                                                           │
                                     R2 import dialog: pick playlist, match (rekordbox.match)
                                                           │ one undo step
                                                           ▼
     [:chains :shows id]  :show/track {identity}  :show/anchor-ms  :timeline/tempo-bpm
                          :timeline/tc-start (R3)  :timeline/chase  nil | :mtc | :djlink (R5)
                                                           ▲
  CDJs ─UDP─▶ beat-link (R4 runtime owner, djlink thread)  │ :djlink/decks events (≤ 4 Hz):
             │  signature + metadata per deck ────────────▶│ [:backend :djlink :decks] with :show-id
             │  TimeFinder per-player position ─▶ runtime atom djlink/!positions
                                                           │
  show clock tick (60 Hz) ─ reads mtc/current, djlink/positions ─▶ show-time/step ─▶ chase:
        :mtc shows from timecode (unchanged); the driving deck's :djlink show at that deck's track ms
```

- **One matcher**, `rekordbox.match/match-track`, is used for both the stick import and a track loading on a deck.
- **One alignment fact per show:** `:show/anchor-ms` is the track time of show beat 0.
  - CDJ follow uses it directly.
  - For timecode, the import writes `tc-start = slot + anchor`.
- **Beat-link threads never write app state.** Positions go to a runtime atom the clock reads. Everything else is an event.

## 4. Decisions

| # | Decision | Why |
|---|---|---|
| RK-1 | **Embed beat-link** for live CDJ input. No BLT bridge in this plan | It's already on the classpath (`01` §6); it gives sub-frame position in our own process; and BLT can't share the computer anyway (port 50000, `01` §2). §10 has the bridge option |
| RK-2 | Read **three sources** into one library shape: `export.pdb` (crate-digger), `exportLibrary.db` (sqlite-jdbc with SQLCipher), rekordbox XML (JDK `javax.xml`). On a stick with both libraries, read both and merge by USB path | Sticks now come with either library or both (`01` §4). XML is how you plan at home without exporting a stick. No new dependencies |
| RK-3 | A show's track identity is NEW `:show/track {:title :artist :duration-ms :isrc :master-id :signature :usb-path :file-size}`, written by import. It is separate from the display title (`:name`) and `:show/info` | A show you rename to "Opener — strobes" must still match its song. The identity is what rekordbox says the recording is; the display fields are yours |
| RK-4 | Matching order: **signature → ISRC → master ID → title + artist + duration within 2 s**. The first three, and the fourth with one candidate, are *matched*. Name only (title + artist with a different length, or `:name` against title for shows with no identity) is *suggested* and must be ticked. More than one show matching equally is *ambiguous* and never auto-picked. **The rekordbox track ID is never stored** | Track IDs change per stick (`01` §5). Signatures change on re-analysis, so they can't be the only key. Name matching is the industry norm, but radio and club edits share names, hence the duration check |
| RK-5 | NEW `:show/anchor-ms` is the track time of show beat 0. **New shows get the track's first downbeat** (first `PQTZ` beat with beat-in-bar 1; XML: the first `TEMPO` `Inizio` adjusted by `Battito`). Existing shows: see Q-3 | Lines the show's beat grid up with the music's, so bars and phrases land where rekordbox shows them. One fact serves both timecode and CDJ follow |
| RK-6 | The import sets `:timeline/tempo-bpm` to the track's BPM (rekordbox `tempo` / 100) for new shows. For matched shows it does so only when unset, and otherwise shows the difference | A show needs a locked BPM to follow timecode (timeline-shows TS-6) or a deck. Your existing tempo is never overwritten silently |
| RK-7 | **Timecode assignment (R3)** is a choice in the import: *one hour per track* (track n at n:00:00:00), *back to back* (from 01:00:00:00, each slot rounded up to the next whole minute after the previous show ends, plus a gap), or *leave TC alone*. It writes `tc-start = slot + anchor-ms/1000` and turns on `:timeline/chase :mtc` | Hour per track is what TimecodeLink and BLT use; back to back fits a fixed-order set on desks with limited timecode range. Writing `slot + anchor` means the generator's "track starts at H:00:00:00" lines up with beat 0 on the downbeat |
| RK-8 | `:timeline/chase` gains **`:djlink`**. A show's sync becomes **Off / Timecode / CDJ**: the timeline-shows TC checkbox becomes a three-way choice. A CDJ show needs `:show/track` and a locked BPM. It doesn't take part in the timecode overlap rule | One key for "what drives this show" (TS-2's one-location rule). CDJ shows are picked by track, not by a time range, so they can't overlap |
| RK-9 | **One deck drives at a time**, chosen by the deck rule (Q-1; recommended: the **tempo master** if it's playing and has a show; else the on-air playing deck with a show that started most recently). Only the driving deck's show plays | One show at a time is what the app does today. The DJ already controls the master button. Two-deck blends are R6 |
| RK-10 | CDJ position → show beat: `beat = (track-ms + latency-ms − anchor-ms) × bpm / 60000`. Active while the deck is **playing** and `0 ≤ beat < length`. Paused, cueing or stopped means inactive, as stopped MTC does (`playback.clj:92-93`) | Track ms already includes pitch: pitching +6 % moves track ms 6 % faster. The same set-not-integrate rule as MTC |
| RK-11 | NEW `[:config :djlink] {:enabled? :latency-ms}` are **prefs** (saved, not undoable), next to `:midi` and `:osc` (`state/history.clj:56`) | Connection settings, not show content |
| RK-12 | Beat-link runs in NEW `laser-show.input.djlink`, a runtime owner like `input/devices.clj`. One `djlink` worker starts and stops the finders. Positions go to a runtime atom; deck changes go out as events at most 4 times a second | The O5 rule: other threads re-enter through the agent (`plans/2026-11-16-output-runtime/00-overview.md:125`). The clock must not wait on events for position |
| RK-13 | User-facing name: **"CDJ network (Pro DJ Link)"** in Settings; **"CDJ"** in the sync column. Code namespace and keys use `djlink` | Describes what it connects to without claiming certification (`01` §2) |
| RK-14 | **Capabilities per deck, not a list of models.** Each deck carries `:caps {:precise? :metadata? :beats?}` worked out from what it actually sends: absolute position packets (`TrackPositionUpdate.precise`), a track from `MetadataFinder`/`CrateDigger`, beat packets. The deck rule, the follow and the Settings table read caps only. A deck with no metadata shows "track not identified" and never drives. A known-unsupported name (XDJ-RX, XDJ-RX2) shows a warning. The model name is shown, never branched on | Answer to Q-9: no hardware to test yet, and players keep changing (`01` §2). Caps degrade gracefully: CDJ-3000 is exact, NXS2-era is beat-interpolated, OneLibrary-only players fall back to timecode (R3) until beat-link reads them |
| RK-15 | A **simulated deck** (NEW `laser-show.input.djlink-sim`, dev and tests only) writes the same position entries and deck events the real listeners would, for any caps | Lets R4–R5 be built and tested end to end without CDJs, and lets you try the CDJ follow at home |

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| NEW `[:chains :shows id :show/track]` `{:title :artist :duration-ms :isrc :master-id :signature :usb-path :file-size}` | document | `:rekordbox-import/apply`; `:shows/clear-track` | yes / yes, through `:chains` (timeline-shows §5) |
| NEW `[:chains :shows id :show/anchor-ms]` | document | `:rekordbox-import/apply`; NEW model op `:nudge-alignment` | yes / yes |
| `[:chains :shows id :timeline/tc-start]`, `:timeline/tempo-bpm`, `:timeline/chase` (existing keys) | document | the import (R3; RK-6); `:nudge-alignment` shifts `tc-start` with the anchor; the sync choice (R5) | yes / yes |
| NEW `[:ui :dialogs :rekordbox-import]` `{:open? :request-id :source {:kind :usb\|:xml :path} :library … :playlist-id :rows [...] :timecode {:scheme :gap-s :fps}}` | UI, session | `:rekordbox-import/*` handlers; the library from `:rekordbox-import/read-result` | no / no |
| NEW `[:config :djlink]` `{:enabled? false :latency-ms 0}` | document `[:config]`, prefs | `:djlink/set-enabled`, `:djlink/set-latency` | no / yes (prefs, like `:midi`) |
| NEW `[:backend :djlink]` `{:state :offline\|:starting\|:online\|:error :error nil :player-number nil :devices [] :decks {} :driving nil}` | session | `:djlink/status`, `:djlink/decks` | no / no |
| NEW `[:backend :djlink :decks n]` `{:track {identity…} :show-id :playing? :on-air? :master? :started-at}` | session | `:djlink/decks` (matches with `rekordbox.match`) | no / no |
| NEW `djlink/!positions` `{player {:ms :at-ns :pitch :playing? :reverse? :precise?}}` | runtime atom | beat-link's `TrackPositionListener` (network thread) | n/a |
| NEW `djlink/!runtime` `{:state :generation :executor}` | runtime atom | the `djlink` worker | n/a |

Subscriptions (NEW, `subs.clj`):
- `rekordbox-import-rows`: rows with match status;
- `djlink-status`;
- `djlink-decks`, for the Settings deck table;
- `show-sync` per show, for the Shows tab's sync column.

## 6. Events and effects

| Event / effect | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `"rekordbox-import"` and `"djlink"` domains → NEW `events/handlers/rekordbox_import.clj`, `events/handlers/djlink.clj` | NEW routes in `events/handlers.clj` (next to `"input"` :76) | — | — |
| `:rekordbox-import/open` | NEW | File → **Import from rekordbox…** (NEW item, `title_bar.clj:61`) | yes |
| `:rekordbox-import/choose-usb`, `:choose-xml` | NEW; return `:fx/show-file-chooser` with NEW `:mode :directory` (USB) or `:open` + `.xml` filter | the dialog's two buttons | yes |
| `:fx/show-file-chooser` `:mode :directory` | extend `events/core.clj:699-756` (a `DirectoryChooser`) | — | effect |
| `:rekordbox/read {:path :kind :request-id :on-result}` | **NEW effect**: reads on a future, dispatches `:rekordbox-import/read-result` | the choose handlers' results | effect |
| `:rekordbox-import/read-result {:request-id :library \| :error}` | NEW; ignored unless the request id is the dialog's | the effect | yes |
| `:rekordbox-import/select-playlist {:playlist-id}` | NEW; builds rows with `rekordbox.match/match-playlist` | playlist tree | yes |
| `:rekordbox-import/set-row {:index :choice}` (`{:show-id id}`, `:new`, `:skip`) | NEW | row combo | yes |
| `:rekordbox-import/set-timecode {:scheme :gap-s :fps}` | NEW (R3) | timecode section | yes |
| `:rekordbox-import/apply` | NEW; one `:state` change, `:history/description "Import Set List"`; `h/show-notice` (`events/helpers.clj:73-86`) with counts | **Apply** button | yes |
| `:clipboard/write` | exists (`events/core.clj:1024`) | **Copy offset list** (R3) | effect |
| `:timeline/apply-op {:op :nudge-alignment :ms}` | NEW model op in `model/apply-op` (`timeline/model.clj:629-707`) | now-playing bar ±10 ms / ±1 beat (R5), inspector | yes |
| `:djlink/set-enabled {:enabled?}` | NEW; returns `:djlink/start` or `:djlink/stop` | Settings toggle; `app/start!` when the pref is on (`app.clj:227`) | yes |
| `:djlink/start`, `:djlink/stop` | **NEW effects**: queue on the `djlink` worker | — | effect |
| `:djlink/status {:state :error :player-number :devices}` | NEW | the worker, `DeviceFinder` and `VirtualCdj` listeners | yes |
| `:djlink/decks {:decks {n {...}}}` | NEW; matches each newly loaded track and picks `:driving` | the worker, coalesced ≤ 4 Hz, only on change | yes |
| `:djlink/set-latency {:ms}` | NEW | Settings | yes |
| `:shows/set-sync {:show-ids :sync}` (`nil`, `:mtc` or `:djlink`) | replaces timeline-shows `:shows/set-timecode` | Shows tab sync column | yes |

**Show lock** (`events/show_lock.clj`): `:rekordbox-import/apply` and `:shows/set-sync` join the blocked events. `:djlink/*` stays open, because connecting doesn't light anything by itself.

## 7. Data examples and invariants

**Matching** (`rekordbox.match/match-track [shows track]` → `{:status :matched|:suggested|:ambiguous|:none :show-id :by}`, or `{:status :ambiguous :by :candidates}`). Shows are `{show-key show}`; the keys are opaque (`[col row]` today, show ids after timeline-shows S2), so the matcher, `apply` and `timecode` work before and after that plan.

The track is `{:title "Strobe (Original Mix)" :artist "deadmau5" :duration-ms 637000 :isrc "CAU120900112" :signature "a3f…"}`.

| Shows in the library | Result |
|---|---|
| s1 `:show/track {:isrc "CAU120900112"}` | `{:status :matched :show-id s1 :by :isrc}` |
| s1 `{:signature "a3f…"}`, s2 `{:isrc "CAU120900112"}` | `{:status :matched :show-id s1 :by :signature}` (signature first) |
| s1 `{:title "Strobe" :artist "Deadmau5" :duration-ms 636400}` | `:matched :by :name+duration` (normalised: lower case, accents and "(original mix)" removed; 0.6 s apart) |
| s1 `{:title "Strobe (Radio Edit)" :artist "deadmau5" :duration-ms 214000}` | `{:status :suggested :show-id s1 :by :name}` (same title once the version is ignored, different length) |
| s1 and s2 both `{:title "Strobe" :artist "deadmau5" :duration-ms 637000}` | `{:status :ambiguous :by :name+duration :candidates [s1 s2]}` (candidates in `(str key)` order) |
| s3 with no `:show/track`, `:name "strobe"`, `:show/info {:artist "deadmau5"}` | `{:status :suggested :show-id s3 :by :show-name}` |

How the rows were settled when the pure core was built (2026-11-25):
- **Two name forms.** `normalise-name` drops only "(original mix)" (also `[…]` and " - Original Mix"), so `:name+duration` compares "strobe" with "strobe radio edit" and doesn't match. The `:name` level (row 4) compares NEW `base-title`, which also drops every `(…)`/`[…]` part and a trailing " - … Mix/Edit/Remix". Without it row 4 couldn't be a suggestion.
- **Levels in order:** `:signature`, `:isrc` (upper case, hyphens and spaces ignored), `:master-id`, `:name+duration` (≤ 2000 ms, inclusive), `:name`, `:show-name`. The first level with any hit wins; two or more hits there are `:ambiguous`. A show with a `:show/track` is never matched by its `:name`. A `:show-name` show with no `:show/info :artist` matches on the title alone (still only suggested).
- **`match-playlist [shows library playlist-id]`** finds the playlist anywhere in the `:playlists` folder tree, then in `:histories`. `[:history id]` names a history only, because history and playlist ids are separate sequences on a stick. A folder gives no rows. Track keys missing from `:tracks` are left out. `:index` is 0-based and is the set-list position minus 1.
- **One show per import, in the defaults:** the first row matched to a show gets it. A later row matched to the same show becomes `{:status :suggested … :claimed-by i}` with no choice, and a track listed twice defaults to `:skip` with `:duplicate-of i`. `match/claimed-by [rows show-id]` is what the dialog's `set-row` uses to refuse a second claim, and `apply-import` skips a second row choosing a show anyway.
- **Choices** are `{:show-id k}`, `:new`, `:skip` or nil (not picked; applied as a skip).

Invariants:
- Applying an import never changes a show's clips or tracks.
- One import maps each show to at most one track; a second row choosing the same show is refused in the dialog.
- `:show/track` never holds a rekordbox track ID.
- An import is exactly one undo step.

**Applying** (`rekordbox.apply/apply-import [shows rows {:new-key-fn :timecode}]` → `{:shows :created :counts {:matched :created :skipped} :rows :timecode {:assignments :refused}}`). It takes and returns the shows map, not the app state, so the handler decides where shows live; new shows' keys come from `(new-key-fn n)`, n counting from 0. `:rows` comes back with every choice resolved to `{:show-id k}` or `:skip`; the dialog's preview calls it with placeholder keys.
- **Anchor** (`apply/anchor-ms`), first that applies: the show's own `:show/anchor-ms` (so a re-import keeps a nudge, and a back-to-back slot isn't mistaken for an hour); its `tc-start` minus the whole hour (Q-3: 3600.12 → 120.0 ms, rounded to 1 µs); the track's `:first-beat-ms`; 0.
- **Identity:** a row whose matcher found this very show (`:matched`) merges the new identity over the stored one, so an XML import doesn't drop a stick's signature. A suggestion you ticked, or a show you picked, gets the new identity outright.
- **New shows** (`apply/new-show [track]`): `:name` the title (else the file name, else "Untitled"), `:show/info` with blanks left out, `:timeline/tempo-bpm`, `:show/anchor-ms` the first downbeat, `:timeline/length` = `(duration-ms − anchor) / 60000 × bpm` beats, one empty track, then `normalize-timeline-cue`. No BPM gives no tempo and no length.
- `apply/tempo-difference [show track]` gives `{:show-bpm :track-bpm}` for RK-6's "shows the difference".

**Timecode assignment** (R3, `rekordbox.timecode/assign [rows shows {:scheme :gap-s :fps}]` → `{:assignments {show-key tc-start-seconds} :refused [{:index :reason}]}`, fps 30). Rows are the resolved rows `apply-import` returns; a row with no chosen show takes no slot. The arithmetic of every row below was checked by `T/rekordbox/timecode_test.clj`; it was right as written.

| Set list position | Scheme | anchor-ms | Show length | tc-start | Shown |
|---|---|---|---|---|---|
| 1 | hour per track | 120 | 6:12 | 3600.12 | `01:00:00:03` |
| 3 | hour per track | 0 | 5:00 | 10800.0 | `03:00:00:00` |
| 2 (track 1 is 6:12) | back to back, 5 s gap | 80 | 4:30 | 3600 + 420 + 0.08 = 4020.08 (slot = 01:06:12 + 5 s rounded up to 01:07:00) | `01:07:00:02` |
| 24 | hour per track | — | — | refused: "Timecode stops at 23:59:59. Use back to back for sets over 23 tracks." | — |
| 1 | hour per track | 0 | 1:04:00 | refused for this row: "Overlaps track 2 (02:00:00:00–02:05:00:00)" (timeline-shows TS-6) | — |

How the rules were settled when the pure core was built (2026-11-25):
- **Hour per track uses the set-list position** (`:index` + 1), so a skipped row leaves its hour empty and the other tracks keep theirs. Back to back packs only the rows that chose a show.
- **Who is refused on an overlap.** Hour per track checks later rows first, so the show too long for its hour is refused (row 5), not the track after it. Back to back can only overlap shows outside the import, and is checked in order. The other range is named like TS-6's notices: "track n" for a row, `'Name'` at that show's own fps for an enabled show outside the import; its end is rounded **up** to a frame.
- **Other shows:** the ranges checked are the enabled (`:timeline/chase :mtc`) shows that no row moves. A show a row chose doesn't block itself with its old range.
- **24 h:** a start at or past 24:00:00:00 is refused with the sentence above (back to back: "Timecode stops at 23:59:59. The set is too long to fit."). A show that would run past 24:00:00:00 is refused with "Timecode stops at 23:59:59. This show would run past it."
- **Other refusals:** "Needs a BPM.", "The show is empty." (TS-6's two other reasons), and "Another row has this show." Back to back moves its next slot past every placed show, even one refused for an overlap, so a refusal doesn't shift the rest of the set.
- **Back-to-back rounding:** an end that is exactly a whole minute (gap 0) stays (a float tolerance of 60 ns); the ranges are half-open, so it doesn't overlap.
- `apply-import` writes the assignments as `:timeline/tc-start`, `:timeline/chase :mtc` and `:timeline/tc-fps` (the import's fps, 30 if it isn't one of `tc/frame-rates`). A refused row's show keeps the timecode it had.
- `timecode/offset-list [rows assignments fps]` → one string, a line per assigned row in set-list order: the start as `tc/format-tc`, two spaces, the track's title, and " — artist" when there is one.

Invariants:
- Slots are increasing in set-list order.
- `tc-start − anchor-ms/1000` is the slot.
- `:nudge-alignment` keeps the slot: it changes `anchor-ms` and `tc-start` by the same amount, in one undo step. **It is clamped** so that neither goes below 0; both then move by the clamped amount (`{:anchor 120 :tc 3600.12}` nudged −500 ms gives `{:anchor 0 :tc 3600.0}`). Without a `tc-start` only the anchor moves, from a default of 0.
- No two shows the import enables overlap.

**CDJ position → show beat** (`playback/djlink-beat [show pos now-ns latency-ms]`, bpm 128, anchor 120 ms, length 512 beats).

| Position | Beat | Active? |
|---|---|---|
| `{:ms 60120 :playing? true}`, latency 0 | 128.0 | yes |
| `{:ms 60120 :at-ns t :pitch 1.06 :playing? true}`, read 100 ms after `t` | (60120 + 106 − 120) × 128 / 60000 = 128.226 | yes |
| `{:ms 60120 :playing? true}`, latency 40 | 128.085 | yes |
| `{:ms 50 :playing? true}` | −0.149 | no (before beat 0) |
| `{:ms 90000 :playing? false}` | — | no (paused) |

**Deck rule** (`djlink.decks/driving [decks]` → player or nil).

| Decks | Driving |
|---|---|
| 1 `{:playing? true :master? true :show-id a}`, 2 `{:playing? true :show-id b}` | 1 |
| The same, master moved to 2 | 2 |
| 1 `{:playing? true :show-id a :started-at 10}`, 2 `{:playing? true :master? true :show-id nil}` | 1 (master has no show) |
| 1 `{:playing? true :on-air? false :show-id a}`, 2 `{:playing? true :on-air? true :show-id b :started-at 5}`, mixer present, no master playing | 2 |
| Nobody playing | nil |

Invariants:
- At most one deck drives.
- A deck without a show never drives.
- With no DJM on the network, on-air is ignored (every deck counts as on air).

## 8. Risks

- **Hardware is moving under us.**
  - CDJ-3000X and XDJ-AZ give no metadata in beat-link 8.0.0, and the Opus Quad is limited (`01` §2).
  - Mitigation: R3's timecode path works with any player. The CDJ settings show "track not identified" for a deck instead of guessing. R6 picks up beat-link's OneLibrary work when it's released.
- **It can't be tested without a stick and CDJs.**
  - R0 records fixtures: an `export.pdb`, ANLZ files and an `exportLibrary.db` from a real stick, cut to a few tracks and kept in `test-resources/rekordbox/`.
  - Deck logic is tested through pure functions and a fake position atom, the way MTC is tested today (`test/laser_show/ui_test/timeline_editor_test.clj:328-344`).
- **The network.** Common failures:
  - rekordbox running on the same computer (port 50000);
  - Wi-Fi;
  - two network interfaces;
  - the macOS Local Network prompt for the packaged app (`01` §2).

  R4 turns each into a sentence in Settings. Whether the packaged app asks for permission is *unverified* (R0).
- **The signature changes when the DJ re-analyses a track.** The other keys still match it (RK-4), and the next import updates the stored signature.
- **Logging.** beat-carabiner already brings Timbre (`app.clj:236-240`). Two SLF4J providers on the classpath would make SLF4J warn and pick one; whether that happens here is *unverified*. R0 checks which one wins.
- **Timing.** Position packets jitter ~30 ms on CDJ-3000s (`01` §3), and the laser path adds its own delay.
  - Mitigation: interpolate from the last update with pitch (RK-10), and give a latency setting.
  - The jitter's effect on the beam is *unverified* until R0 measures it.
- **Mismatched tempo.** A show whose BPM differs from the track's drifts against the music. The import shows the difference (RK-6), and the inspector warns.

## 9. Questions

| # | Question | Proposed answer |
|---|---|---|
| Q-1 | RK-9: which deck drives the lasers during a blend? (A) the tempo master, falling back to the newest on-air playing deck; (B) always the deck that started playing most recently; (C) the deck with its channel fader highest (needs a DJM on the network) | **Answered 2026-11-25: A.** It's predictable, and you control it with the Master button |
| Q-2 | RK-7: default timecode scheme? | **Answered 2026-11-25: hour per track**, the TimecodeLink/BLT convention. Back to back when the set is over 23 tracks |
| Q-3 | RK-5: a matched show that already has a TC start you lined up by hand. Where is its beat 0? | **Answered 2026-11-25:** keep your alignment: anchor = `tc-start` minus its whole hour, shown in the row, editable. The first downbeat only for shows with no TC start |
| Q-4 | Unmatched tracks: create empty shows for them? | Yes, ticked by default per row ("New show"). They get title, artist, BPM, key, genre and length, so the library is ready to fill |
| Q-5 | When no show matches the playing track: dark, or a fallback (a vibe, or a generic beat-synced show)? | Dark in R5. A fallback show from phrases is R6 |
| Q-6 | A paused deck: dark (as stopped MTC is), or hold the frame? | Dark |
| Q-7 | Should History playlists (what was actually played) be importable, e.g. to check after a gig? | Yes, listed under the playlists, read only |
| Q-8 | Licences: the app is AGPLv3; beat-link and crate-digger say EPL-1.0 in their POMs (EPL-2.0 in the README). They are already shipped through beat-carabiner. Check compatibility before a public release? | Yes, before release; it doesn't block building. (Not legal advice.) |
| Q-9 | Do you play on CDJ-3000s, NXS2s, an XDJ, or an Opus Quad / CDJ-3000X? | **Answered 2026-11-25:** no CDJs to test on yet; build it to work across player types. Hence RK-14 (caps) and RK-15 (simulated deck) |

## 10. Alternatives considered

- **Beat Link Trigger as a bridge over OSC.**
  - It works today: BLT reads the decks and sends `/time`, `/speed` and the signature to our OSC server.
  - Rejected as the main path because it needs a second computer (port 50000), a script per user, and adds OSC jitter. It could be added later as one more chase source.
- **TCNet input from the free PRO DJ LINK Bridge.**
  - This is the official, sanctioned route: an open spec, millisecond position per deck, and title and artist.
  - Not in this plan: it needs AlphaTheta's Bridge app running, offers no beat grid or signature, and certified access may be required for the rest. It is worth a later plan if the reverse-engineered route breaks.
- **Reading rekordbox's desktop `master.db`.** It holds the same data as XML plus phrases, but it is encrypted, undocumented and locked while rekordbox runs. XML and the stick cover the need.
- **Store the set list as a document.** No phase needs it.
  - CDJ follow works in any order.
  - The timecode slots are written onto the shows.
  - Re-importing the stick rebuilds the list.

  Saved set lists can come later if you want to compare sets.
- **Match by rekordbox track ID.** It changes per stick (`01` §5).
- **Map position to beats through the track's beat grid** instead of the locked BPM. That would be exact for tracks with tempo changes (live recordings, edits), but it needs the grid at runtime. R6; most club tracks have one tempo.
- **Run every playing deck's show at once, mixed by fader.** It is closer to what the DJ does, but needs zone or output mixing rules. R6.
