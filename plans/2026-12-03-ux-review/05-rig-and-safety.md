# UX review 05: Rig setup, calibration and safety
**Status:** Review (2026-12-03)   **Last verified against:** 426648c2

Paths are under `src/laser_show/` unless they start with `debug-output/`, `docs/`, `plans/` or `test/`. Screenshots are under `plans/2026-12-03-ux-review/screens/@3feab830`.

## 1. Summary

Setting up one laser works well: the inspector fits 1280 × 800, any edit that widens a live laser's zone asks first, and opening a show made on another rig explains itself. Setting up four, making them safe and handing them over is where Max gets slow and unsure, because nothing shows the rig's safety state at a glance and the check before doors means clicking every card. The worst problem is that **Scans the audience** and the **Crowd Scanning** group are two separate switches for one fact, and only the tag keeps All, Left, Right, Odd and Even cues off an audience laser (RS-1). Several paths start a laser drawing its whole range at once with no zone set (RS-3, RS-8), and a test pattern left on is invisible outside its own inspector (RS-4). Identify, ordering and Scan are slow or silent (RS-5, RS-6).

## 2. Persona and method

**Max** is a touring laser tech. He arrives an hour before doors with 4 lasers: two on the stage floor and two on a truss, one of the truss pair scanning the audience. He knows IDN, DACs and laser safety, but not this app's words. He must find, order, align, calibrate and make safe the lasers, then hand over to an operator who busks on Perform.

**Journeys walked:**
- (a) Scan, Add Manual…, LSPS and add-on drivers, naming, ordering, Identify.
- (b) The test pattern, Axis Transform, RGB Curves, Corner Pin, scan rate and the fit guard.
- (c) The limit and blocked areas, Copy to… and Mirror to…, Scans the audience, Exclude from All, the show lock, and a check before handing over.
- (d) The automatic and custom groups, the Middle laser and Split width, and the zones and maps.
- (e) File → Open of a show made on another rig (the rig report), and the self-saving rig file.

**Screenshots, all looked at:**
- `first-run/projectors.png`, `first-run/zones.png`
- `populated/projectors.png`, `projectors-selected.png`, `zones.png`, `zones-left.png`, `after-opening-other-rig-project.png`, `settings-full.png` (Add-ons) and `perform.png`
- `small-1280x800/projectors.png`, `projectors-selected.png`, `zones.png`
- `dialogs/add-projector-manual.png`, `zone-group-editor-new.png`, `rig-report-on-open.png`
- `extra/projectors-selected-full-inspector.png`, `extra/projectors-laser-error.png`, `extra/grid-with-one-laser-erroring.png`
- `docs/images/projectors.png` and `docs/images/zone-groups.png`

**Code read:**
- Views: `views/tabs/projectors.clj`, `views/tabs/zones.clj`; `views/components/{rig_strip,safety_editor,group_matrix,zone_chips,zone_maps_panel,driver_fields,rig_file_status,addon_settings,preview}.clj`; `views/dialogs/{add_projector_manual,rig_report,zone_group_editor}.clj`.
- Events: `events/handlers/{projector,rig,rig_autosave,zone_groups,addons,connection,history,menu}.clj`, `events/safety_guard.clj`, `events/show_lock.clj`.
- Routing, state and output: `routing/rig.clj`; `state/{rig_file,domains}.clj`; `output/discovery.clj`; `idn/hello.clj` (discovery only).
- Behaviour only, safety stage: `animation/safety.clj`, `animation/test_pattern.clj`, `backend/multi_engine.clj` (`engine-inputs`, `projector-frame`).
- Also: `backend/output_errors.clj`, `vibes/library.clj` (who counts as the audience), `services/frame_service.clj` (`preview-data`), `docs/OUTPUT_DRIVERS.md` and README `:88-106`, `:224-229`.

**Prior work, checked against the code today:**
- **P4** (multi-laser setup) is still open: the strip is 1-D and full of jargon, and at laptop size the group rows are now hidden by default (Q-L-2 A). **P8** is still open: a laser's safety zone and audience tag show only in its inspector.
- **01 F7** is fixed: `views/tabs/projectors.clj` no longer reads the clipboard. **01 F23** is still open: hex literals remain in `projectors.clj:373,524,570,611,638,651,733,773,873`, `rig_strip.clj:157,424,428` and `zones.clj`.
- `plans/2026-11-19-zones-needs/08-rig-setup-ux-future.md@5ad5a88d`, today:

| 08 item | Today |
|---|---|
| P-1 front/back, high/low | Open: one left-to-right order only (`routing/rig.clj:235-247`) |
| P-2 audience vs truss | Partly fixed: a tag box, and an offer to Exclude from All (`views/tabs/projectors.clj:296-312`, Q-Z2-2 A). A new trap, RS-1 |
| P-3 several zones per laser | Open: virtual projectors are "not sent to any laser yet" (`views/tabs/zones.clj:281`) |
| P-4 safety across outputs | Partly fixed: Copy to…, Mirror to…, Every other projector. No parts, no "checked" (RS-7) |
| P-5 which laser is which | Partly fixed: Identify exists. No number, no walk (RS-5) |
| P-6 DHCP / new IP | Fixed for devices with a unit id: "X moved to … (same unit)" (`routing/rig.clj:706-712`). IP-only devices still come back new, and the identity line says so |
| P-9 missing lasers | Partly fixed: "Not found in the last scan" on the card (`rig_strip.clj:86-99`) |
| P-10 rented rigs | Partly fixed: R-22's report and the set-up question are built |
| P-11 shared networks | Open: no network choice, and a silent empty Scan (RS-6). Forget works on Off cards only |
| P-7, P-8, P-12, P-13 | Open or partial; not a 4-laser problem |

- Of 08's R-items, R-4 and R-22 are built, and R-7, R-19, R-21 and R-25 are partly built. **The biggest gaps for Max are R-24 with R-12's "copied, not checked" (RS-2), R-1 and R-2 (RS-5), R-18 (RS-6) and R-6 (P-1).**
- None of design E is built. Its setup half (E2: the walk, numbers, templates) and E3 (status words, UNVERIFIED, the audience role) are the parts Max needs. The live half (E1) belongs to the performer.
- Zones Q1 (how many lasers, laid out how) is still open. Max's rig (two on the floor, two on a truss, one of those scanning the audience) is S-3, and touring makes it S-6 (`plans/2026-11-19-zones-needs/01-scenarios.md@5ad5a88d:20-57`).

## 3. Findings

**RS-1 · "Scans the audience" and the Crowd Scanning group are two switches for one fact, and only the tag keeps All cues off the audience laser** (Critical · code + seen · new)
- **Meets:**
  - the inspector's **Scans the audience** box (`populated/projectors-selected.png`);
  - the Zone Groups list's "Crowd Scanning · Audience scanning projectors · 0" (`populated/zones.png`);
  - the Crowd Scanning row under the cards. It is under the fold at both 1440 × 900 and 1280 × 800 (`populated/projectors.png`, `small-1280x800/projectors.png`) and shows only in the tall `extra/projectors-selected-full-inspector.png`.
- **Code:**
  - `vibes/library.clj:90-100` makes the audience the `:crowd` group plus every ref that reaches a *tagged* laser. Membership of `:crowd` is a plain toggle that doesn't tag (`events/handlers/projector.clj:620-628`), and the tag doesn't join the group (`:568-580`).
  - The amber "This laser is in All…" offer appears only for the tag (`views/tabs/projectors.clj:296-312`).
  - The vibe lint reads only that audience set (`vibes/library.clj:541-549`), so a laser that is in Crowd Scanning but untagged raises nothing.
- **Why it matters:**
  - Max's natural move is to put the audience laser in the group whose own description is "Audience scanning projectors". If he does only that, every All, Left/Right and Odd/Even cue still reaches it, and vibes treat those cues as safe: a vibe that doesn't allow the audience sends beams into the crowd. S-3 says "Audience limits can't be broken by a cue or an effect".
  - With the tag alone, cues made for Crowd Scanning play nowhere. Doing it right takes three actions in two places: the tag, Exclude from All, and the group's row.

**RS-2 · Nothing shows the rig's safety at a glance: a card says nothing of its zone, its tags or its test pattern** (High · seen + code · P8, 08 R-24/R-12, E3)
- **Meets:**
  - Each card shows its number, name, address, On, status, a 44-px thumbnail and an unlabelled "12%" (`populated/projectors.png`).
  - Whether a laser scans the audience, has blocked areas, or has a zone at all is only in its inspector (`extra/projectors-selected-full-inspector.png`). Being excluded shows only as "–" in place of the number.
- **Code:**
  - `card-sections` (`views/components/rig_strip.clj:330-337`) draw no tags, though `subs/rig-cards` carries `:tags` (`subs.clj:1929`).
  - The thumbnail outlines the limit, never the blocked areas (`views/components/preview.clj:192-208`).
  - A zone never set and one set to the whole range are the same value (`animation/safety.clj:19-21`; `normalize` of nil gives the default, `:71`).
  - There is no check of the rig, and no "checked" or "unverified" state, anywhere in `src/`.
- **Why it matters:** at every gig, the handover question "is every laser safe?" means clicking four cards and reading four canvases. Nothing tells Max that a zone was never touched, or was copied and never looked at on the stage.

**RS-3 · A laser draws its whole range the moment it is on: Add Manual… adds it On, and ticking On while streaming asks nothing** (High; Critical for an audience laser · code + seen · r05 #13)
- **Meets:** the Add Projector dialog has no On box and says nothing about output (`dialogs/add-projector-manual.png`). The new card appears ticked On.
- **Code:**
  - Lasers added by hand start enabled (`events/handlers/projector.clj:379`, `:389`); scanned ones start off (`:170`, `:188`).
  - `:projectors/set-enabled` has no guard (`:545-554`).
  - A new laser has no `:safety`, which reads as the whole range (`animation/safety.clj:19-21`, `:71`).
  - The Z1 question only looks at lasers that are already outputting (`events/safety_guard.clj:62-71`).
- **Why it matters:** during setup Stream is on, because Identify and the test pattern need it (`views/tabs/projectors.clj:593-601`). An audience laser added or ticked On then draws whatever is playing, everywhere it can reach, before its zone, tag or Exclude from All are set. S-7 wants a new laser to pick up content at once, so turning it off isn't the fix. What's missing is a "zone not set" state, and a question when such a laser goes live while a cue plays.

**RS-4 · A test pattern left on stays on, never asks, and only its own inspector says so** (High · code + inferred · P6, S-8)
- **Meets:** TEST PATTERN's button reads "Hide test pattern" only while that laser's card is selected. The screenshots show it off (`populated/projectors.png`).
- **Code:**
  - `:projectors/toggle-calibration` puts the grid on the laser at once, without asking even while a cue plays (`events/handlers/projector.clj:934-943`). Identify does ask (`:765-769`).
  - The state survives tab changes and Stop/Stream. Only the toggle, removing that laser (`events/helpers.clj:255`) and Open (`state/persistent.clj:340-343`) write `[:projector-ui :calibrating-projector-id]` (`state/domains.clj:398-399`).
  - The card keeps saying "Streaming · 60 fps" (`rig_strip.clj:68-84`).
  - The Preview Grid's laser pane draws the picture *before* calibration and the test pattern (`views/components/preview.clj:153-154`, `services/frame_service.clj:567-581`).
  - SHOW LOCK doesn't refuse the toggle (`events/show_lock.clj:34-108`).
- **Why it matters:** Max aligns a truss laser, clicks the next card to set its zone, and hands over. The truss laser draws a grid all night while the operator's preview shows the show. A stray click on the Projectors tab during the show does the same.

**RS-5 · Telling the lasers apart means one laser at a time, the same grid on each, and only while streaming** (High · seen + code · P-5, 08 R-1/R-2/R-3, E2)
- **Meets:**
  - In the tour, lasers on one IP fell into name order: 1 Stage Left, 2 Stage Right (the split middle laser), 3 Truss Center (`populated/projectors.png`, `extra/projectors-laser-error.png`). So the group Center holds "Stage Right", and the app says nothing about it.
  - Identify is grey, with "Turn on Stream to see it on the laser" (`docs/images/projectors.png`).
- **Code:**
  - A laser with no place yet is ordered by IP, then by name (`routing/rig.clj:222-247`). Names such as Left, Center and Right aren't read.
  - Identify flashes the same white 5 × 5 grid on every laser for 3 s (`animation/test_pattern.clj:12-18`, `:47-60`, `:86-94`; `events/handlers/projector.clj:756-775`), and needs Stream on (`views/tabs/projectors.clj:626`).
  - There is no number on the laser and no "check order" sweep.
- **Why it matters:** scanned lasers are named by IP or host (`projector.clj:179-181`). Ordering four of them means select, Identify, look, and again for each. A wrong order only shows later, as Odd/Even landing on the wrong lasers.

**RS-6 · Scan says nothing when it finds nothing, and IDN scans with one broadcast and no network choice** (High · code + inferred · P-11, 08 R-18)
- **Meets:** after a Scan the header still says "No lasers yet: Scan finds them, or add one with Add Manual..." (`first-run/projectors.png`). Settings has no network section (`populated/settings-full.png`).
- **Code:**
  - A scan with no warnings and no moves gives no notice (`events/handlers/projector.clj:270-273`).
  - IDN sends one limited broadcast to `[:projector-ui :broadcast-address]`, which defaults to 255.255.255.255 (`:122`, `state/domains.clj:412-413`). No view writes that address.
  - Add-on drivers get every interface's broadcast (`output/discovery.clj:62-80`, `:184-186`). `docs/OUTPUT_DRIVERS.md:233` notes that the OS sends a limited broadcast out of just one interface.
- **Why it matters:** at a venue, the laptop is often on house Wi-Fi and wired to the laser switch. A scan that reaches only one of them, and says nothing, leaves Max guessing between "no lasers", "wrong network" and "firewall".

**RS-7 · Copy to… replaces each target's whole zone, and with Stream off it overwrites silently, audience lasers included** (Med · code · P-4, 08 R-12)
- **Meets:** Copy to… and Mirror to… under the canvas (`populated/projectors-selected.png`). Their menus list names only (not captured).
- **Code:**
  - The menus offer every other laser, and "Every other projector" (`views/components/safety_editor.clj:258-275`).
  - `copy-proposal` puts the source's limit *and* blocked areas on each target (`events/safety_guard.clj:284-297`).
  - It asks only for lasers that are outputting (`events/handlers/projector.clj:918-928`), and no notice says what was replaced.
- **Why it matters:** if Max copies a truss laser's zone to start the others, the audience laser's tighter zone is gone. One Undo brings it back, if he notices.

**RS-8 · Import n new lasers… and Set up rig turn the show's lasers on, at the show's addresses and with another venue's zones, without asking** (High · seen + code + inferred · Q-ZR-8)
- **Meets:** "Import 2 new lasers…" beside Close in the rig report (`dialogs/rig-report-on-open.png`).
- **Code:**
  - The button (`views/dialogs/rig_report.clj:259-261`) runs `:rig/import-new-lasers` with no question (`events/handlers/rig.clj:266-275`).
  - Lasers arrive as the show had them, On included (`state/rig_file.clj:192-198`, `:261-286`; Q-ZR-8 A).
  - Set up rig asks only about lasers already outputting (`rig.clj:163-179`, `:207-219`). Its text says the zones become yours, not that the lasers turn on (`rig_report.clj:58-59`).
  - Nothing checks whether an address being imported already belongs to one of this rig's lasers under another identity.
- **Why it matters:** while streaming, one click sends the show to addresses from another venue, under that venue's zones. On a shared festival network that address may be someone else's laser, or one of Max's own known here by its unit id.

**RS-9 · What the operator can change after handover isn't what Max expects** (Med · code · 08 R-25, Q-ZR-5, Q-Z3-6)
- **Code:**
  - The show lock refuses projector settings, tags, order, On, groups and wider zones (`events/show_lock.clj:34-108`). It doesn't refuse `:projectors/toggle-calibration` or `:projectors/add-effect`.
  - `pattern-edit?` only catches zone patterns (`:123-144`), so the calibration chain (corner pin, axis transform, curves) stays editable when locked.
  - The lock lasts for the session and freezes the operator's show edits too (`:2-12`).
  - Unlocked, Undo asks only when a zone would grow (`events/handlers/history.clj:146-173`), so undoing **Scans the audience** or **Exclude from All** is silent.
- **Why it matters:** Max wants to freeze the rig and let the operator keep editing cues. Today it's all or nothing, and "all" still leaves the geometry and the test pattern open.

**RS-10 · On the Projectors tab, group membership is under the fold, and + Group's dialog can't pick lasers** (Med · seen + code · P4, Q-L-2, 08 R-13)
- **Meets:**
  - At 1280 × 800 the strip shows only the cards (`small-1280x800/projectors.png`). At 1440 × 900 the rows stop at Odd (`populated/projectors.png`).
  - New Zone Group has only Name, Description and Color, under "Zone groups help organize zones into categories for easier routing." (`dialogs/zone-group-editor-new.png`). "Zones" there predates zones A–D.
- **Code:**
  - Until the divider is moved, the inspector gets 430 px (`views/tabs/projectors.clj:779-800`; `rig_strip.clj:503-518`).
  - + Group's tooltip says "tick the lasers in it" (`group_matrix.clj:183-190`), but the dialog has no lasers (`views/dialogs/zone_group_editor.clj:108-144`).
  - Create leaves the new row out of sight (`events/handlers/zone_groups.clj:64-76`).
- **Why it matters:** "the groups follow the order" is the tab's promise, and at laptop size Max can't see them follow.

**RS-11 · The Graphics tag does nothing, next to a Graphics group that routes** (Med · seen + code · 08 R-7)
- **Meets:** the Graphics box beside Scans the audience (`populated/projectors-selected.png`), and a Graphics group with 0 lasers (`populated/zones.png`).
- **Code:** the tag's tooltip calls it "a label for lasers that draw text and logos" (`views/tabs/projectors.clj:293`). Nothing in `src/` reads the tag; cues target the `:graphics` group (`state/domains.clj:440`).
- **Why it matters:** the box promises S-3's "text only on graphics lasers, set once". Ticking it changes nothing.

**RS-12 · A typo in a host shows a Java exception, and the header still says "4 on"** (Med · seen + code)
- **Meets:**
  - Balcony's card reads "Error: java.net.UnknownHostException: …" under "4 outputs · 4 on" (`extra/projectors-laser-error.png`).
  - The Grid shows only the toolbar's "Streaming to 3 of 4 · 1 error" (`extra/grid-with-one-laser-erroring.png`).
- **Code:** `backend/output_errors.clj:23-34` writes any Throwable as "class: message"; the card adds "Error: " (`rig_strip.clj:83`). The header counts On, not working (`:105-114`). The toolbar's tooltip does name the laser (`subs.clj:695-698`).

**RS-13 · Calibration happens one laser at a time, in white** (Med · code + inferred · S-8)
- **Code:**
  - Only one laser can show the test pattern (`events/handlers/projector.clj:934-943`; `backend/multi_engine.clj:156-169`). It is white (`animation/test_pattern.clj:36-60`), at one brightness for the whole rig (`state/domains.clj:400-401`).
  - Selecting a calibration effect puts its editor above SAFETY ZONE (`views/tabs/projectors.clj:752-765`), pushing the canvas down while the corner pin is edited.
- **Why it matters:** matching the overlap or white balance of two truss lasers needs both patterns on together. The workaround is playing a white cue on All.

**RS-14 · A new venue silently inherits the last venue's zones** (Med · code · 08 R-21, Q-R8, E3, r05 #17)
- **Code:** there is one rig file and it saves itself (`views/components/rig_file_status.clj:16-39`). The File menu has no rig items (`views/components/title_bar.clj:61-99`), and nothing marks a zone as checked here (as RS-2).
- **Why it matters:** yesterday's zone may let light into tonight's balcony, and the app can't say which lasers Max has checked tonight.

**RS-15 · Remove… and Forget this laser… are one action with two names; Remove's question leaves out the safety zone** (Low · code)
- **Meets:** Remove… in the inspector (`views/tabs/projectors.clj:743-750`), and Forget this laser… only on an Off card's right-click menu (`rig_strip.clj:364-367`).
- **Code:** Remove says "Its calibration goes too…" (`events/handlers/projector.clj:686`); Forget says "Its calibration and safety zone leave the rig" (`events/handlers/rig.clj:344`). Forget dispatches the same remove (`:353-365`).

**RS-16 · Words on the strip need a manual** (Low · seen · P4, P7)
- **Meets:**
  - "Driver frame", an unlabelled "12%", "split · 2 regions", "Middle laser: Split between Left and Right" and "Split width 75%" (`populated/projectors.png`).
  - "Identity: IP balcony-laser.invalid" for a host name (`extra/projectors-laser-error.png`).
- **Code:** the captions (`views/components/preview.clj:215-223`), the load meter (`rig_strip.clj:249-280`), the middle laser's texts (`group_matrix.clj:32-70`) and the identity line (`routing/rig.clj:206`).
- **Why it matters:** excluding Max's audience laser leaves 3 lasers in E. The new middle laser then splits by default (`routing/rig.clj:313-325`), and only that 10-px note says so.

**RS-17 · Choosing a group on the Zone Groups tab deselects the laser on the Projectors tab** (Low · code)
- **Code:** `:zone-groups/select` clears `[:projector-ui :active-projector]` (`events/handlers/zone_groups.clj:16-23`). Back on Projectors, the inspector reads "Click a card to set it up".

## 4. What works well (keep these)

- **Wider zones ask; narrower ones never do.**
  - An edit, Reset, a drag, a removal or a Copy that widens a live laser's zone asks by name. Its Allow applies only to the zone it asked about (`events/handlers/projector.clj:785-805`, `events/safety_guard.clj:317-357`).
  - The lock refuses only widening (`events/show_lock.clj:157-163`, `:243-246`, Q-Z1-5 A).
- **Failures go dark, and say so.** An unreadable zone keeps the laser dark, and the inspector says "Reset it to draw a new one" (`views/components/safety_editor.clj:301-304`, `backend/multi_engine.clj:138-154`).
- **The test pattern tells the truth.** It draws the real limit and blocked outlines in output space, after calibration (`animation/test_pattern.clj:5-9`, `:74-84`). Identify asks while a cue plays (`events/handlers/projector.clj:765-769`), and a note always says why Identify is off (`views/tabs/projectors.clj:593-604`).
- **Lasers keep their setup when their IP changes.** Stable identity by unit id moves a laser with a notice, and the identity line is honest when the device sends no unit id (`routing/rig.clj:706-712`, `views/tabs/projectors.clj:284-290`).
- **The rig report is a model to copy.** "Your rig's safety zones and calibration are kept.", one fix per row, and "Use the show's for…" asks first, then asks again if it would widen a live laser (`dialogs/rig-report-on-open.png`; `events/handlers/rig.clj:283-322`).
- **The inspector fits a laptop.** At 1280 × 800 its three columns, safety zone included, show without scrolling (`small-1280x800/projectors-selected.png`; plan 13).
- **The Zone Groups tab explains itself.**
  - Each automatic group gets a sentence: "The middle laser, Stage Right, is split: its left half is in Left." (`populated/zones-left.png`, `views/tabs/zones.clj:120-151`).
  - Maps warn "Lane 1 (Left) has no projector: zone A goes nowhere." (`first-run/zones.png`).
- **The tag path is helpful as far as it goes.** Tagging an audience laser offers Exclude from All (Q-Z2-2 A). The vibe lint names the scanner a cue reaches (`vibes/library.clj:513-539`).
- **The card is honest.** Its thumbnail is the driver's real last frame after calibration and safety, and a missing laser says "Not found in the last scan" (`rig_strip.clj:86-99`, `:282-299`).
- **Ordering works from the keyboard:** ← → select, Alt+← → move (`rig_strip.clj:470-485`).

## 5. Features that most need a better UX

**1. Rig check and safety at a glance, for the handover** (RS-2, RS-3, RS-4, RS-7, RS-14)
- **Problem:** the rig's safety state lives in four inspectors, and "never set", "copied" and "checked tonight" look the same. Test patterns and audience lasers are invisible on the strip and on Perform.
- **Design:**
  - Each card gets one status word (LIVE, OFF, ERROR, TEST PATTERN) and badges: a hatched AUDIENCE, "Zone: whole range" in amber or "Zone · 2 blocked", and Excluded. The thumbnail also outlines its blocked areas.
  - A **Check rig** button in the rig header lists what is wrong, each line with Go there:
    - "Truss 2 scans the audience and is in All";
    - "Stage Left's zone was never set";
    - "Truss 1 is showing the test pattern";
    - "Stage Right's zone was copied and not looked at".
  - **Hand over** runs the check, turns test patterns off and locks the rig.
- **Size:** M (L with the "checked" state).
- **Tier 1** for the badges and a read-only check: views, subs, a pure check. **Tier 2** once it saves "checked at this venue" (`state/rig_file.clj`) or holds back an unset zone's output (safety, which needs the owner's yes).
- **Related:** 08 R-24, R-12, R-25; E3; P8.

**2. One audience switch** (RS-1, RS-11)
- **Problem:** the tag and the Crowd Scanning group mean the same thing but act differently, and the safer-looking one (the group) doesn't protect. The Graphics box is a label next to a group that routes.
- **Design:**
  - **Scans the audience** becomes the only way. Ticking it shows the laser in Crowd Scanning (the group becomes automatic, like Left), and hatches its card.
  - It then asks once "Keep it out of All, Left, Right, Odd and Even?" (Q-R5), with Exclude as the default button.
  - The Graphics box becomes membership of the Graphics group, or goes.
- **Size:** M.
- **Tier 2:** audience gating is safety, and saved shows that list `:crowd` membership or tags need a migration (`state/migration.clj`) with an old-file fixture.
- **Related:** 08 R-7, Q-Z2-2, Q-R5; E3's audience role.

**3. Identify that numbers the lasers, and checks the order** (RS-5, RS-13)
- **Problem:** Identify shows the same grid on one laser for 3 s, so ordering four lasers is a loop of clicks. Alignment and colour matching need patterns on several lasers at once.
- **Design:**
  - Identify draws the card's number and short name large, inside the limit.
  - **Number all** lights every laser that's on with its number for 10 s.
  - **Check order** flashes them left to right while each card glows.
  - The test pattern gets "this laser / every laser", and a colour step for RGB Curves.
  - Optional: R-3's hint "names disagree with the order".
- **Size:** S–M.
- **Tier 1:** the test pattern's content and the Identify events, with no saved files. The clamps in `test_pattern.clj` stay as they are, and frames go through safety as now. Look at a frame contact sheet before and after.
- **Related:** 08 R-1, R-2, R-3; E2.

**4. Scan that explains itself** (RS-6, RS-12)
- **Problem:** an empty or partial scan is silent, and IDN reaches one interface only. Errors arrive as Java class names.
- **Design:**
  - After Scan, one line under the header: "Scanned en0 (192.168.1.255) and en1 (10.0.0.255): 3 IDN devices, 1 new", or "Nothing answered on en1".
  - IDN uses every interface's broadcast, as add-ons already do.
  - Card errors are in plain words, and an Off card's menu gets **Ignore this device**.
- **Size:** S–M.
- **Tier 1**, using the interfaces automatically. A saved network choice would be Tier 2 (saved config).
- **Related:** 08 R-18, P-11.

**5. Rows on the strip: truss, floor, audience** (P-1, RS-5, RS-10; the bigger bet)
- **Problem:** one left-to-right order can't place two lasers at the same x, one high and one low, or keep an audience row apart.
- **Design:** E's setup half. Each laser gets a row and an x within it, and the Audience row tags its lasers. Groups update on drop, and the strip stays as the compact view.
- **Size:** L.
- **Tier 2:** it changes the rig file's shape and needs a migration.
- **Related:** design E, 08 R-6 and R-9, zones Q1.

## 6. Quick wins (Tier 0)

- Remove…'s question names the safety zone, as Forget's does (`events/handlers/projector.clj:686`).
- A scan that finds nothing says "No lasers answered on <address> within 3 s" (`events/handlers/projector.clj:270-273`).
- **Show test pattern** asks while a cue plays, as Identify does (`events/handlers/projector.clj:934-943`, compare `:765-769`).
- The card's status reads "Test pattern" while its laser shows one (`views/components/rig_strip.clj:210-247`, from `subs/calibrating-projector-id`).
- Plain words for common network errors, for example "Can't find balcony-laser.invalid on this network" (`backend/output_errors.clj:23-34`).
- The identity line says "Host" for a host name (`routing/rig.clj:206`).
- The amber "in All" line also shows for a laser that is in Crowd Scanning but untagged, as a stopgap for RS-1 (`views/tabs/projectors.clj:296-312`).
- The Graphics tooltip says it is only a label and points to the Graphics group (`views/tabs/projectors.clj:293`).
- The Copy to…, Mirror to… and **Pin it to…** menus mark lasers that scan the audience (`views/components/safety_editor.clj:266-269`, `views/dialogs/rig_report.clj:188-193`).
- The card thumbnail outlines the blocked areas too (`views/components/preview.clj:202-206`; `subs.clj:1936` passes only the limit).
- New Zone Group says what a group is and where to tick its lasers (`views/dialogs/zone_group_editor.clj:109`).
- The header says "4 on · 1 error" (`views/components/rig_strip.clj:105-114`).
- Theme accessors replace the hex literals (01 F23; `views/tabs/projectors.clj:373,524,570,611,638,651,733,773,873`).

## 7. Screens not captured

- **The rig file line and its link.** "Rig saved 14:02", "Rig not saved: … Retry", the read-only banner and "What doesn't fit (n)" all need a rig file, and test mode has none. To reach them: set `[:rig-file :path]`, then open `friday.zip` and go to Projectors.
- **The set-up question** "Set up your rig from friday.zip?": open `friday.zip` with no laser On.
- **The Z1 question** "Allow light in a larger area on …?": while streaming, drag a limit outward.
- **The test pattern on:** "Hide test pattern", the brightness slider and the card's thumbnail grid. Click Show test pattern while streaming.
- **The audience offer:** tick Scans the audience on a laser in All to see the amber line and the Exclude button, then the strip with an excluded laser ("–").
- **An effect being edited at 1280 × 800:** select Corner Pin in the chain, to check how far SAFETY ZONE moves down (RS-13).
- **The card's right-click menu** (Identify, "Turn on every output of…", Forget this laser…), and the Copy to… and Mirror to… menus, opened.
- **Scan results:** new cards (Off), the "moved to … (same unit)" notice, and a scan that finds nothing.
- **Add Manual for other types:** Type LSPS, and an add-on driver's fields.
- **The show lock refusing a card drag** on the Projectors tab.

## 8. Questions for the owner

1. Should **Scans the audience** and the **Crowd Scanning** group become one thing (RS-1)? If so, should old shows that have only one of the two take the safer reading?
2. A laser whose zone was never set: should it stream the whole range while a cue plays, ask first, or start dark until its zone is confirmed (RS-3)? Should a new venue mark every zone unverified (Q-R8, E3)? Starting dark or capping power is a safety change and needs your yes.
3. On a laser that scans the audience, should Identify and the test pattern run at lower power or need a hold? Should N-10's audience brightness cap be built? Its value needs your yes.
4. Should the show lock also refuse calibration edits and the test pattern? Or do you want a separate rig lock (R-25) that leaves the operator's show editable (RS-9)?
5. Should **Import n new lasers…** and **Set up rig** bring lasers in Off (Q-ZR-8 B), or ask while streaming (RS-8)?
6. Zones Q1 is still open: is Max's rig of two floor and two truss lasers, one of them scanning the audience, typical? Rows (R-6) depend on it.
7. Should IDN's Scan send on every network interface, as add-on drivers already do, and is a network picker in Settings wanted (RS-6)?
