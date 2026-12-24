# UX review 03: Timeline shows and music sync
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

Paths are under `src/laser_show/` unless they start with `debug-output/`, `plans/` or `test/`. Screenshots are under `plans/2026-12-03-ux-review/screens/@3feab830`.

## 1. Summary

The timeline editor is a capable arranger shaped like a DAW. Each drag previews locally and commits as one named undo step, presets dropped from the browser show a ghost clip first, the ruler switches between bars and time, and overlapping clips get hatched. The MIDI timecode chase sets the position from the timecode rather than integrating it, so it can't drift. The worst problems come when a show is running. One click on the editor's tempo lock, or a Duplicate in the library, can stop a show that follows timecode or the CDJs, and the show lock stops neither. The only explanation lands in the main window's status bar, and for the Duplicate there's none. When nothing plays, the Shows tab says only "Nothing playing", never why or what comes next. Getting from the library into the editor is the next problem: opening a show takes a right-click, while double-click, Enter and Space all play it on the lasers. A show programmed before the rekordbox import can't be bound to its track unless it's renamed to the track's title. Inside the editor, Dev can't see a moment without sending it to the lasers, and can't audition a TC or CDJ show without changing its sync. The editor also lacks the copy/paste, split, solo, markers and easy looping a DAW user reaches for.

## 2. Persona and method

**Dev** programs one laser show per track for a DJ friend's set, then runs it from MIDI timecode (sent by ShowKontrol, Beat Link Trigger or TimecodeLink) or by following the DJ's CDJs. Dev knows Ableton, Logic and Reaper, and spends hours in the editor: placing clips on bars, trimming, copying, auditioning a drop over and over. At the gig Dev watches the Shows tab and nudges the alignment.

**Journeys walked:** (a) a new show: length, tempo, clips on tracks lined up with bars, trim, move, copy, clip effects, a track's target; (b) play from the cursor, loop, scrub, zoom, and see what a moment draws; (c) File → Import from rekordbox… and matching tracks to shows; (d) running it: Sync Off, TC or CDJ, the now-playing bar, nudging, and what the screen says when the source stops, jumps or drifts; (e) the library: search, sort, duplicate, rename, delete, open.

**Screenshots, all looked at:** `dialogs/timeline-editor.png` (1440 × 860), `populated/shows.png`, `populated/shows-with-two.png` (also cropped at full resolution), `small-1280x800/shows.png`, `first-run/shows.png`, `dialogs/rekordbox-import.png`, `extra/rekordbox-import-friday-playlist.png`, `populated/settings-full.png`, `extra/settings-full-with-osc-defaults-and-cdjs.png` (deck table cropped), `extra/open-broken-project.png` (for how notices show at 1280), and `first-run/menu-file.png`, `menu-transport.png`, `menu-edit.png`.

**Code read:** `views/dialogs/timeline_cue_editor.clj`; `views/components/visual_editors/timeline_editor.clj` and `timeline/{header,inspector,browser,device_chain,drop,gesture}.clj`; `keyframe_timeline.clj`; `views/components/{show_table,now_playing,show_sync,djlink_settings,link_settings}.clj`; `views/tabs/shows.clj`; `views/dialogs/rekordbox_import.clj`; `events/handlers/{shows,timeline,rekordbox_import,djlink}.clj`; `events/show_lock.clj`; `timeline/{model,playback,shows,timecode,layout}.clj`; `rekordbox/{match,apply,timecode}.clj`; `djlink/decks.clj`; `input/mtc.clj`; `state/history.clj`; the relevant parts of `subs.clj` and `animation/show_time.clj`; README "Timeline Shows" and "Rekordbox and CDJs" (`README.md:132-171`).

**Prior work, checked against the code today:**
- From `plans/2026-11-07-improvement-review/01-views-ui.md@e842569c`:
  - **Fixed:** 01 F8 (Delete now deletes, `timeline_editor.clj:445-446`); 01 F9 (snap sends `:toggle? true`, `:757`; the zoom lives in view-local state); 01 F11 (the playhead and readout redraw from the clock, `:539-566` and `:598-633`); 01 F14 for the timeline (gestures preview locally and commit on release, `gesture.clj:1-14`); folders now pass their target to new tracks (`events/handlers/timeline.clj:281-287`). The overlap question is answered: overlapping clips all play, drawn hatched (`timeline_editor.clj:169-183`).
  - **Partly open:** 01 F23, hex literals in timeline views (`header.clj:217`, `inspector.clj:360`, `device_chain.clj:181`, `timeline_editor.clj:98,136,200,299`, `keyframe_timeline.clj:32-37`).
- **Still open:** `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` G1 (no retry after an error: `events/handlers/djlink.clj:179-195`) and G2 (`show-time/djlink-inputs` ignores `:caps`: `animation/show_time.clj:459-474`). Manual check H9 (real CDJs and a real stick) isn't done.
- P1–P8 and designs A–E are about busking; only P6 ("the screen must tell the truth") and P8 bear on this area. Research note 02 §3 #7, #12, #19 and #20, and note 08 §5 and §6 #7 and #11, are cited where they apply.

## 3. Findings

**TS-1 · One click in the editor can switch off a running show's sync and stop it, and the show lock doesn't prevent it** (Critical · code · new)
- **Meets:** in the editor of a show that follows TC or CDJ, Dev clicks the toolbar's tempo lock (`timeline_editor.clj:710-721`, enabled while chasing). Or Dev clicks the inspector's tempo button, which reads **Follow** while the tempo is locked (`inspector.clj:307-310`), three rows above the sync row, which is also labelled **Follow** (`:328`). Either unlocks the tempo.
- Other edits do the same. A TC show stops when a tempo change, a TC start change, a length change or a nudge makes its range overlap the next show's.
- **Code:** `wrap-normalize-timelines` turns the sync off for any changed show that breaks TS-6 or RK-8 (`events/handlers/timeline.clj:599-610`, `:612-664`). Then `unversioned` deactivates its chasing intent, so the show goes dark at once (`:476-488`).
- The show lock refuses this edit in the Shows table (`events/show_lock.clj:85-92`, `:148-153`), but `:timeline/apply-op` isn't in `blocked-events`. With the lock on, the editor edit goes through, and then **Undo is refused** (`:edit/undo`, `show_lock.clj:42`; the editor sends it, `views/dialogs/common.clj:84`).
- The notice that explains it goes to the main window's status bar (`views/status_bar.clj:62-78`), behind the editor window. At 1280 px that bar cuts notices to "Could no…" (`extra/open-broken-project.png`).
- **Why it matters:** Dev tweaks during a run. A misclick stops the show mid-track, the explanation lands where Dev isn't looking, and the lock meant to stop exactly this, and to keep Undo safe, does the reverse.

**TS-2 · Duplicating a show bound to a track makes the CDJs play neither copy, and nothing says why** (Critical · code · new)
- **Meets:** the row menu's **Duplicate** on a show imported from rekordbox (`show_table.clj:567-568`), for example to try a variant.
- **Code:** the copy keeps `:show/track` (`events/handlers/shows.clj:458-463` drops only `:timeline/chase`). The new show triggers a rematch (`events/handlers/djlink.clj:70-105`). Two shows at the same match level make the result `:ambiguous` (`rekordbox/match.clj:129-134`), and `deck-show` takes only `:matched` ("the lasers never guess", `djlink.clj:45-55`). With no show, the deck can't drive (`djlink/decks.clj:181-184`).
- If the track is playing, its show goes dark immediately. Otherwise it simply never plays at the gig.
- The only sign is "no show" in Settings' deck table (`subs.clj:2207-2212`). The Sync column's ⚠ checks only for a missing track or BPM (`subs.clj:3102-3111`).
- The UI can't unbind a track (no writer of `:show/track` besides the import), so the only fix is to delete one show. `:shows/duplicate` also passes the show lock (`show_lock.clj:34-108`).
- **Why it matters:** duplicating to make a variant is normal library work, and here it silently breaks the CDJ follow.

**TS-3 · Opening a show is hidden; the obvious gestures play it on the lasers** (High · seen + code · new)
- **Meets:** in the library there's no Open or Edit button (`populated/shows-with-two.png`). Double-clicking a row plays it by hand (`show_table.clj:538`), and so does Enter (`:594`). Space plays the first selected show when none has been played (`:591-592`; `events/handlers/shows.clj:720-728`).
- **Ways to open the editor:**
  - the row menu's **Open in Editor**, with no shortcut text (`show_table.clj:557-558`);
  - ⌘E, which nothing on screen mentions (`:597`);
  - the ✎ on the now-playing bar, which only exists once a show has been played (`now_playing.clj:191-195`, `:222-224`).
- **+ New Show** creates "Untitled" and leaves Dev renaming it in the table, not in the editor (`events/handlers/shows.clj:446-454`). The empty library doesn't mention File → Import from rekordbox… (`show_table.clj:669`; `first-run/shows.png`).
- **Why it matters:** Dev opens shows dozens of times a session. Every reflex (double-click, Enter, Space) fires the show at the rig while streaming (`populated/shows.png`: "Streaming to 3 of 3"). README documents this (`README.md:136-137`), but a DAW user expects double-click to open.

**TS-4 · When the source stops or a show is waiting, the Shows tab says only "Nothing playing"** (High · seen + code · relates to P6)
- **Meets:**
  - **Timecode stops:** a show goes dark 500 ms after the timecode stops. The fixed freewheel is `input/mtc.clj:37`, `:152-176`, and the chase needs it running (`timeline/playback.clj:136-159`). The now-playing bar then reads "Nothing playing", because `subs/now-playing` needs a chasing intent or a driving deck (`subs.clj:3174-3203`; `now_playing.clj:191-195`).
  - **Before a show's TC start:** the same message, with nothing like "Next: 'Innerbloom' at 02:00:00:06".
  - **CDJ:** the same when the deck pauses, when its track has no show, or when the CDJ network is off.
  - **What Dev has to go on:** the header has a small grey "MTC —" chip and no CDJ status at all (`views/tabs/shows.clj:67-82`; `populated/shows.png`). A master deck playing "Strobe" with "no show" shows up only in Settings (`extra/settings-full-with-osc-defaults-and-cdjs.png`).
  - **In the editor:** a CDJ show gets no chip, only MTC shows do (`timeline_editor.clj:704`).
- **Why it matters:** at the gig, dark lasers with "Nothing playing" leave Dev to guess between "timecode stopped", "not there yet", "wrong track version" and "network off". Research 08 §6 #7 (Locked / Coasting / Lost) and research 02 §3 #20 describe the missing honesty.

**TS-5 · The import can't bind a show Dev already programmed unless it's named exactly like the track** (High · seen + code · new)
- **Meets:** every row's Show combo defaults to **New show** (`extra/rekordbox-import-friday-playlist.png`). Its items are only the matched, suggested or ambiguous candidates, then "New show" and "Skip" (`subs.clj:808-820`).
- A show with no track is a candidate only when its name equals the track title after normalising (`rekordbox/match.clj:109-114`). A show named "Strobe laser v2" is never offered, so Apply creates an empty duplicate show "Strobe (Original Mix)" (`match.clj:182-185`; `rekordbox/apply.clj:64-82`).
- Nothing else binds a track: the inspector says "No track · Import from rekordbox (File menu) to bind one" (`inspector.clj:227-238`). CDJ sync refuses a show without one (`timeline/shows.clj:210-223`).
- **Why it matters:** "program first, bind later" is Dev's natural order, and the default path silently leaves the real show unbound.

**TS-6 · The editor has no preview: seeing a moment means playing it to the lasers** (High · seen + code · relates to research 02 §3 #7, #19)
- **Meets:** the editor holds lanes, inspector and effects, and no picture (`dialogs/timeline-editor.png`; `timeline_cue_editor.clj:81-133`). Clicking a lane only moves the cursor (`timeline_editor.clj:384-388`).
- To see bar 17, Dev plays or pauses there, which is live output while streaming. Dev then looks at the main window's Preview Grid, under a 1280 × 760 editor (`timeline_cue_editor.clj:84-87`), mixed with any grid cues still playing (`populated/shows.png`: B2 and C1).
- **Why it matters:** "what will the lasers draw here?" is the core question of programming. At a venue, with Stream on, there's no way to look ahead without the audience seeing it.

**TS-7 · A TC or CDJ show can't be auditioned in the editor, and the editor doesn't say why** (High · code + inferred · new)
- **Meets:** once Sync is TC or CDJ, Play, Stop and Back to Start are disabled (`timeline_editor.clj:680-702`), whether or not any timecode is coming in. Space, ruler clicks and seeks do nothing (`events/handlers/timeline.clj:383-386`, `:689-695`).
- The explanation is in tooltips on disabled buttons, which JavaFX doesn't show (inferred). The table's refusal at least gives a notice, but for a TC show it reads "Untick TC" (`events/handlers/shows.clj:190-195`), and there's no TC tick any more.
- **Workaround:** set Sync to Off, which is an undo step and marks the project unsaved (`shows.clj:631-644`), then back to TC, which can be refused for an overlap (`:603-629`).
- **Why it matters:** Dev iterates constantly. Without an external timecode source running, every audition costs two sync edits and a re-check of the overlap rule.

**TS-8 · A muted track saves with the show but isn't an edit, there's no Solo, and the library never shows mutes** (High · code + inferred · new)
- **Meets:** **M** beside every track (`header.clj:235-244`; `dialogs/timeline-editor.png`); no **S**.
- `:muted?` is a live field: not undoable, never marks the project unsaved, yet written whenever the project is saved (`state/history.clj:21-38`, `:63-66`; `events/handlers/timeline.clj:263-268`). Show rows carry no mute info (`timeline/shows.clj:330-348`).
- **Why it matters:** DAW users isolate a track by muting the others. Forget one mute, save for any other reason, and at the gig part of the show stays dark, with no sign outside the editor.

**TS-9 · DAW editing basics are missing or hidden** (Med · code · new)
- **What's there:** right-click on the canvas does nothing (`timeline_editor.clj:370` handles only the primary button). The keys are Space, Esc, ⌘D, ⌘A, Delete and ←/→ (`:418-458`).
- **What's missing:** clip copy, paste and cut; Alt-drag to copy; split at the cursor; markers (`timeline/model.clj:718-725` has no such ops).
- **Hidden:** a single clip can be deleted only with the Delete key. The CLIP inspector has no button (`inspector.clj:72-115`); only the multi-clip section does (`:117-123`).
- **Limits:**
  - a drag changes track only for one clip (`gesture.clj:129`);
  - ←/→ nudge by 1 or ¼ beat whatever the snap value (`events/handlers/timeline.clj:233-238`);
  - ruler scrubbing seeks on release, not while dragging (`gesture.clj:82-84`, `:153-154`);
  - Shift both adds to the selection and turns snapping off (`gesture.clj:55-57`, `:122`).
- **Why it matters:** each costs Dev a detour many times a session. Reusing a drop across shows is impossible: no clipboard, and one editor window at a time (`events/handlers/shows.clj:89-114`).

**TS-10 · Looping a section is fiddly** (Med · seen + code · new)
- **Meets:** the loop is a 6 px strip under the ruler (`timeline/layout.clj:17-28`). Toggling it on gives beats 0–4 (`timeline/model.clj:655-656`), so Dev drags the strip's ends to the drop.
- **Missing:** no way to draw a loop in the ruler, and no "loop the selection". The Loop start and Loop length fields sit below the fold at the default 300 px panel: `dialogs/timeline-editor.png` cuts off at "Import from rekordbox…", before the nudges and loop fields (`inspector.clj:334-345`).
- **Why it matters:** looping the 8 bars being worked on is the main iteration move in a DAW.

**TS-11 · Positions appear in two notations, and the fields have no units** (Med · seen + code · new)
- **Meets:** the ruler and readout count 1-based bars ("1.1.1", `timeline_editor.clj:66-73`; `timeline/layout.clj:283-319`). The inspector's fields hold 0-based beats with two decimals and no unit ("Length 16.00", `inspector.clj:26-36`, `:82-97`, `:291-293`; seen in `dialogs/timeline-editor.png`). Bar 17 is "64.00".
- TC start accepts only HH:MM:SS:FF (`timeline/timecode.clj:79-85`). Show length can't be typed in bars or m:ss.
- **Why it matters:** Dev thinks in bars ("drop at 33") and track time ("6:21"), and converts by hand.

**TS-12 · One idea, many words** (Med · seen + code · new)
- **Sync:** the table says "Sync · Off/TC/CDJ" (`show_table.clj:438`) and its menu "Sync: Timecode" (`:560-565`). The inspector says "Follow · Off/MTC/CDJ" (`inspector.clj:196`, `:328`). The import says "Timecode: one hour per track / Follow the CDJs / Leave as is" (`rekordbox_import.clj:211-215`).
- **Start and length:** "TC start" (`show_table.clj:480`) vs "Starts at" (`inspector.clj:311`); "Dur." m:ss vs "Length" in beats.
- **"Follow" means three things:** follow playhead (`timeline_editor.clj:771-773`), follow the global BPM (`inspector.clj:308`) and the sync row. The notice still says "Untick TC" (`events/handlers/shows.clj:195`).
- **Frame rate:** "30" in the inspector (`inspector.clj:163`) vs "30 fps" in the import (`rekordbox_import.clj:263-265`).
- **Why it matters:** Dev builds the show in the editor and runs it from the table; each switch means translating.

**TS-13 · Every new show carries a warning** (Med · seen + code · new)
- **Meets:** an unlocked show shows ⚠ "needs a BPM" in the Sync column even with Sync Off (`populated/shows-with-two.png`, both rows; `show_table.clj:405-418`; `subs.clj:3051-3060`). The inspector prints "Lock the tempo to follow timecode." in warning orange under Follow Off (`dialogs/timeline-editor.png`; `inspector.clj:257-272`).
- **Why it matters:** warnings everywhere teach Dev to ignore the one that matters, a real overlap.

**TS-14 · The TC start column is cut off at a laptop width** (Med · seen · new)
- **Meets:** at 1440 px, TC start reads "00:0…" (`populated/shows-with-two.png`, zoomed). The 11 columns ask for about 1220 px under a constrained resize policy, with Status (64 px, empty unless something plays) and Sync (112 px) fixed (`show_table.clj:469-481`, `:709`). At 1280 the table is about 795 px wide (`small-1280x800/shows.png`), so the cut is worse (inferred).
- **Why it matters:** TC start is the number Dev checks against ShowKontrol at the gig.

**TS-15 · Sync settings are scattered, and the CDJ latency label reads backwards** (Med · seen + code · new)
- **CDJ latency:** "ms (positive: the lasers run later…)" (`djlink_settings.clj:110-112`; `populated/settings-full.png`). A positive value actually runs the show *ahead* (`timeline/playback.clj:165-178`; plan RK-10's example: latency 40 → beat 128.085). Link's latency field uses different words and a spinner (`link_settings.clj:137-158`, `:250-254`).
- **MIDI timecode:** Settings → External Sync lists only Link and CDJ (`populated/settings-full.png`). There's no input choice, offset or freewheel time (fixed at 500 ms: `input/mtc.clj:37`, `:223-226`).
- **Why it matters:** latency set the wrong way doubles the lag. A USB-MIDI hiccup over 0.5 s blacks out a show, and Dev can't tune either.

**TS-16 · Nudging is uneven** (Med · code · new)
- **Meets:** the now-playing bar shows ±1 beat and ±10 ms only for a CDJ show (`now_playing.clj:209-213`). A TC show's nudges, which move its TC start (`timeline/model.clj:640-653`), live in the editor's inspector, below the fold (`inspector.clj:215-246`).
- The bar doesn't show the resulting offset ("Beat 0 at 0:00.120" is only in the inspector). Each click is its own undo step (`events/handlers/timeline.clj:155-160`, no coalesce key), and on a tightly packed TC show a nudge can trigger TS-1.
- **Why it matters:** live alignment needs a quick control that shows its result.

**TS-17 · A show whose tempo differs from its track is flagged only during the import** (Med · code · prior: rekordbox plan §8 "Mismatched tempo")
- **Meets:** the import shows "⚠ 128.00" when the show's locked tempo isn't the track's (`rekordbox_import.clj:148-152`; `rekordbox/apply.clj:55-62`) and keeps the show's tempo (`:90-100`). After that, no warning appears: `:show/track` keeps no BPM (`timeline/model.clj:473-476`), and the inspector has no such check (`inspector.clj:274-350`).
- The plan said "the inspector warns" (`git show 639000ae:plans/2026-11-25-rekordbox-cdj-sync/00-overview.md`, §8).
- **Why it matters:** a 0.04 % error drifts about 0.25 s over a 10:37 track. Dev will see the drift and blame the sync.

**TS-18 · The offset list may hand the timecode program the wrong numbers** (Med · seen + inferred · new)
- **Meets:** the Sync column and **Copy offset list** give beat 0's timecode, "01:00:00:03" and "03:00:01:01" (`extra/rekordbox-import-friday-playlist.png`). That's slot + first downbeat (`rekordbox/timecode.clj:4-6`, `:94`, `:154-163`). The tooltip calls it "Each track's TC start … to type into your timecode program" (`rekordbox_import.clj:267-273`).
- A program that wants the track's *start* would put beat 0 early by the downbeat offset: about 1 s, two beats, on track 3.
- **Why it matters:** an alignment error built in before the show starts. It needs the owner's answer (§8 Q5).

**TS-19 · Deck status lives in Settings, and the driving deck is shown only in bold** (Low · seen + code · G1 and G2 open)
- **Meets:** the deck table bolds the Show cell of the driving deck (`djlink_settings.clj:79-87`). "no show" offers no action (`subs.clj:2207-2212`).
- The deck rule can't be overridden from the UI (`djlink/decks.clj:186-203`). G1 and G2 are still open (see §2).
- **Why it matters:** during a blend Dev can't see or choose which deck drives.

**TS-20 · Polish** (Low · seen + code)
- the track Colour menu labels its items with hex codes (`header.clj:65-74`);
- the import's folder shows "▸ Gigs" while expanded (`rekordbox_import.clj:86`);
- the device chain says "drag an effect from the browser on the right" while the browser is closed (`device_chain.clj:171-174`; `dialogs/timeline-editor.png`);
- two add-track buttons sit side by side (`timeline_editor.clj:739-753`; `header.clj:259-265`);
- sorting by Sync and the "N on TC" count ignore CDJ shows (`show_table.clj:53`; `timeline/shows.clj:347`, `:480`; `views/tabs/shows.clj:64`);
- keyframes are deleted by right-click only (`keyframe_timeline.clj:293-296`).

## 4. What works well (keep these)

- **Gestures preview locally and commit once**, with a label Undo can name ("Move 3 Clips", "Trim Clip"): `gesture.clj:1-14`, `timeline/model.clj:819-852`. Esc cancels a drag (`timeline_editor.clj:429-432`).
- **The header and the lanes read one layout**, so rows always line up (`timeline/layout.clj:1-11`). Clips show "fx n", mutes dim them, and overlaps are hatched (`timeline_editor.clj:133-183`).
- **Dropping from the browser** shows a ghost clip with a snap guide, or highlights the clip or lane an effect would land on (`timeline_editor.clj:270-305`; `drop.clj:26-65`). The browser hint names the cursor and the track a click adds to (`browser.clj:32-35`), and the empty lane says what to do (`timeline_editor.clj:255-268`).
- **Navigation:** ⌘-wheel zooms at the pointer, Shift-wheel or a trackpad swipe scrolls time, fit-to-show, follow-playhead page flips, and scrolling by hand stops following (`timeline_editor.clj:522-537`, `:856-900`). Bars | Time and the ≈ on an estimated timecode are honest (`:590-633`).
- **The MTC chase** sets position rather than integrating it, so jumps, reverse and locates land exactly (`timeline/playback.clj:136-159`; `input/mtc.clj:71-150`). Shows on timecode can't overlap (TS-6, `timeline/shows.clj:120-201`), and refusals say why in words ("Overlaps 'X' (00:05:00:00–00:10:00:00)").
- **Sync controls show what applied:** a refused choice unselects itself (`show_sync.clj:23-44`), and the inspector explains in place (`inspector.clj:199-272`).
- **The import is careful:** it previews every TC start before Apply, shows counts ("0 matched · 3 new · 0 skipped"), never guesses an ambiguous match, keeps the show's tempo and flags the difference, applies as one undo step, "Import Set List", then shows the imported shows selected with a notice (`events/handlers/rekordbox_import.clj:267-290`). It also remembers the sync choice (`:46-52`).
- **The library:** search by scope with ranges ("120-128", "5:20"), ⌘F, Tab across cells, and a Delete that asks and says "Undo brings it back" (`timeline/shows.clj:365-465`; `views/tabs/shows.clj:136-146`; `events/handlers/shows.clj:477-495`). The now-playing bar's HELD and "CDJ n" chips say what is driving (`now_playing.clj:167-221`).

## 5. Features that most need a better UX

**1. Running a show from timecode or CDJs (a live sync strip and a guard on edits during a run)** — TS-1, TS-2, TS-4, TS-16, TS-19
- **Problem:** an edit or a Duplicate can stop the running show with no warning in the window Dev is using, and when the lasers are dark the screen doesn't say why or what's next.
- **Sketch:** a sync strip across the top of the Shows tab, in place of the lone MTC chip, with three parts:
  - each source's state: "TC 01:03:12:05 ● running / freewheel / stopped at …"; "CDJ: 2 decks · CDJ 1 master ▶ Strobe — deadmau5 → 'Strobe'";
  - what comes next: "Next on TC: 'Innerbloom' at 02:00:00:06";
  - when dark, the reason with a fix: "CDJ 1's track has no show [Bind a show…]", "Two shows have this track [Pick one]".
- The now-playing bar keeps ±10 ms / ±1 beat for any show that follows a source, and shows "Beat 0 +20 ms".
- An edit that would switch off a *playing* show's sync is refused, with the notice shown in the editor's own window. The show lock refuses the editor's timing edits as it already refuses the table's. Duplicate gives the copy no track.
- **Size:** M–L.
- **Tier 2:** the show lock is on the Tier-2 safety list, and Duplicate changes `:show/track` (`.agents/rules/planning-guide.md:19-24`). The strip alone is Tier 1.
- **Related:** `plans/2026-12-02-cdj-follow-gaps.md@5257d6b5` G1 and G2; rekordbox plan R6; research 08 §6 #7 and #11; research 02 §3 #20; P6 and P8.

**2. From the library into the editor, with a track bound to each show** — TS-3, TS-5, TS-12, TS-13, TS-14
- **Problem:** opening a show is hidden, while double-click, Enter and Space play it. A show made before the import can't get its track.
- **Sketch:**
  - double-click and Enter open the editor; the ▶ column gets a real ▶ button for Play, and the row an ✎;
  - a **Track** column shows the bound track or "—";
  - the row menu gets **Bind to track…** (pick from the last rekordbox library read, or "the track on CDJ n") and **Unbind**;
  - the import's Show combo lists every show without a track, best matches first;
  - one vocabulary everywhere: Sync · Off / Timecode / CDJ, TC start, Length;
  - ⚠ only on a show whose sync is on.
- **Size:** M.
- **Tier 2:** Bind and Unbind write `:show/track` (`planning-guide.md:20`). The open, play and wording changes alone are Tier 0–1.
- **Related:** rekordbox plan RK-4 and Q-4; research 02 §3 #7 (separate gestures to prepare and to fire).

**3. Auditioning in the editor** — TS-6, TS-7, TS-10, TS-11
- **Problem:** Dev can't see a moment without putting it on the lasers, can't play a TC or CDJ show by hand without changing its sync, and looping a passage takes fiddling.
- **Sketch:**
  - a preview pane docked right of the lanes, showing the show alone. It's tagged **ON THE LASERS** whenever its frames go out, and **PREVIEW** when Stream is off;
  - an **Audition** toggle in the editor toolbar: Space then plays a following show by hand from the cursor without touching its saved sync, and the show goes back to its source when Audition goes off (like a DAW's external-sync switch);
  - drag in the ruler's band to draw a loop, ⌘L loops the selection, and a toolbar chip reads "Loop 9.1–17.1";
  - fields read bars.beats ("9.1.1"), with beats in the tooltip.
- **Size:** M–L.
- **Tier 1:** UI state and a playback intent, no saved keys. A preview that renders a moment *off air* needs the owner's call on "one render per cue per tick" (zones invariant 8, the same rule design B's NEXT preview bends).
- **Related:** research 02 §3 #19 (Millumin's Silent Edition), live-performance README design B.

**4. Clip editing a DAW user expects** — TS-8, TS-9
- **Problem:** copy and paste, Alt-drag to copy, split, a right-click menu, Solo and markers are missing, and mute is saved without counting as an edit.
- **Sketch:**
  - right-click on a clip: Duplicate · Copy · Paste at cursor · Split at cursor · Delete · Track ▸ · Target ▸;
  - ⌘C / ⌘X / ⌘V, ⌘E to split, Alt-drag to copy;
  - dragging several clips across tracks keeps their offsets;
  - an **S** beside **M**;
  - mute becomes an undoable edit, and the Shows table badges "2 tracks muted";
  - markers on the ruler, later fed by rekordbox phrases and memory cues (R6).
- **Size:** M (L with markers).
- **Tier 1** for the editing. Markers add a saved key to shows (Tier 2). Moving mute into undo touches the policy in `state/history.clj:21-38` (Tier 1, with an owner question).
- **Related:** 01 "Carried over" (overlap rule), rekordbox plan R6.

**5. Sync settings in one place** — TS-15, TS-17, TS-18
- **Problem:** MIDI timecode has no settings, the two latency fields speak differently (the CDJ one backwards), and a tempo mismatch is flagged only once.
- **Sketch:** Settings → External Sync gains **MIDI timecode**: input, incoming rate, freewheel 0.5–5 s and an offset. All latency fields say "+ ms = the show runs earlier". The inspector warns "Show 128.00 BPM · track 127.95: drifts 0.25 s over the track". The offset list says which number it gives.
- **Size:** S–M.
- **Tier 2:** new saved preference keys, and `:show/track` would keep the track's BPM (`planning-guide.md:20`). The label fixes are Tier 0.
- **Related:** manual checks H8 step 4 and H9 step 3.

## 6. Quick wins (Tier 0)

- Notice text "Untick TC to play it by hand" → "Set Sync to Off to play it by hand": `events/handlers/shows.clj:195`.
- CDJ latency hint → "ms (positive: the show runs that much earlier, for lasers that lag; −500 to 500)": `djlink_settings.clj:111`.
- Inspector words: the row label "Follow" → "Sync", the segment "MTC" → "TC", "Starts at" → "TC start", and the tempo button's "Follow" → "Unlock": `inspector.clj:196`, `:308`, `:311`, `:328`.
- Show "30 fps" in the inspector's Frame rate items: `inspector.clj:163`, `:323-325`.
- Show the ⚠ only for shows whose sync is on (or as grey info), and use muted text for the inspector's TC hint while Sync is Off: `show_table.clj:405-418`; `inspector.clj:257-272`.
- Give TC start and TC end a min-width that fits "00:00:00:00": `show_table.clj:480-481`.
- Put a unit or a bar position beside the beat fields ("16.00 beats · bar 5"): `inspector.clj:26-36`, `:82-97`, `:291-293`.
- Device-chain hint: offer "Open the browser" when the browser is closed: `device_chain.clj:171-174`.
- Show ⌘E as the accelerator text of Open in Editor: `show_table.clj:557-558`.
- Empty library: add "or File → Import from rekordbox…": `show_table.clj:669`.
- Colour menu: a swatch with a name, not a hex code: `header.clj:67-73`.
- Import folder glyph "▸" → "▾", or none: `rekordbox_import.clj:86`.
- Counts and sort: "N on TC · M on CDJ", and sort by Sync covers CDJ: `views/tabs/shows.clj:59-65`; `timeline/shows.clj:347`, `:480`.
- Hex literals → `css.core` accessors (01 F23): `inspector.clj:360`, `device_chain.clj:181`, `header.clj:217`.

## 7. Screens not captured

- The Shows table while a show plays by hand, on TC, and on CDJ (the ▶, TC and "CDJ n" chips, the now-playing bar with HELD and nudges). Reach: double-click a row; MIDI timecode into a TC show; simulated decks (`input/djlink_sim.clj`) with a show bound by importing `test-resources/rekordbox/collection.xml`.
- The timeline editor at 1280 × 800 and at its minimum, 960 × 560: whether the toolbar overflows and the footer (Target, Pattern, Close) stays on screen. Reach: New Show from Cue on a 1280 × 800 window.
- The editor with the browser open and a clip selected, effect cards in the device chain, and a keyframe modulator in a parameter. Reach: the ⊞ toggle, select "Triangle", click an effect.
- The inspector scrolled to Alignment, the nudges and Loop; a CDJ show's inspector with its hint. Reach: scroll the detail panel; set Follow to CDJ.
- The track header's right-click menu, its Colour submenu, and the Target menu from a chip.
- The import with Matched, Suggested and Ambiguous rows and the tempo ⚠, and the notice after Apply. Reach: import Friday twice, with one show renamed to a track's title.
- The status-bar notice after an edit turns a sync off (TS-1). Reach: a TC show overlapping another, then Lock / Follow in the editor.
- A row's ⚠ tooltip for an overlap; the editor's MTC chip in its running and freewheel states.

## 8. Questions for the owner

1. While a show is driven by TC or a CDJ, should an edit that would turn its sync off be refused (or asked about) instead of stopping it? And should the show lock refuse the editor's tempo, TC start, length and nudge edits, as it refuses the table's?
2. Duplicating a show that has a track: should the copy drop the track, or keep it and ask which of the two the CDJs should play?
3. Should double-click open a show's editor (with ▶ and Enter to play), as libraries and DAWs do? `README.md:137` documents the opposite today.
4. Is an off-air preview in the editor acceptable, given "one render per cue per tick"?
5. The offset list: should it give each track's start slot (01:00:00:00) or beat 0 (01:00:00:03)? Which do ShowKontrol and TimecodeLink expect?
6. MIDI timecode: should the 500 ms freewheel and a global offset be settings? When timecode stops, should the lasers stay dark (as now) or hold for a while?
7. Is it intended that a track's mute is saved with the project without being an undoable edit or marking the project unsaved?
8. Should Link, MTC and CDJ share one "laser latency" setting?
9. Should Dev be able to choose which deck drives during a blend (Auto, or CDJ 1–4) from the Shows tab?
