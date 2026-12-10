# Audit: 04-phase-p4-gdtf.md

**Status:** Review (done 2026-12-09)   **Read at:** protocols/plan 87fa771b (code at e8e8c886)

Plan file edited in place: `plans/2026-12-09-protocols/04-phase-p4-gdtf.md` (rewritten to the planning-guide template; ids Q-PR-2 kept in the overview, new ids Q-PR-4-a…c).

## Findings (most severe first)

1. **blocker: the BLACKOUT rule for DMX fixtures could let light out.** Draft §7, line 54-55: channels whose attribute is `Dimmer` or `Shutter1` are "forced to 0 on BLACKOUT". A GDTF shutter's states are channel sets (spec Table 61, e.g. `closed`/`open` in Listing 1), and on many fixtures 0 on the shutter channel is open. DMX fixtures, DMX lasers above all, never pass `guard-safety` (`backend/multi_engine.clj:119-130`), so BLACKOUT is the only control the app has over them. This is tier-2 safety work and ask-first ("anything that lets light reach somewhere new"). *Fix:* each patch entry gets a confirmed dark state (`{offset value}`), proposed from the profile and confirmed by the user; a fixture with a `Laser` geometry can't be patched without one. This is now owner question **Q-PR-4-b**, with a `Safety-reviewed:` trailer on its step. *Read + Web* (https://github.com/mvrdevelopment/spec/blob/main/gdtf-spec.md, Tables 58-61).
2. **blocker: the storage design didn't work with the rig file.** Draft §5 put `[:gdtf :profiles]` in the "Rig (`rig_file.clj:28`) & show zip (`gdtf/<sha>.gdtf`)". The rig file is EDN (`rig.edn`), and binary members exist only in show zips (`state/persistent.clj:11-12,570`). Adding any rig path also means changing `rig-paths` (`state/rig_file.clj:24-28`), the `:hardware` mapping (`persistent.clj:80-84`), `history.clj:72-73` `document-roots` and `:181-188` `rig-content-changed?`, and `persistent_test.clj:633`. Without those it is never saved, undone or autosaved, so "Saved, undoable" was false. *Fix:* keep the parsed profile EDN at `[:dmx :profiles <sha>]` (the ★ in **Q-PR-4-a**), with no binary store and no `gdtf_store`/`!cache`, and list every file the new rig path touches. *Read.*
3. **should-fix: GDTF facts were wrong.**
   - The XML example put `Default` on `<DMXChannel>` next to `InitialFunction`. GDTF 1.1 moved `Default` to `ChannelFunction` (spec "Version 1.1" notes) and added `InitialFunction`. A 1.0 file still has `Default` on the channel, so the parser needs a named fallback.
   - There is no `DMXTo` attribute. A function ends at the next `DMXFrom` - 1 (Table 60).
   - `DMXValue` has byte mirroring (`255/1` → 65535 at 16-bit) and byte shifting (`255/1s` → 65280) (Table 1). These are now data examples.
   - `Offset="None"` (a virtual channel), `DMXBreak` 2+ and `"Overwrite"` weren't handled. They are now examples, kept out of scope for patching.
   - `ColorRGB_R/G/B` and `PatternSelect` aren't Annex B attributes. The right ones are `ColorAdd_R/G/B`, with `ColorRGB_Red` as the indirect form.
   - The export file name didn't follow `<Manufacturer>@<FixtureType>@<Comment>`.
   
   *Web* (same spec).
4. **should-fix: wrong standard and desk claims.**
   - ANSI E1.73 (named in this audit's focus) is ESTA's "Uniform Device Representation", not GDTF (https://tsp.esta.org/new/news/news_details.php?newsID=726). GDTF is DIN SPEC 15800: 2020-07 is v1.1 and 2022-02 is v1.2 (https://www.gdtf.eu/gdtf/changes/version-1.1/).
   - Hog was given as importing GDTF without a source. I found sources for grandMA3 and MagicQ 1.9.7.1+ and kept those; the rest are marked *unverified*.
   
   *Web.*
5. **should-fix: nothing outside the app checked the export.** The draft's only check was a round trip through our own parser. *Fix:* validate against the GDTF 1.2 XSD in mvrdevelopment/tools, vendored as an outside oracle. That repo declares no licence (GitHub API), so this is owner question **Q-PR-4-c**. Add tests for the rules the XSD's header says it skips. *Web.*
6. **should-fix: the XML hardening was a second copy.** The draft proposed `DocumentBuilderFactory` plus `FEATURE_SECURE_PROCESSING`. The repo already has hardened StAX in `rekordbox/xml.clj:104-107`, with a DOCTYPE refusal at `:124-127` and finite number reads at `:39-48`. *Fix:* move them to a NEW `common/xml.clj` and use it from both readers. *Read.*
7. **should-fix: the 32 MiB zip limit was the wrong bound.** Real `.gdtf` files carry glb/3ds models and can be large (*unverified*). *Fix:* read only `description.xml`, through `serialization/member-bytes` (`state/serialization.clj:148-165`), with a member limit. *Read.*
8. **should-fix: events, routing and the show lock were missing.**
   - `:gdtf/*` events have no route: handlers route by keyword namespace (`events/handlers.clj:85`). Renamed them `:dmx/gdtf-*`, handled in P3's `dmx` handler.
   - The draft named only `:gdtf/read` and `:gdtf/write`. Added the full chooser → future effect → result-event flow, copied from ILDA (`events/core.clj:642,679-684,970`).
   - The new rig edits are added to `show_lock/blocked-events` (`events/show_lock.clj:34-69`).
   
   *Read.*
9. **should-fix: the plan's shape.**
   - It had no tier-2 question, no owner decisions, no steps, no exit criteria and no manual checks. The grandMA3 onPC / MagicQ import check and the per-model dark-state check are now listed.
   - Namespaces were named with underscores (`laser-show.dmx.gdtf_export`, `views.dialogs.dmx_patch_dialog`). Fixed to kebab case.
   - The dialog had no `:id`s and no TestFX test.
   - No bad-number fixture was added to `open-sweep-test`.
   
   All fixed. *Read.*
10. **nit: the MVR reason was wrong.** The draft said MVR would need "a 3D mesh renderer". MVR (DIN SPEC 15801:2023-12) is a zip of `GeneralSceneDescription.xml` and `.gdtf` files, so importing a patch needs no rendering. The reason is corrected and MVR is kept out of scope as a follow-up. *Web* (https://github.com/mvrdevelopment/spec/).
11. **nit:** the draft's "Default `32768/2`" example combined 0-based offsets with the `InitialFunction` name `Head_Pan.Pan.Pan`. The default function name is `<attribute> <index>` (`Pan 1`; XSD header, Listing 1). Fixed. *Web.*

## Grounded claims kept
`rig_file.clj:24-28`, `ilda_files.clj:45-96`, `ilda_store.clj:29`, `events/core.clj:639,642,679,945-975`, `events/handlers.clj:85`, `cue_timing.clj:45,55`, `serialization.clj:148`, `history.clj:72-73,181-188`, `domains.clj:168`, `show_lock.clj:34-69`, `rekordbox/xml.clj:39-48,104-127`, `rig_file_test.clj:38,54`, `show_lock_test.clj:303`, `rekordbox_import_test.clj:44`: all checked at e8e8c886. *Read.*

## Cross-file changes (for the integrator / other owners)
- **00-overview.md:**
  - "P4" bullet and §4 index: rename `dmx/gdtf_export.clj` → `laser-show.dmx.gdtf-export`, drop `state/gdtf_store.clj`, add `dmx/gdtf_files.clj` and `common/xml.clj`, and rename `views/dialogs/dmx_patch_dialog.clj` → `views/dialogs/dmx_patch.clj`.
  - §5: the row `[:dmx :patch] / [:gdtf :profiles]` → `[:dmx :patch]`, `[:dmx :profiles]`.
  - §6: `:gdtf/import`/`:gdtf/read`/... → `:dmx/gdtf-import`, `:dmx/read-gdtf`, `:dmx/write-gdtf`.
  - §10 lane `p4-gdtf` owns the new file list.
  - Q-PR-2 should say "DIN SPEC 15800:2022-02 (GDTF 1.2)" and not mention ANSI E1.73.
  - Q-PR-7 should name outgoing DMX fixtures too: they bypass `guard-safety`, and BLACKOUT means each fixture's confirmed dark state (Q-PR-4-b).
- **03-phase-p3-dmx-artnet-sacn.md:**
  - `[:dmx :patch]` needs the rig-path, persistent-mapping, history and autosave edits listed in finding 2, plus a `dmx` defstate.
  - The patch entry gains `:profile-id :mode :dark :dark-confirmed?`.
  - P3's "`:safety-blank? true` → 0" rule for fixture output should become "send the fixture's `:dark` values" (Q-PR-4-b).
  - `dmx/personality.clj` should expose its channel table as data, so P4's export and the decoder read one copy.
  - P3 §5 puts `[:config :dmx :in-personalities]` in "Document (`content.edn`)", but `[:config]` is saved in `project-metadata.edn` (`persistent.clj:75`).
- **01-phase-p1-midi-osc-ilda.md:** P1's `:ilda/write` and P4's `:dmx/write-gdtf` could share one bytes-to-file effect.

## New owner questions
- Q-PR-4-a: where an imported profile is kept (★ parsed EDN in the rig).
- Q-PR-4-b: what "dark" means for a patched DMX fixture, safety, ask first (★ a confirmed per-fixture dark state; laser profiles can't be patched without one).
- Q-PR-4-c: vendor the GDTF 1.2 XSD, which has no declared licence, as an outside oracle (★ yes).

## Remaining risks
- The export's attribute mapping (Pan/Tilt for X/Y, `Effects1` for cue slot) and the `Laser` geometry haven't been checked on a desk (*unverified*). This is a manual check.
- The profile EDN size for large fixtures, and the 8 MiB `description.xml` limit, are *unverified*.
- P4 can't start until P3's patch shape and personality table are fixed.

VERDICT: 04-phase-p4-gdtf.md needs-owner
