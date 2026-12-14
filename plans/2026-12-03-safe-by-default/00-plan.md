# Light only where you said: one audience switch, lasers that never start unasked, a rig check

**Status:** In progress: P1–P5 built on `safe-by-default/p1-p5` (`bb5419bd`…`096555e7`), not merged; see `as-built-p1-p5.md` (owner: all ★, 2026-12-13)   **Last verified against:** 426648c2 (behaviour re-checked at ae55a75c on 2026-12-13: it holds; line citations and some names drifted, see `plans/2026-12-13-alpha-safety-gaps/00-plan.md` Start here)
**Depends on:** none   **Supersedes:** none
**Related findings:** 05 RS-1, RS-2, RS-3, RS-7, RS-8, RS-11, RS-14; 01 FR-1; 08 ER-1; 09 TA-6; the quick wins 00 §8 gives this plan (Remove…'s words, the "in All" stopgap, the Graphics tooltip)

Paths are under `src/laser_show/` unless they start with `test/` or `plans/`. "Audience laser" means a laser that scans the audience. "Never set" means a projector map with no `:safety` key.

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

### What changed (2026-12-11), and what to answer again

The plan was written on the answer "★ Yes, old files must still work". AGENTS.md § No Users Yet makes the answer No (the owner, 2026-12-09), and the plan doesn't ask it. The rewrite changes only what dropping old-file support implies; every rule about when light may start is as it was:
- **No load conversion.** P5 has no `migration/tag-rows` (the box added to group-only lasers on load) and no `migration/crowd-group` (Crowd Scanning's definition added to a show without it). A rig file and a show open as saved (`01-contract.md` §0, §3). `state/migration.clj` is gone anyway (legacy-removal P1).
- **Decision 2 is gone.** It chose how old files load; nothing loads differently now. Its number is kept so the other decisions keep theirs.
- **The pin is today's routing, not old files.** `audience-files-test` and its "old files" fixture become `audience-rig-test` and `audience_rig.edn`: the same cases (box only, group only, both, neither, the Graphics pair), in today's shape, which today's UI makes. Its three tests now hold in every phase with no exception for P5 (`01-contract.md` §4). The P5 tests of the conversion are deleted.
- **Gates renamed:** `migration-test` is gone, and `routing.legacy-shows-test` is `routing.rig-shows-test` (legacy-removal P0).
- Code citations are still 426648c2's: this rewrite didn't re-verify them. P1's first step does, before the pin.

**Answer again:**
- **Decision 1** (one switch). §9 turned down "one key" because old files would lose their meaning or their protection on load. With no old files, that reason is gone, so decision 1 now has an option B: one key (§ Decisions).
- **Decision 3** (Graphics) follows decision 1, and no longer says how old files load.
- The other decisions (4–9) and P1–P4 are unchanged. Since audience gating is tier-2 safety (planning guide, item 5), the rewritten contract (`01-contract.md` §0, §2–§4) needs your review too.

### The plan

Light can start where nobody said: a laser in the Crowd Scanning group but without the **Scans the audience** box gets All cues from vibes that don't allow the audience (RS-1); Add Manual… adds a laser On with the whole range as its zone (FR-1); Import and Set up rig switch lasers on with another venue's zones (RS-8); Undo can switch a laser back on without a word (ER-1). This plan fixes those in five phases, each shippable alone. **P1** makes either switch protect. **P2** brings every new laser in Off and asks before a laser whose zone was never set turns on. **P3** has Undo, Redo, Copy and Remove ask before they let light out. **P4** adds a read-only **Check rig** and badges on the cards. **P5** makes the box and the group one switch; no file is converted on load (`01-contract.md`).

Read first: AGENTS.md "Safety Stage: Ask First"; `01-contract.md` (the saved shapes, the pin, and the "may this laser emit now?" table); D-28 (`plans/2026-11-19-zones/00-overview.md@e842569c` §2). Nothing here moves a safety stage or changes a limit: every change holds light back or asks first. P3 adds a function to `events/safety_guard.clj` (a safety-stage file), so its commits carry `Safety-reviewed:`.

Kept as they are (05 §4): wider zones ask and narrower ones never do (D-28), word for word where they ask today; an unreadable zone keeps its laser dark (D-29); the rig report's one fix per row and "Your rig's safety zones and calibration are kept."; Q-Z2-2 A's offer, where nothing happens by itself; a found laser comes in Off; the inspector's three columns at 1280 × 800.

**Next is** your review of this rewrite (decisions 1 and 3, and the contract), then P1, starting with its first commit: the pin (`01-contract.md` §4), green on P1's base. P1 only tightens, so it needs no answer; P2–P5 build on the ★ answers below.

### Decisions for the owner

1. **One audience switch** (05 Q1, 09 Q1, TA-6, overview Q5; **answer again**, 2026-12-11). Today a laser is an audience laser to vibes by its **Scans the audience** box (the `:crowd-scanning` tag), and cues sent to Crowd Scanning reach the lasers in that group (membership): two switches for one fact.
   - **A ★** **Scans the audience** is the switch and Crowd Scanning is its group: ticking the box puts the laser in the group, and ticking the laser in the group's row ticks the box. Both keys stay saved, and every writer sets them together. A laser whose keys disagree (hand-edited, or saved before P5) stays as saved, counts as an audience laser (P1), and the check lists it. Crowd Scanning can be renamed but not deleted, as All can't. *Cost:* P5 as planned (M); the switch table and invariant 6 stay. Recommended because it is the plan the reviews checked, and B can still come later with no migration.
   - **B** One key: being in Crowd Scanning is the only fact. The box shows and sets membership, vibes read membership, and the `:crowd-scanning` tag goes from the code and from files written after (a file that still holds it opens with it unread). *Cost:* about the same P5; it also removes the switch table, invariant 6 and the check's `:audience-split` row, and every test fixture's tag. A hand-edited file holding only the tag no longer counts as the audience.
   - **C** Two switches stay: P5 is dropped; P1's reading (either one protects) holds anyway, and the check (P4) keeps listing lasers that have one without the other.
2. *(Gone, 2026-12-11: it chose how old files load, and no file is converted on load now.)*
3. **The Graphics box** (RS-11, 08 R-7; follows decision 1). ★ The same pairing as decision 1 (with 1 B, the same single key): the box and the Graphics group are one switch (cues sent to Graphics reach the lasers ticked). Unlike Crowd Scanning, Graphics can still be deleted, and its box goes with it. *Otherwise* (the box goes): P5 deletes the box, and nothing writes or reads the `:graphics` tag.
4. **Add Manual… adds a laser Off** (01 Q2, overview Q6). ★ Off, like a scanned one; its card is selected and the dialog says "It's added off". *Otherwise*: On as today, and decision 5's question opens straight after Add.
5. **A laser whose safety zone was never set asks before it turns on** (01 Q1, 05 Q2, overview Q6). ★ Ask, streaming or not, once: its **Turn on** keeps the whole range as its zone (a recorded choice, so it never asks again), and Cancel leaves it off with its SAFETY ZONE in view. Nothing in the frame path changes: a never-set laser that is already on stays on, with a "Zone: never set" badge. *Otherwise* (a) no question: P2 keeps only the inspector line and the badge; or (b) start dark until the zone is confirmed: a hold in `backend/multi_engine.clj`'s `projector-frame` (a safety-stage change, its own phase with `Safety-reviewed:`), and every laser with no zone goes dark until someone clicks.
6. **Import n new lasers… and Set up rig bring lasers in Off** (05 Q5, RS-8). This reopens **Q-ZR-8**, built as A ("As the show had it. While streaming, its engine starts at the show's address, which on this network may be another device", `plans/2026-11-19-zones/10-questions.md@e842569c:272-274`). ★ **B**: a laser that comes in comes in Off, "as a scan finds a new laser, until you tick On on its card", with its zone and calibration as today; a laser already here keeps its own On. *Otherwise* A stands: P2 leaves both buttons alone, and only their words change ("They turn on as the show had them").
7. **Undo and Redo never let light out without asking** (08 Q1, overview Q7). ★ Ask first, in the question Undo already asks for a larger zone (D-28): when the step would turn a laser's output on while streaming, take Scans the audience off a laser, put an audience laser back in All, or give an audience laser a larger zone. Copy to… asks the same for an audience laser, streaming or not (RS-7). *Otherwise* (restore it off): Undo and Redo bring a laser back Off and say so, with no question, which leaves the redo stack holding a state the screen never showed; or a rig undo of its own (L, not planned here).
8. **A session check of audience lasers** (RS-14, E3, needs/08 Q-R8). ★ The check lists an audience laser whose test pattern hasn't been shown, or Identify run, while it was outputting since the app started. Session only: nothing saved, no power cap (E3's 10 % cap is a safety-stage change for later). *Otherwise* (saved "checked at this venue", R-12): Tier 2 on `rig.edn`, a later plan; or no such row.
9. **What replaces a removed laser's pins** (09 Q5). Today Remove… and Forget… preset "Replace references with: All", which spreads one laser's cues over every laser. ★ Preset a new **Leave them pinned (they draw nowhere)**: the cues keep naming the laser, their Target chip shows ⚠, and a laser found again at the same id gets them back. All and Clear references stay in the list. *Otherwise* All stays the preset, and only the words change.

Reply all ★ (1 A and 3 as written), or name the ids you'd change.

### Phases

The files each phase touches are in §4, its tests in §8, its screens under Screens.

| Phase | Branch | What the user sees | Size | Tier |
|---|---|---|---|---|
| P1 Either switch protects | `safe-by-default/p1` | A laser in Crowd Scanning is an audience laser to vibes and their lint; the "in All" line and **Exclude from All** show for it; Copy, Mirror and Pin menus mark audience lasers | S | 2 (audience gating; no saved file) |
| P2 New lasers come in off; first light asks | `safe-by-default/p2` | Add Manual…, Import and Set up rig add lasers Off; turning on a laser whose zone was never set asks once; SAFETY ZONE says "Never set" | M | 2 (safety) |
| P3 Undo, Redo, Copy and Remove ask first | `safe-by-default/p3` | One question, naming each laser, before a step lets light out; a line after Undo or Redo turns a laser on or off; Remove's pins preset to "Leave them pinned" | S–M | 2 (safety) |
| P4 Check rig and badges | `safe-by-default/p4` | **Check rig (n)** in the rig header opens a list with a fix on each line; cards show Audience, the zone's state and Not in All; the thumbnail outlines blocked areas | M | 1 (views, subs, a pure check, session UI state) |
| P5 One switch | `safe-by-default/p5` | The box and the group's row are one switch; Crowd Scanning can't be deleted and explains itself; Graphics routes; a file opens as saved | M | 2 (saved files: `rig.edn`, the project's `hardware.edn` and `:zone-groups`) |

## 1. Current behaviour (file:line)

### 1.1 Who counts as the audience
- **Vibes read the tag only.** `crowd?` is `:crowd-scanning` in `:tags` (`vibes/library.clj:77-80`). `audience-groups` is `#{:crowd}` plus every ref that reaches a tagged laser (`rig/refs-reaching`, `routing/rig.clj:528-533`, which counts lasers that are off, `:518-526`) plus the refs of tagged virtual projectors (`vibes/library.clj:82-100`). V6 A (`git show 6bedf257^:plans/2026-11-18-vibe-mode/00-overview.md`, §7) defined it this way: "a cue's destination zone group is `:crowd` or contains a projector tagged `:crowd-scanning`".
- So a cue *sent to* Crowd Scanning is an audience cue, but a laser that is only *in* Crowd Scanning makes nothing else one: its All, Left, Right, Center, Odd and Even cues stay playable in every vibe (`playable-cells`, `:204-214`; `playable-fx`, `:182-191`). The lint names scanners with the same predicate (`scanner-through`, `:479-489`), so it says nothing either.
- **Routing reads membership only.** A custom group's entries are the enabled lasers that list it in `:zone-groups` (`rig/rig-inputs` `:member-of`, `routing/rig.clj:270-284`; `ref-entries`, `:338-351`). Nothing in `src/` reads the `:graphics` tag.
- **The writers never meet.** `:projectors/set-tag` writes `:tags` only (`events/handlers/projector.clj:568-580`); `:projectors/toggle-zone-group` writes `:zone-groups` only (`:620-628`), and is what the Crowd Scanning row under the cards and the Zone Groups tab send (`views/components/group_matrix.clj:107-115`, `views/tabs/zones.clj:153-161`). The group's stored description is "Audience scanning projectors" (`state/domains.clj:445-449`), shown as is (`views/tabs/zones.clj:354-357`), and it can be deleted like any of your groups (`events/handlers/zone_groups.clj:220-249`, `:264-286`).
- The inspector's amber "This laser is in All…" line and its **Exclude from All** button show for the tag only (`views/tabs/projectors.clj:296-312`; Q-Z2-2 A: "Offer it… Nothing happens by itself"). The Graphics box's tooltip says "a label for lasers that draw text and logos" (`:293`).
- Copy to…, Mirror to… and the rig report's **Pin it to…** list lasers by name only (`views/components/safety_editor.clj:258-275`, `views/dialogs/rig_report.clj:188-193`), while the Target menu already marks audience groups (`views/components/target_control.clj:79`, `:170`).

### 1.2 How a laser becomes On
Engines are built for every enabled laser with a host while streaming (`backend/output_runtime.clj:56-69`; a missing `:enabled?` counts as on there and in `routing/rig.clj:41-44`), and the output-sync middleware starts one as soon as an event turns a laser on (`events/handlers/output_sync.clj`, `sync-needed?`; the pipeline, `events/core.clj:953-966`). The paths:
- **Scan:** a new output comes in Off (`projector.clj:157-170`, `:172-188`); a known unit at a new address moves and keeps its On (`routing/rig.clj:785-789`, `projector.clj:204-216`).
- **Add Manual…:** On, for IDN and every other driver (`projector.clj:379`, `:389`, "Manual = enabled by default"). The dialog says only "Choose the output type and enter its connection details." (`views/dialogs/add_projector_manual.clj:101-104`).
- **The card's On box:** `:projectors/set-enabled` (`views/components/rig_strip.clj:187-197`) applies at once, no guard (`projector.clj:545-554`). **Turn on every output of …** (`rig_strip.clj:357-363`) runs `:projectors/enable-all-by-ip` or `:projectors/enable-device` (`projector.clj:294-316`), the same. `:projectors/toggle-enabled`, `:projectors/set-service-enabled` (`:319-329`, `:530-538`) and `:projectors/update-settings` with `:enabled?` in its updates (`:475-508`) do it too; no view sends them.
- **Import n new lasers…:** `:rig/import-new-lasers` (`events/handlers/rig.clj:266-275`) → `rig-file/import-new-lasers` (`state/rig_file.clj:440-451`) → `bring-lasers` (`:261-286`), which copies the show's projector as it is, On included (Q-ZR-8 A). No question.
- **Set up rig:** `:rig/set-up-from-show` (`rig.clj:207-219`) brings the lasers the show had on (`rig_file.clj:192-198`, `:288-304`). It asks only when a laser *already outputting* would get a larger zone (`rig.clj:163-179`), and the question comes up only while no laser is on (`rig_file.clj:187-190`; `events/handlers/menu.clj:240`), so it never asks. Its text: "Their order, groups, safety zones and calibration become your rig." (`rig_report.clj:58`).
- **Undo and Redo:** restore the snapshot's projectors, On included (`events/handlers/history.clj:42-62`, `:136-144`).
- **Open and New:** the rig stays as it is (D-30; `state/persistent.clj:354-406`). **Start-up:** the rig file's lasers keep their On (`app.clj:179-203`, `rig_file.clj:533-549`); nothing streams until Stream.
- The show lock refuses every one of these user paths (`events/show_lock.clj:51-64`).

### 1.3 A zone that was never set
A projector made by a scan or Add Manual… has no `:safety` (`projector.clj:65-109`), and `safety/normalize` of nil is the whole range (`animation/safety.clj:19-21`, `:71`). Reset writes that same zone, so a Reset on a never-set laser writes nothing (`events/safety_guard.clj:257-261`, `projector.clj:842-846`). Nothing reads the difference: the inspector shows a full green square and "Limit x -1.00 to 1.00 y -1.00 to 1.00" (`screens/extra/projectors-selected-full-inspector.png`); the card's thumbnail outlines the limit only (`subs.clj:1936`).

### 1.4 Undo and Redo
One stack holds show and rig edits (`state/history.clj:21-38`). The only question comes from `ask-first-if-it-grows` (`history.clj:146-173`) through `guard/growing` (`safety_guard.clj:62-71`): projectors that were *outputting before* and whose zone *widens*. Turning a laser back on, restoring a removed laser that was on, untagging Scans the audience or clearing Exclude from All is silent; `apply-restore` only logs it (`history.clj:136-144`).

### 1.5 What the rig shows
A card draws its number, name, address, On, status, a thumbnail and a load meter (`rig_strip.clj:330-337`); `subs/rig-cards` carries `:tags` but no card section reads it (`subs.clj:1885-1937`). Being excluded shows as "–" in place of the number (`rig_strip.clj:149-159`). There is no check of the rig anywhere in `src/`.

## 2. Root cause

1. **One fact, two keys, one reader each.** "Scans the audience" is stored twice, `:tags` and `:zone-groups`, each with its own writer, and vibes read one while routing reads the other. The group's text promises what only the tag does. Graphics is the same pair, where the tag has no reader at all.
2. **"On" has many writers and no rule.** Add Manual hard-codes true, `bring-lasers` copies the show's, a restore copies the snapshot's, and the On box applies at once. The one guard, D-28, is about a zone *growing* on a laser *already* outputting, so every path that *starts* output, or that changes who counts as the audience, passes it.
3. **The model can't say "never set", and nothing adds the rig up.** Absence of `:safety` reads as the whole range everywhere, Reset can't record "whole range on purpose", and no function or view collects the rig's safety facts.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `guard/ask-review`, `guard/review-answer` (`events/safety_guard.clj:317-357`) | Every new question (first On, Undo/Redo, Copy) is "a question of its own": its Allow carries `:review-id`, applies only while what it asked about is unchanged, and `:confirmed? true` alone is no permission |
| `guard/outputting?`, `growing`, `growth` (`safety_guard.clj:25-30`, `:62-78`) | Unchanged; `light-changes` (P3, NEW) builds on them |
| `ask-first-if-it-grows` (`history.clj:146-173`), `ask-if-it-grows` (`rig.clj:163-179`) | Both widen to `light-changes` (P3); a question about growth alone stays word for word |
| The shared confirm dialog (`events/handlers/ui.clj:96-118`) and `h/show-notice` (`events/helpers.clj:73-87`) | The questions, and the line after an Undo, Redo or Import |
| `applied-value/applied-control` (`views/components/applied_value.clj`) | The On box and the tag boxes already show what applies after a refused click; a question is the same to them: the box stays off until Allow |
| `rig/refs-reaching`, `rig/reaching` (`routing/rig.clj:518-533`) | The audience rule keeps its shape; only the predicate it is given changes |
| `zone-groups/retarget-options`, `retarget-value` (`events/handlers/zone_groups.clj:108-127`, `:251-262`) | Remove's and Forget's choice gets one more value |
| `:ui/reveal-projector` (`ui.clj:20-28`) | The check's "Set its zone" and "Go there" |
| The Target menu's audience mark (`target_control.clj:79`, `:170`) | The same mark in Copy, Mirror and Pin menus |
| `subs/rig-cards` (`subs.clj:1885-1937`) | Gains `:audience?` and `:zone` for the badges |

NEW pieces, each justified: `rig/audience?` and `rig/zone-set?` (rig facts beside `enabled?`, `routing/rig.clj:41-47`; vibes, events and views all need them, and `crowd?` is private to vibes); `guard/light-changes` (one answer to "what light does this change let out", for Undo, Redo and Copy); `laser-show.routing.rig-check` (a read-only report; `routing/rig.clj` is 811 lines of routing already).

## 4. Changes per namespace

### P1 · Either switch protects (S, Tier 2, no saved file)
- `laser-show.routing.rig` (`routing/rig.clj:41-47`): **NEW** `audience?` [output]: `:tags` holds `:crowd-scanning`, or `:zone-groups` lists `:crowd`.
- `laser-show.vibes.library` (`vibes/library.clj:77-80`): `crowd?` becomes `rig/audience?`, so `audience-groups` (`:90-100`), `crowd-virtual-projectors` (`:82-88`) and the lint's `scanner-through` (`:479-489`) read either key. Docstrings at `:78`, `:91-96`, `:480-482` say so. V6 A and V10 A are kept and tightened, as design E's "Decisions it touches" says.
- `laser-show.views.tabs.projectors` (`views/tabs/projectors.clj:262-326`): the amber line and **Exclude from All** show when `rig/audience?` and not excluded (text unchanged); **NEW** `#projector-audience-by-group` line when the laser is in Crowd Scanning without the box; the Graphics tooltip (`:293`) tells the truth.
- `laser-show.views.components.safety-editor` (`safety_editor.clj:258-275`) and `laser-show.views.dialogs.rig-report` (`rig_report.clj:112-116`, `:188-193`): an audience laser's menu item reads "Truss 2 · audience" (`lasers-in-order` gains `:audience?`).
- `README.md:106`, `:201`: the audience rule names both ("a laser in Crowd Scanning or set to Scans the audience").

### P2 · New lasers come in off; first light asks (M, Tier 2)
- `laser-show.routing.rig`: **NEW** `zone-set?` [p]: `(contains? p :safety)`.
- `laser-show.events.handlers.projector` (`events/handlers/projector.clj`):
  - `handle-projectors-add-manual` (`:345-390`): `:enabled? false` in both branches (`:379`, `:389`); its docstring (`:349-350`) and `make-projector-config`'s (`:77-78`) say so.
  - **NEW** `turn-on` [state ids event]: the ids whose zone is set go on at once; when any is never set, nothing changes and `guard/ask-review` asks one question naming those, with intent `(h/parked event)` and `:zones` `{id nil}` for them (so their versions are recorded), and the one laser selected while it asks. Its Allow (`:review-id`): when `review-answer` isn't stale and the same ids are still never set and off, every id goes on and the never-set ones get `safety/default-safety`; otherwise nothing, and `guard/zone-changed-text`.
  - `set-enabled` (`:545-554`), `toggle-enabled` (`:530-538`), `enable-all-by-ip` (`:294-302`), `enable-device` (`:305-316`), `set-service-enabled` (`:319-329`): turning on goes through `turn-on`; turning off is as today.
  - `update-settings` (`:475-508`): drops `:enabled?` from its updates, as it drops `:driver` (`:490`).
  - `copy-safety` (`:898-928`): refuses a source with no `:safety` (nothing to copy but the whole range).
  - **NEW** `handle-projectors-accept-whole-range` {:projector-id}: writes `safety/default-safety` to a laser with no `:safety`; any other changes nothing. It widens nothing, so the show lock lets it through, as it lets a narrowing through (`events/show_lock.clj:18-21`).
- `laser-show.state.rig-file` (`state/rig_file.clj`): `bring-lasers` (`:261-286`) brings a laser that isn't here in with `:enabled? false`, and one already here keeps its own `:enabled?` beside its `identity-keys` (`:217-221`) (decision 6); `set-up?` (`:187-190`) becomes "a laser is on, or `[:rig :order]` lists one", so a rig set up from a show with its lasers still off isn't offered the set-up again (`menu.clj:240`, `rig.clj:232`).
- `laser-show.events.handlers.rig` (`rig.clj:266-275`): Import adds a notice naming what came in, off.
- `laser-show.events.handlers.history` (`history.clj:242-356`): label `:projectors/accept-whole-range` "Keep Whole Range".
- Views: `add_projector_manual.clj:101-104` (intro); `rig_report.clj:56-59` (NEW `#rig-setup-off` line) and `:259-261` (Import's tooltip); `safety_editor.clj:299-305` (NEW `#safety-never-set` line and `#safety-keep-whole-range` button; Copy to… and Mirror to… disabled while never set). `QUICKSTART.md:45`: "(found ones start off)" becomes "(found and added ones start off; turning one on before its zone is drawn asks first)".

### P3 · Undo, Redo, Copy and Remove ask first (S–M, Tier 2; safety-stage file)
- `laser-show.events.safety-guard` (tightening only; `Safety-reviewed:` on each commit): **NEW** `light-changes` [before after] → `{:starting :growing :unmarked :rejoined :audience-growing}`, each a vector of ids sorted by `str`: lasers outputting in after but not before; `growing` as it is; lasers in both, `rig/audience?` before and not after; audience lasers in both, excluded from All before and not after; audience lasers not outputting whose zone `safety/widens?`. A laser that after doesn't have is in none of them: it emits nothing. **NEW** `light-text` [state verb changes] (the sentences, §Screens) and `light-zones` [after changes] (`{id zone}` of every id named, for `ask-review`'s versions). `growing`, `growth`, `copy-proposal` and the rest are untouched.
- `laser-show.events.handlers.history` (`history.clj:146-173`): `ask-first-if-it-grows` becomes `ask-first-if-it-lets-light-out`: it asks when any entry of `light-changes` is non-empty. A step that only grows a live zone asks exactly today's question (title, message, intent `{:event/type …}` and `:zones`), so `history-handlers-test/undo-that-grows-a-live-zone-asks-test` and `undo-allow-gives-only-what-it-asked-test` keep their expected values; any other change titles it with the step's description (`(:description snapshot)`, as `apply-restore` logs it, `:136-144`) and puts `:changes` in the intent. The Allow restores only while `light-changes` and `light-zones` give what it asked about. **NEW** `restore-notice`: after an Undo or Redo that asked nothing, when a laser's On changed, one line.
- `laser-show.events.handlers.rig` `ask-if-it-grows` (`rig.clj:163-179`): the same `light-changes`, so a Set up rig that would put a laser turned on since the question back in All, or unmark it, asks; growth alone asks today's question (`rig-handlers-test/set-up-asks-before-widening-a-live-laser-test` unchanged).
- `laser-show.events.handlers.projector` `copy-safety` (`:916-928`): asks for `:growing` ∪ `:audience-growing`, so an audience laser asks streaming or not (decision 7); a Copy onto live lasers only asks today's question; the Allow compares `light-zones`, which is `growth` when nothing else changed.
- Remove and Forget (decision 9): `request-remove` (`projector.clj:669-693`) and `rig/request-forget` (`rig.clj:328-351`) preset `:keep`, and Remove's message names the safety zone; `retarget-options` (`zone_groups.clj:108-119`) lists `{:value :keep :text "Leave them pinned (they draw nowhere)"}` for a laser's pin only; `retarget-value` (`:251-262`) reads `:keep`; `remove` (`projector.clj:712-746`) skips `refs/replace-refs` for it; `replaced-text` (`zone_groups.clj:163-171`) gets its sentence.

### P4 · Check rig and badges (M, Tier 1)
- `laser-show.routing.rig-check` (**NEW**, pure): `problems` [state] → `[{:id :kind :level :projector-id :text :go :actions [{:label :event}]}]`, honest-status's live-row shape (its `00-plan.md` §7.2) with `:level` `:warning` or `:info` as `h/show-notice` names levels (`events/helpers.clj:89`); `:warning` rows before `:info`, then rig order (`rig/effective-order`). It reads `:projectors`, `:rig`, `[:projector-ui :calibrating-projector-id]`, `[:rig-ui :looked-at]` and `[:backend :streaming :running?]`. The kinds are in §7.
- `laser-show.subs`: **NEW** `rig-check-inputs` (that projection) and `rig-problems`; `rig-cards` (`:1885-1937`) adds `:audience?`, `:zone` (`:never-set`, `:unreadable`, `:whole` or `:set`, with `:blocked` n) and `:blocked-areas` for the thumbnail.
- `laser-show.views.components.rig-strip`: `rig-header` (`:116-143`) gains `#rig-check-button`; **NEW** `card-badges` in `card-sections` (`:330-337`); **NEW** `rig-check-panel` above the cards while `[:rig-ui :check-open?]`.
- `laser-show.views.components.preview` (`draw-thumbnail!`, `:192-208`; type-hinted file): outlines the blocked areas too, in the same dim grey as the limit (`limit-color`, `:188-190`).
- `laser-show.state.domains` rig-ui (`:505-513`): **NEW** `:looked-at` `#{}` and `:check-open?` false.
- `laser-show.events.handlers.rig`: **NEW** `:rig/toggle-check`. `laser-show.events.handlers.projector`: `toggle-calibration` (`:934-943`) and `identify` (`:771-775`) add the id to `[:rig-ui :looked-at]` when it lights while `guard/outputting?`.
- CSS: **NEW** classes `rig-badge`, `rig-badge-audience` (hatched, from `theme/semantic-colors`), `rig-badge-warn`; accessors only.
- **Interface for honest-status:** `subs/rig-problems` is the whole contract. Once honest-status's `subs/problem-sources` exists (its P1: the vector of subscription fns its `live-problems` reads), P4 adds `subs/rig-problems` to it, with rows in honest-status's row shape and `:group :rig`, which colours its problems chip (its P2) and never its band; until then the panel is the only reader. Nothing here reads honest-status. **For dark-means-dark:** the check reads only `[:projector-ui :calibrating-projector-id]` (`domains.clj:398-399`) and fixes with `:projectors/toggle-calibration` as it is; whatever dark-means-dark does to the test pattern while dark, the row stays true.

### P5 · One switch (M, Tier 2, saved files: `01-contract.md`)
- `laser-show.routing.rig`: **NEW** `tag-groups` `{:crowd-scanning :crowd, :graphics :graphics}`; **NEW** `switch-on?` [output tag] (tag or group: `audience?` is `(switch-on? o :crowd-scanning)`); **NEW** `with-switch` [output tag on?] (both keys set to on?).
- `laser-show.events.handlers.projector`: `set-tag` (`:568-580`) writes through `with-switch`, and changes nothing only when both keys already say on?; `toggle-zone-group` (`:620-628`) and `vp-toggle-zone-group` (`:636-642`) on a tag's group: in the group → both off, otherwise both on (§7's table).
- `laser-show.state.rig-file`: `adopt-group` (`:473-488`) adds the tag with a tag's group. No load path changes: `apply-rig-document`, `set-up-from-show` and `import-new-lasers` read both keys as saved.
- `laser-show.events.handlers.zone-groups`: `request-remove` (`:220-249`) and `remove` (`:264-286`) refuse `:crowd` as they refuse `:all` (`:228`, `:271`); `strip-membership` (`:78-88`) also drops the group's tag (only `:graphics` gets there).
- `laser-show.state.domains` (`:437-449`): Crowd Scanning's default description.
- Views: `projectors.clj:262-326` (both boxes show `switch-on?`; the Graphics box shows while the show defines Graphics; P1's by-group line goes); `zones.clj:120-151` (a Crowd Scanning sentence), `:352-357` and `:364-384` ("built in", no Delete…); `group_matrix.clj:117-129` (the Crowd Scanning cell's tooltip).
- `README.md:94`, `:102`: the boxes are the groups' switches, and Crowd Scanning is built in.

## 5. State placement

| Key / path | Lives in | Written by | Undo / dirty? |
|---|---|---|---|
| `[:projectors id :enabled?]` (`state/domains.clj:352`) | document (rig): `rig.edn`, and the zip's copy | `turn-on` (P2) and its Allow; `add-manual` and `bring-lasers` now write false | undo yes; never unsaved; the rig file follows (`history.clj` policy, `state/history.clj:21-38`) |
| `[:projectors id :safety]`, now with a meaning for "absent" (never set) | document (rig) | the zone edits as today; NEW `accept-whole-range`; `turn-on`'s Allow | same |
| `[:projectors id :tags]`, `[:projectors id :zone-groups]`, and the virtual projectors' | document (rig) | P5: written together by `set-tag`, `toggle-zone-group`, `vp-toggle-zone-group`, `adopt-group`, `strip-membership`; no load changes them | same |
| `[:zone-groups :crowd]` | document (show) | New Project's starter (`domains.clj:445-449`); from P5 never deleted, and nothing adds it on Open | undo yes; unsaved yes |
| `[:rig-ui :looked-at]` **NEW**, `#{projector-id}` | UI state, the session; New and Open keep it (`domains.clj:505-507`) | `toggle-calibration`, `identify` | no; read by `subs/rig-check-inputs` |
| `[:rig-ui :check-open?]` **NEW** | UI state | `:rig/toggle-check` | no; read by `rig-header` through `fx/sub-val` |
| `[:ui :dialogs :confirm :safety-review]` (`ui.clj:96-118`) | UI state | `guard/ask-review` | no |

No runtime atom changes. No async write: every question is answered by an event that names its `:review-id`.

## 6. Events and effects

| Event / effect | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:projectors/set-enabled` | yes (`projector.clj:1018`) | the On box (`rig_strip.clj:191-193`); its Allow, through `:ui/confirm` (`ui.clj:108-111`) | yes |
| `:projectors/enable-all-by-ip`, `:projectors/enable-device` | yes (`:980-981`) | the card menu (`rig_strip.clj:357-363`) | yes |
| `:projectors/toggle-enabled`, `:projectors/set-service-enabled`, `:projectors/update-settings` | yes | tests; `update-settings` also the inspector's fields (`projectors.clj:95`, `:108`, `:205`, `:241`), none with `:enabled?` | yes |
| `:projectors/add-manual`, `:projectors/submit-manual-form` | yes | the dialog's Add (`add_projector_manual.clj:153`) | yes |
| `:projectors/accept-whole-range` | **NEW** | `#safety-keep-whole-range` (P2); the check's row (P4) | yes |
| `:rig/import-new-lasers`, `:rig/set-up-from-show` | yes (`rig.clj:384`, `:390`) | `rig_report.clj:259-261`, `:80` | yes |
| `:edit/undo`, `:edit/redo` → `history/handle-undo`, `handle-redo` | yes (`menu.clj:455-465`) | Edit menu (`title_bar.clj:118`), ⌘Z (`dialogs/common.clj:78-84`, `commit_field.clj:31`) | yes |
| `:projectors/copy-safety` | yes | `safety_editor.clj:269`, `:274` | yes |
| `:projectors/request-remove`, `:rig/request-forget` | yes | `projectors.clj:745-749`; `rig_strip.clj:364-367` | yes |
| `:projectors/set-tag`, `:projectors/toggle-zone-group`, `:projectors/vp-toggle-zone-group` | yes | `projectors.clj:277`; `group_matrix.clj:114`, `zones.clj:158`; `zones.clj:213` | yes |
| `:zone-groups/request-remove`, `:zone-groups/remove` | yes | `zones.clj:378`; the confirm | yes |
| `:rig/toggle-check` | **NEW** | `#rig-check-button`, the panel's Close | yes |
| `:ui/reveal-projector`, `:projectors/toggle-calibration`, `:projectors/set-exclude-from-all` | yes | also the check's fix buttons (P4) | yes |

No new effect key. The notices use `h/show-notice` (a `:state` write and the existing `:dispatch-later`); the questions use `:dispatch` from `:ui/confirm`. The show lock already refuses every event above that changes the rig (`show_lock.clj:51-64`); `:projectors/accept-whole-range` and `:rig/toggle-check` go through it. `history-labels-name-real-events-test` and `blocked-events-name-real-events-test` keep every label and every blocked event a routed one.

## 7. Data examples and invariants

**`rig/audience?` (P1)**

| output | today (`crowd?`) | after |
|---|---|---|
| `{:tags #{:crowd-scanning} :zone-groups []}` | true | true |
| `{:tags #{} :zone-groups [:crowd]}` | **false** | true |
| `{:tags [:crowd-scanning]}` (a vector) | true | true |
| `{:tags #{:graphics} :zone-groups [:graphics]}` | false | false |
| `{}` | false | false |

A rig of `:p1` and `:aud`, in that order, both on and in All, `:aud` only in Crowd Scanning: `audience-groups` today is `#{:crowd}`; after P1 it is `#{:crowd :all :auto/right :auto/center :auto/even :auto.laser/aud}`, so a vibe that doesn't allow the audience stops playing a cue on All, and the lint says "…reaches the audience through All (aud)…" (`vibes/library.clj:513-539`).

**First light (P2).** State: `:s1` off, no `:safety`; `:s2` off, `:safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}`.

| event | result |
|---|---|
| `{:event/type :projectors/set-enabled :projector-id :s2 :enabled? true}` | `:s2` on at once (streaming or not) |
| `{… :projector-id :s1 :enabled? true}` | nothing changes but `[:ui :dialogs :confirm]` (title "Turn on Stage Left?") and `[:projector-ui :active-projector] :s1` |
| its Allow `{:event/type :projectors/set-enabled :review-id 12 :confirmed? true}` | `:s1` `{:enabled? true :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []}}`, question closed, one undo step "Turn Projector On or Off" |
| `{… :projector-id :s1 :enabled? true :confirmed? true}` (no `:review-id`) | asks again |
| `{:event/type :projectors/enable-all-by-ip :address "10.0.0.5"}` with `:s1` and `:s2` on that host | one question, "Turn on 2 outputs of 10.0.0.5?", naming Stage Left only; its Allow turns both on |
| `{:event/type :projectors/set-enabled :projector-id :s1 :enabled? false}` | off at once; never asks |
| `{:event/type :projectors/accept-whole-range :projector-id :s1}` | `:s1 :safety` the whole range; again: the identical state |

`rig-file/set-up?` (P2): every laser off and `[:rig :order]` empty → false (the set-up question); a laser on → true; every laser off and `[:rig :order] [:a :d]` → true (new).

**`light-changes` (P3)**, streaming on unless said:

| step undone or redone | `light-changes` | asks? |
|---|---|---|
| Undo "Turn Projector On or Off" that had turned `:s2` off | `{:starting [:s2]}` | yes |
| the same with Stream off | all empty | no; the line "Undo: Stage Left is on." |
| Undo "Change Tags" that had ticked Scans the audience on `:aud` | `{:unmarked [:aud]}` | yes, streaming or not |
| Undo "Exclude From All" on `:aud` | `{:rejoined [:aud]}` | yes |
| Undo "Remove Projector" of `:s2`, which was on | `{:starting [:s2]}` | yes |
| Redo "Set Up Rig From Show" (lasers come in off, P2) | all empty | no |
| Undo "Add Projector" of an audience laser | all empty (it is gone, so it emits nothing) | no |
| Copy `:s2`'s zone to `:aud` (off, a smaller zone) | `{:audience-growing [:aud]}` | yes |

**The check (P4).** Row kinds, in this order:

| `:kind` | level | text (§Screens) | actions |
|---|---|---|---|
| `:audience-in-all` | warning | "Truss 2 scans the audience and is in All: every cue on All, Left, Right, Odd and Even reaches it." | Exclude from All |
| `:zone-unreadable` | warning | "Stage Left's safety zone can't be read, so it stays dark." | Set its zone |
| `:zone-never-set` | warning when on, info when off | "Stage Left's safety zone was never set: it can draw anywhere it can reach." | Set its zone · Keep the whole range |
| `:audience-whole-range` | warning | "Truss 2 scans the audience and its safety zone is the whole range." | Set its zone |
| `:test-pattern` | warning | "Truss 1 is showing the test pattern." | Hide it |
| `:audience-not-looked-at` | info | "Truss 2 scans the audience and nobody has looked at its zone since the app started." | Go there |
| `:audience-split` | info | "Truss 2 is set to Scans the audience but isn't in Crowd Scanning: cues sent to Crowd Scanning skip it." (or "…is in Crowd Scanning but isn't set to Scans the audience.") | Put it in · Set it |
| `:graphics-split` | info | "Stage Left is marked Graphics but isn't in the Graphics group: cues sent to Graphics skip it." | Put it in |

```clojure
{:id [:rig :audience-in-all :p5] :kind :audience-in-all :level :warning :projector-id :p5
 :text "Truss 2 scans the audience and is in All: every cue on All, Left, Right, Odd and Even reaches it."
 :go {:event/type :ui/reveal-projector :projector-id :p5}
 :actions [{:label "Exclude from All" :event {:event/type :projectors/set-exclude-from-all :projector-id :p5 :exclude? true}}]}
```

**The switch (P5).** `set-tag :crowd-scanning` and a click on the Crowd Scanning row, from each state (`T` the tag, `G` the group):

| before | box ticked? | row ticked? | box set on | box set off | row click |
|---|---|---|---|---|---|
| neither | no | no | T G | nothing | T G |
| T only (saved before P5, or hand-edited) | yes | no | T G | neither | T G |
| G only (hand-edited) | yes | yes | T G | neither | neither |
| T G | yes | yes | nothing | neither | neither |

The row shows membership and the box shows either key, so the box is ticked whenever the row is: a click never takes protection off a laser whose two switches didn't both show it on.

**Invariants** (each a test in §8):
1. Nothing writes `:enabled? true` on a laser that was off but an explicit On whose zone is set, or the Allow of the question that named it.
2. A question changes nothing but `[:ui]`, the selection and the safety versions' serial; an Allow applies only while what it asked about is unchanged (`review-answer` not stale, same `light-changes`, same never-set ids); `:confirmed? true` alone is no permission.
3. Turning off, narrowing a zone, ticking Scans the audience and excluding from All never ask (D-28's other half).
4. `(:growing (light-changes b a))` = `(growing b a)`; `light-changes` of identical states is all empty.
5. `audience-groups` after P1 ⊇ before, for any state; `rig/ref-entries` is unchanged by P1–P4.
6. After P5, every writer leaves an output with `T` and `G` both set or both unset. An output a file holds split stays split until a writer touches it, and counts as the audience meanwhile (P1).
7. No load changes `:tags`, `:zone-groups` or a group definition: a rig file opens as saved (`audience-rig-test/rig-file-round-trip-test`), and `rig/ref-entries` is the pin's in every phase.
8. `rig-check/problems` is pure, ordered warning → info, then rig order, and every action is an event this app routes.

## 8. Tests (named test vars + fixtures)

Each phase runs its own namespaces and the smallest UI namespaces it touches (`targeted-ui-testing` skill); the integrator runs the full suites once. `:enabled?` fixtures that tick On a laser with no `:safety` now meet the question (P2): each test below that does so either answers it with `#confirm-ok` or gives its laser a zone, as named.

**The pin, first** (P1's first commit, green on P1's base; `01-contract.md` §4): `laser-show.state.audience-rig-test` (**NEW**), fixtures `test/laser_show/state/audience_rig.edn` and the golden `audience_rig_golden.edn` (written once by `record-golden!` at the base, never by a later phase):
- `routing-is-kept-test`: `rig/ref-entries` of the fixture rig after `rig-file/apply-rig-document`, and after Set up rig and Import from the fixture show (each laser brought in given back the show's On first), equal the golden's.
- `audience-only-grows-test`: the golden's `:audience` (today's `library/audience-groups`) is a subset of the groups now.
- `rig-file-round-trip-test`: the rig paths of `rig-document` for the loaded rig equal the file's, in every phase.

**P1**
- `laser-show.routing.rig-test/audience-reads-either-key-test` (§7's table).
- `laser-show.vibes.library-test/group-only-laser-is-an-audience-laser-test`: the `:p1`/`:aud` rig; the All cue is `:crowd` in `unplayable` and left out of `playable-cells`; the lint warns and names "aud"; a virtual projector only in Crowd Scanning counts too.
- `laser-show.ui-test.rig-strip-test/group-only-audience-laser-gets-the-offer-test` (`with-lasers!`): tick `b`'s Crowd Scanning cell (`#rig-cell-crowd-b`), select `b`; `#projector-audience-by-group` and `#projector-audience-in-all` show; `#projector-audience-exclude-button` excludes it.
- `laser-show.ui-test.safety-editor-test/copy-menu-marks-audience-lasers-test`.
- Stay green: `rig-strip-test/audience-tag-offers-exclude-from-all-test`, `library-test`, `vibes.engine-test`, `engine-fuzz-test/engine-invariants-hold-for-random-events-test` (then `VIBE_FUZZ_SEEDS=200` once before merging).

**P2**
- Changed (decision 4): `laser-show.events.projector-handlers-test/handle-projectors-add-manual-with-valid-host-test` (`:265-278`) expects `:enabled? false`.
- Changed (decision 6): `laser-show.state.rig-file-test/set-up-keeps-rig-ids-and-addresses-test` (`:255-292`): `:enabled? false` at `:265`, `["SR Beam" false "10.0.0.9"]` at `:271`, and `:281` compares the show's laser with `:enabled? false`.
- **NEW** `projector-handlers-test/first-on-of-a-never-set-laser-asks-test` (§7's P2 rows), `first-on-allow-applies-only-to-what-it-asked-test` (a zone drawn while it asks: stale, nothing; the laser removed: nothing; `:confirmed?` alone asks), `turning-every-output-on-asks-once-test`, `accept-whole-range-test`, `update-settings-never-turns-a-laser-on-test`, `copy-from-a-never-set-zone-is-refused-test`.
- **NEW** `rig-file-test/import-and-set-up-bring-new-lasers-off-test` (and a laser already here keeps its On), `set-up-counts-a-stored-order-test`; `laser-show.events.rig-handlers-test/import-says-what-came-in-off-test`.
- **NEW** `laser-show.ui-test.rig-strip-test/first-on-asks-and-keeps-the-whole-range-test`: a scanned card's On opens `#confirm-title` "Turn on Laser …?"; `#confirm-cancel` leaves it off and selected; `#confirm-ok` turns it on and `#safety-never-set` goes. **NEW** `laser-show.ui-test.setup-dialogs-test/add-manual-adds-it-off-test`.
- Answer the question now: `rig-strip-test/card-on-box-enables-the-output-test` (`:111-125`), `no-output-device-gets-a-card-test` (`:127-133`), `card-menu-turns-on-every-output-test` (`:361-376`); `setup-dialogs-test` (`:253-257`, `:283-286`); `discovery-drivers-test` (`:142`, `:182`, `:233`).
- Give their lasers a zone (no behaviour of theirs changes): `laser-show.backend.output-runtime-walk-test/output-runtime-walk-test` (the `projectors` fixture, `:171-174`; default seeds); `laser-show.state.history-walk-test/undo-and-redo-round-trip-for-random-edits-test` stays as it is (a question is UI state; run `UNDO_FUZZ_SEEDS=200` once).

**P3**
- **NEW** `laser-show.events.safety-guard-test/light-changes-test` (§7's P3 rows, and invariant 4), `light-text-test`.
- **NEW** `laser-show.events.history-handlers-test/undo-that-turns-a-live-laser-on-asks-test`, `undo-that-unmarks-an-audience-laser-asks-test`, `redo-of-a-set-up-asks-nothing-test`, `undo-off-the-air-says-what-it-did-test`; unchanged: `undo-that-grows-a-live-zone-asks-test` (`:824`), `undo-allow-gives-only-what-it-asked-test` (`:848`).
- **NEW** `projector-handlers-test/copy-onto-an-audience-laser-asks-off-the-air-test`, `remove-leaves-pins-by-default-test`; `laser-show.events.zone-groups-handlers-test/keep-is-offered-for-a-laser-only-test`.
- Unchanged: `rig-handlers-test/set-up-asks-before-widening-a-live-laser-test`, `set-up-allows-only-the-zones-it-asked-about-test`; `laser-show.ui-test.safety-editor-test/growing-while-streaming-asks-test`.

**P4**
- **NEW** `laser-show.routing.rig-check-test/problems-test` (one fixture per kind of §7's table, and none for a rig with zones set and its audience laser out of All), `problems-are-ordered-test`, `every-fix-is-a-routed-event-test`.
- **NEW** `laser-show.subs-test/rig-cards-carry-audience-and-zone-test`, `rig-problems-reruns-only-for-its-inputs-test`.
- **NEW** `laser-show.ui-test.rig-card-test/badges-say-audience-and-zone-test`, `thumbnail-outlines-blocked-areas-test`; `laser-show.ui-test.rig-strip-test/check-rig-lists-and-fixes-test` (open `#rig-check-button`, click a row's Exclude from All, the row goes, the count drops).
- A frame contact sheet isn't needed: nothing in `animation/`, `routing/` composition or the frame path changes.
- Stay green: `laser-show.ui-test.projectors-layout-test/setting-up-a-laser-needs-no-scrolling-test` and `a-card-that-grows-is-never-cut-test` (both `^:os-specific`): the badge row adds one line to a card, and the check panel sits above the cards only while open.

**P5** (the pin above stays green, unchanged)
- **NEW** `projector-handlers-test/box-and-row-are-one-switch-test` (§7's switch table), `adopt-group-adds-the-tag-test`; `zone-groups-handlers-test/crowd-scanning-cannot-be-deleted-test`.
- **NEW** property: `laser-show.state.history-walk-test` asserts invariant 6 after every step (its existing set-tag, toggle-zone-group and vp-toggle-zone-group steps, `:148-159`).
- **NEW** UI: `laser-show.ui-test.zone-groups-tab-test/crowd-scanning-is-built-in-test`; `rig-strip-test/audience-tag-offers-exclude-from-all-test` (`:331-359`) changes its last step: Graphics puts `b` in the Graphics group too.
- Stay green: `persistent-test`, `routing.rig-shows-test` (its rig is built in the test, `laser-show.test-support.rig-shows/rig-state`, and no load changes it), `rig-file-test`, `rig-store-test`.

## Screens

**Inspector, CONFIGURE** (`views/tabs/projectors.clj:262-326`), after P5:

```
Identity: IP 10.0.0.12 · output 0 (the device sends no unit id, so …)
[x] Graphics   [x] Scans the audience
⚠ This laser is in All, so that's every cue that plays on All.  [Exclude from All]
[ ] Exclude from All
```
- Graphics tooltip: "Cues sent to the Graphics group play on this laser. The same box as its Graphics row under the cards."
- Scans the audience tooltip: "Puts it in Crowd Scanning. Vibes treat every cue that can reach it as an audience cue, and only play it when the vibe allows the audience."
- P1 only, under the boxes while the laser is in Crowd Scanning without the box: "In Crowd Scanning, so vibes treat it as scanning the audience." P1's Graphics tooltip: "Only a label: cues sent to the Graphics group reach the lasers ticked in its row under the cards."

**SAFETY ZONE, never set** (P2, `safety_editor.clj:299-305`): under the title, in amber, "Never set: it can draw anywhere it can reach." and a button **Keep the whole range**; Copy to… and Mirror to… greyed, tooltip "Set this laser's zone first".

**The first-On question** (P2; `mockups/p2-first-light.png`): title "Turn on Stage Left?"; message "Its safety zone was never set, so it can draw anywhere it can reach. Turning it on keeps the whole range as its zone. To draw a smaller one first, choose Cancel and use SAFETY ZONE."; buttons **Cancel** · **Turn on**. For several: "Turn on 2 outputs of 10.0.0.5?" and "Head 1 has no safety zone yet, so it can draw anywhere it can reach. Turning it on keeps the whole range as its zone."

**Add Projector** (P2): "Choose the output type and enter its connection details. It's added off: turn it on from its card."

**Set up rig** (P2), after "Their order, groups, safety zones and calibration become your rig.": "They come in off. Turn each on from its card once its safety zone is right for this room." Import's tooltip: "They come in off, with friday.zip's safety zones and calibration." Its notice: "Imported Laser L and Laser R from friday.zip, off."

**The Undo question** (P3): title "Undo Turn Projector On or Off?"; message from these sentences, in this order: "Stage Left turns on, and Stream is on." · today's "Undo gives Truss 1 a larger area while it is on." · "Truss 2 no longer scans the audience, so vibes may send it All, Left, Right, Odd and Even cues." · "Truss 2, which scans the audience, goes back in All." · "Truss 2, which scans the audience, gets a larger area."; buttons **Cancel** · **Undo** (or **Redo**). Off the air, the line after it: "Undo: Stage Left is on." / "Redo: Stage Left and Truss 1 are off."

**Copy to…** (P1, P3): an audience laser's item reads "Truss 2 · audience"; its question: "Allow light in a larger area on Truss 2?" with "Truss 2 scans the audience. Light can reach places it couldn't before."

**Remove** (P3): "Its safety zone, blocked areas and calibration go too; Undo brings them back. If it's still on the network, the next scan finds it again, turned off." · Replace references with: **Leave them pinned (they draw nowhere)** ▾. Its notice: "Removed Truss 2 · 3 cues stay pinned to it: they draw nowhere".

**The rig header and a card** (P4; `mockups/p4-check-rig.png` shows them with the check open and P5's inspector):

```
[Scan] [Add Manual...] [Check rig (3)]  4 outputs · 4 on            Middle laser: …
┌ 1 Stage Left ─── On ┐ ┌ 2 Stage Right ── On ┐ ┌ – Truss 2 ────── On ┐
│ 10.0.0.11           │ │ 10.0.0.12           │ │ 10.0.0.14           │
│ ● Streaming · 60 fps│ │ ● Streaming · 60 fps│ │ ● Streaming · 60 fps│
│ [Zone: never set]   │ │ [Zone · 2 blocked]  │ │ [Audience][Not in All]│
│ ▣ thumbnail  12%    │ │ ▣ thumbnail  12%    │ │ [Zone set] ▣  9%    │
```
Badges, one row under the status: **Audience** (hatched orange; tooltip "Scans the audience: vibes keep every cue that reaches it out of their picks unless the vibe allows the audience."); **Zone: never set** (amber), **Zone: can't be read** (red), **Zone: whole range** (amber on an audience laser, grey otherwise), **Zone set** or **Zone · 2 blocked** (grey); **Not in All** (grey; the "–" stays). The card's status word stays honest-status's.

**The check** (P4), opened by **Check rig (n)** (n counts every row; no number when there are none; tooltip "What to fix before the show: audience lasers, safety zones, test patterns"), above the cards: the title "RIG CHECK · 3 things to look at", one line per §7 row with its buttons after it, warning lines amber, and **Close**. With nothing to fix: "Nothing to fix: every laser has a safety zone, and no audience laser is in All."

**Zone Groups, Crowd Scanning** (P5): kind "built in"; the sentence "Every laser set to Scans the audience: Truss 2. Vibes keep every cue that reaches one of them out of their picks unless the vibe allows the audience." in place of the stored description; in place of Delete…: "Built in: can't be deleted. Tick a laser here, or Scans the audience on its card." (Edit… stays, for the name and colour.)

## 9. Out of scope / alternatives considered

- **The tag's own automatic group** (`:auto/audience`, as Z2 turned Left, Right and Center into automatic groups): one key, a cleaner model. With no old files, no saved show needs its `:crowd` cues rewritten, but every reader of `:crowd` and its pickers change, and Crowd Scanning could no longer be renamed. Not chosen: decision 1's B is the same one key with less change.
- **The group as the switch, the tag gone:** turned down on 2026-12-03 because old tag-only lasers would have to join the group on load or lose their protection. With no old files that reason is gone: it is decision 1's B (2026-12-11).
- **Hold a never-set laser dark in the safety stage** (decision 5 b): the strongest guarantee, but it moves light-holding into `projector-frame`, needs `Safety-reviewed:`, and darkens every laser with no zone that is on, at once. Offered as decision 5's otherwise.
- **Ask at Stream instead of at On:** one question a session for every never-set laser that's on. Fewer questions, but Stream is dark-means-dark's and honest-status's to change, and it misses lasers turned on while streaming, Undo and Import. Not chosen; `rig/zone-set?` is there if the owner wants it later.
- **Undo restores Off** (decision 7's otherwise): no question, but the undo and redo stacks then hold states the screen never showed.
- **Replace or refactor (rule 12): refactor in place.** The seams are narrow and listed (§1.2, §4): `set-tag`, `toggle-zone-group`, `bring-lasers`, `ask-first-if-it-grows`, `ask-if-it-grows`, `copy-safety`. No reader of `:tags` or `:zone-groups` is replaced (with decision 1 A), and `persistent-test` and `rig-shows-test` stay green. `rig-check` is new code with nothing to replace.

## 10. Lanes and merge order

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| A: audience | `p1`, then `p5` | `vibes/library.clj`, `routing/rig.clj` (`audience?`, `tag-groups`), `zone_groups.clj`, `views/tabs/zones.clj`, the inspector's tag boxes | library, rig, zone groups, the pin | P1 first; P5 last |
| B: first light | `p2`, then `p3` | `projector.clj` (On paths, copy, remove), `rig_file.clj` (`bring-lasers`, `set-up?`), `rig.clj` handlers, `history.clj`, `safety_guard.clj` (`light-changes`), the dialogs' words | projector, rig file, rig and history handlers, rig strip and setup dialog UI | P1 |
| C: check | `p4` | NEW `routing/rig_check.clj`, `subs.clj` (`rig-cards`, `rig-problems`), `rig_strip.clj`, `preview.clj` (thumbnail), `domains.clj` rig-ui, CSS | rig-check, subs, rig card and rig strip UI | P2 (it reads `zone-set?` and `audience?`) |

`views/components/safety_editor.clj` and `views/dialogs/rig_report.clj` are touched by P1 and P2: P1 merges first. `projector.clj`'s `toggle-calibration` and `identify` are lane C's two lines. One owner merges, then runs the full unit and UI suites once on the merged tree.

## Later work (not in this plan)

- A saved "checked at this venue" and "copied, not checked" (needs/08 R-12, R-24; Q-R8): Tier 2 on `rig.edn`.
- E3's 10 % cap until an audience laser is checked, and N-10's audience brightness cap (05 Q3): safety-stage changes.
- **Hand over** (the check, test patterns off, a rig lock: R-25, RS-9).
- A projector with no `:enabled?` counts as On (`routing/rig.clj:41-44`, `backend/output_runtime.clj:65`): every writer sets it today; making absent mean Off is a later tightening of hand-edited files.
- Tags of your own and their automatic groups (R-7's "+ tag").
