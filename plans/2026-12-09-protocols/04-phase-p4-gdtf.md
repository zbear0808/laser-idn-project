# Phase P4: GDTF (DIN SPEC 15800) fixture profiles

**Status:** Ready (owner answered all ★ 2026-12-12, with "abide strictly by the specifications" (§7.7); 2026-12-09, audited 2026-12-09; reconciled 2026-12-10, `audit/round-2-reconcile.md`)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn (the `dmx/` namespaces, P3b's personality table, P3c's `[:rig :dmx-fixtures]` and fixture output)   **Supersedes:** none   **Related findings:** none (no plan in `plans/` names GDTF or MVR at `e8e8c886`)

## Start here
Nothing is built. "GTDF" in the request is read as **GDTF, the General Device Type Format** (`Q-PR-2`, overview). GDTF is published by DIN as a free PAS: version 1.1 is DIN SPEC 15800:2020-07 and version 1.2 is DIN SPEC 15800:2022-02, the current one ([GDTF Hub, version 1.1](https://www.gdtf.eu/gdtf/changes/version-1.1/), [version 1.2](https://www.gdtf.eu/gdtf/changes/version-1.2/index.html)). The markdown text is at [mvrdevelopment/spec `gdtf-spec.md`](https://github.com/mvrdevelopment/spec/blob/main/gdtf-spec.md); every `§` below names a section or table of that text. GDTF is **not** an ANSI standard: ANSI/ESTA **E1.73** is a different project, "Uniform Device Representation" ([ESTA TSP, 2021-02-23](https://tsp.esta.org/new/news/news_details.php?newsID=726)). Don't cite E1.73 for GDTF.

The phase adds two things on top of P3:
- **Import:** read a `.gdtf` file's DMX modes into a profile, so P3c's outgoing DMX can patch a fixture by mode and attribute instead of by raw channel number.
- **Export:** write a `.gdtf` describing P3b's personality (`basic-v1`, `extended-v1`, `docs/DMX_PERSONALITY.md`), so a lighting desk patches the app in one step. Desks that import GDTF: grandMA3 ([MA help, Import GDTF](https://help.malighting.com/grandMA3/2.5/HTML/ft_import_gdtf.html)) and ChamSys MagicQ 1.9.7.1 and later ([GDTF Hub, 2025-07-22](https://www.gdtf.eu/blog/chamsys-magicq-gdtf-import-improved/)). Others are *unverified*.

This is a **tier-2** plan: it adds a saved key under the rig, `[:rig :dmx-profiles]` (saved files, tier 2.1), reads and writes an outside file format (tier 2.3), and decides what goes dark on BLACKOUT for DMX fixtures (safety, tier 2.5). The tier-2 question: *must files made before this change still work?* ★ No for saved shows and rig files (the owner's answer on 2026-11-25, 2026-12-03 and 2026-12-04); an old rig file has no `:dmx-profiles`, and `[:rig]`'s merge over its defaults gives `{}` (`state/persistent.clj:84`). No add-on or bridge reads these paths.

Next is the owner's answers to the overview's decision list (`00-overview.md` § Decisions: `Q-PR-2`, `Q-PR-0-b`, and this phase's `Q-PR-4-a`, `Q-PR-4-c`), then P3 landing, then step 1.

## Decisions for the owner

- **Q-PR-4-a: where an imported profile is kept.** When you import a fixture's `.gdtf`, the rig needs its modes and channels to drive the fixture; the file itself also holds 3D models and gobo images the app never uses (a single `.gdtf` can be tens of MB, *unverified*).
  - A ★ Keep only the parsed profile (modes, channels, functions, channel-set names) as EDN in the rig at `[:rig :dmx-profiles <id>]`, which `[:rig]` already saves, undoes and autosaves (`state/rig_file.clj:24-28`, `state/history.clj:181-188`). *Cost:* the original file isn't kept, so the app can't re-export it or show its thumbnail; the rig file grows by the profile's EDN (a few KB for a laser head, *unverified* for a 40-mode moving head). It rides in `rig.edn` and in the show zip's copy of the rig for free.
  - B Keep the `.gdtf` bytes too, content-addressed (`gdtf/<sha>.gdtf`) beside `rig.edn` and as show-zip members, like ILDA files (`state/ilda_files.clj:77-96`). *Cost:* a second binary store and its missing-file errors, for files the app only reads once.
  - *Blocks:* steps 2 and 4.
- **Q-PR-4-b:** merged into the overview's `Q-PR-0-b` (★ every patched fixture holds a confirmed dark state; a fixture whose profile has a `Laser` geometry gets its blanking channels only, and nothing but its dark state until confirmed). This phase builds the GDTF side of it: the proposal from the profile (§7, step 3), whose commit carries `Safety-reviewed:`.
- **Q-PR-4-c: what checks the exported file.** Our own parser reading our own export back proves little: both could share a mistake.
  - A ★ Commit the GDTF 1.2 XSD from [mvrdevelopment/tools `gdtf.xsd`](https://github.com/mvrdevelopment/tools/blob/main/gdtf.xsd), at a pinned commit, as an outside oracle in `test-resources/gdtf-reference/` (the `Oracle-change:` rules apply, AGENTS.md § Outside Oracles), and validate the export with the JDK's `javax.xml.validation`. *Cost:* the tools repo declares no licence (GitHub API, 2026-12-09), so this needs your OK to vendor it; the XSD can't check every rule (its header lists what it skips, e.g. unique DMXChannel names), so the test checks those itself.
  - B Round trip only, plus a manual import into grandMA3 onPC and MagicQ PC (free desk software, no hardware). *Cost:* a wrong export is found by a person, late.
  - *Blocks:* step 5's test.

The owner answers these in the overview's one list (`00-overview.md` § Decisions); this file keeps their context and costs.

## 1. Current behaviour (file:line at e8e8c886)
- No GDTF, MVR or DMX-patch code: `rg -i "gdtf|mvr" src test deps.edn` finds nothing. `deps.edn` has no XML library; the one XML reader is `rekordbox/xml.clj`, StAX from the JDK.
- The rig file holds four paths, `state/rig_file.clj:24-28` (`rig-paths`); `state/persistent.clj:54-92` (`persistent-state-mapping`) marks the same paths `:owner :rig`, and `test/laser_show/state/rig_file_test.clj:54` checks they agree; `test/laser_show/state/persistent_test.clj:633` keeps its own copy of the list.
- Undo covers a fixed set of document roots, `state/history.clj:72-73` (`document-roots`), and `history/rig-content-changed?` (`state/history.clj:181-188`) names the rig's roots. `[:rig]` is one of them and is loaded with `:merge-defaults? true` (`persistent.clj:84`), so a new key *under* `[:rig]` is saved, undone and autosaved with no change to these lists; only the `rig` defstate (`state/domains.clj:475-486`) names it. A new *root* would need all of them.
- XML hardening exists: `rekordbox/xml.clj:104-107` (`input-factory`) turns off DTDs and external entities, and `:124-127` refuses a document with a DOCTYPE (`{:reason :doctype}`). Number attributes are read with `parse-num` (`rekordbox/xml.clj:39-41`): trim, `parse-double`, `cue-timing/finite` (`animation/cue_timing.clj:45`). Both are private.
- Bounded zip reads exist: `state/serialization.clj:148-165` (`member-bytes`) reads named members, refusing one whose recorded size is over a limit before reading it, and checking size and CRC.
- File import runs as event → `:fx/show-file-chooser` (`events/core.clj:642`, `:open` or `:save` at `:639`) → a read effect on a future → a result event, as ILDA does: `events/handlers/ilda.clj:14-28`, effect `events/core.clj:679-684`, registered at `events/core.clj:970`. Events route by their keyword's namespace in `events/handlers.clj` (`"ilda"` at `:85`).
- The show lock refuses rig edits by event key, `events/show_lock.clj:34-69` (`blocked-events`).

## 2. Root cause
P3's fixture output addresses a fixture by start address and channel offset only, so the user types in the manufacturer's DMX chart by hand and nothing tells the app which channel blanks the fixture. In the other direction a desk can't patch this app until someone builds its personality by hand on the desk.

## 3. Reuse / extend
| Existing thing (file:line) | How it's reused |
|---|---|
| `rekordbox/xml.clj:104-107` `input-factory`, `:124-127` DOCTYPE refusal, `:39-48` `parse-num`/`parse-int` | Moved to a shared **NEW** `laser-show.common.xml` (public `input-factory`, `refuse-doctype`, `finite-attr`, `int-attr`) and required from both readers, instead of copying them (step 1). |
| `state/serialization.clj:148` `member-bytes` | Reads `description.xml` alone from the `.gdtf` zip, bounded (`max-description-bytes`, 8 MiB, *unverified* as enough for the largest Share file); models and wheels are never read. |
| `animation/cue_timing.clj:45` `finite`, `:55` `finite-in` | Every Float attribute (`PhysicalFrom`, `PhysicalTo`) goes through `finite-attr`; a bad one is the spec's default (§ Table 60: 0 and 1). |
| `animation/ilda_store.clj:29` `sha-256` | The profile id: SHA-256 of the `description.xml` bytes, so importing the same file twice is one profile. |
| `events/core.clj:642` `:fx/show-file-chooser`, `:679` `effect-ilda-read` | The import and export flows copy this shape: chooser → effect on a future → result event. |
| `events/helpers.clj:57` `show-notice` | Import and export errors and the warnings below. |
| P3: `dmx/personality.clj` (P3b's channel table), `dmx/fixtures.clj` (P3c), `[:rig :dmx-fixtures]`, `views/components/dmx_settings.clj` | Export reads the same channel table the decoder reads; fixture output reads a patched fixture's profile mode and dark state. |

## 4. Changes per namespace
- `laser-show.common.xml` (**NEW**, `common/xml.clj`): `input-factory`, `refuse-doctype`, `finite-attr [s default]`, `int-attr [s default]`, moved from `rekordbox/xml.clj`. Justified by two readers (rule 3).
- `laser-show.rekordbox.xml` (existing, `rekordbox/xml.clj:39-48,104-127`): requires `common.xml` instead of its private copies. No behaviour change; `rekordbox` tests stay green.
- `laser-show.dmx.gdtf` (**NEW**, `dmx/gdtf.clj`, pure, requires no device namespace or `state.core`):
  - `parse-description [^bytes xml]` → profile EDN (§7) or throws `ex-info` with `:reason` (`:doctype`, `:not-gdtf`, `:version`, `:no-modes`, `:bad-offset`).
  - `dmx-value [s resolution]` → integer at the channel's resolution (§ Table 1 `DMXValue`: `n` byte mirroring, `ns` byte shifting).
  - `footprint [mode]`, `dark-state-proposal [mode]` (Q-PR-0-b ★).
  - Reads `DataVersion` 1.0 to 1.2 (`Offset` replaced `Coarse`/`Fine` in 1.0; `Default` moved from `DMXChannel` to `ChannelFunction` in 1.1, § Version 1.1). A higher minor version is read with a warning; 0.x and 2.x are refused.
- `laser-show.state.gdtf-files` (**NEW**, `state/gdtf_files.clj`, I/O, beside `state/ilda_files.clj`: P3 makes `dmx/` a pure dir, Q-PR-3-a): `read-file [path]` → `{:profile …}` or `{:error text}` (zip open, `member-bytes`, `parse-description`), as `ilda-files/read-file` does (`state/ilda_files.clj:45-59`).
- `laser-show.dmx.gdtf-export` (**NEW**, `dmx/gdtf_export.clj`, pure): `description [personality-table]` → XML string; `archive-bytes [personality-table]` → zip bytes with fixed entry times, so the same table gives the same bytes. File name `LaserShow@<FixtureTypeName>@<version>.gdtf`, the spec's `<Manufacturer>@<FixtureType>@<Comment>` (§ File Format Definition). A constant `FixtureTypeID` GUID, so a desk sees a re-export as the same type, with a `Revision` per personality version.
- `laser-show.events.handlers.dmx` (P3's, extended): the `:dmx/gdtf-*` events in §6. Using the `dmx` namespace keeps one route in `events/handlers.clj`.
- `laser-show.events.core` (existing, effects map `events/core.clj:939-981`): **NEW** effects `:dmx/read-gdtf` and `:dmx/write-gdtf`, both on a future, both dispatching `:on-result`.
- `laser-show.events.show-lock` (existing, `events/show_lock.clj:34`): add the import, patch and dark-state events to `blocked-events` (tightening).
- `laser-show.state.domains` (existing): the `rig` defstate (`state/domains.clj:475-486`) gains `:dmx-profiles {}` beside P3c's `:dmx-fixtures`; `[:ui :dialogs :dmx-patch]` (`state/domains.clj:168`) for the dialog. No change to `rig-paths`, the persistent mapping or `document-roots`: `[:rig]` carries both.
- `laser-show.views.dialogs.dmx-patch` (**NEW**, `views/dialogs/dmx_patch.clj`): pick a profile and mode, a universe and start address (1..512, a collision warning against the rest of the patch), confirm the dark state; "Import GDTF…" and "Export this app's GDTF…" buttons. Stable `:id`s: `:dmx-patch/import`, `:dmx-patch/profile`, `:dmx-patch/mode`, `:dmx-patch/universe`, `:dmx-patch/address`, `:dmx-patch/dark-state`, `:dmx-patch/confirm-dark`, `:dmx-patch/export`.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:rig :dmx-profiles <sha>]` profile EDN (§7) | Rig (`[:rig]` in `rig.edn`, and the show zip's `hardware.edn` copy) | `:dmx/gdtf-imported` in `events/handlers/dmx.clj` | Undoable; never makes the show unsaved (rig autosaves, `history.clj:181-188`) |
| `[:rig :dmx-fixtures <fixture-id>]` `{:name :profile-id <sha> :mode "Extended" :protocol :sacn :universe 1 :address 101 :laser? true :dark {2 32} :dark-confirmed? true}` | Rig (P3c's path, with its `:dark` and `:dark-confirmed?`; P4 adds `:profile-id` and `:mode`, and the channels come from the profile's mode instead of P3c's raw `:channels`) | `:dmx/patch-fixture`, `:dmx/confirm-dark` | Undoable, rig autosave |
| `[:ui :dialogs :dmx-patch]` `{:open? :fixture-id :profile-id :mode :error}` | UI state, session | `events/handlers/dmx.clj` | No |

No runtime atom: the draft's `gdtf-store/!cache` goes with Q-PR-4-a A. Profiles are app state, read by fixture output through `state/get-raw-state`.

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from | Pure? |
|---|---|---|---|
| `:dmx/gdtf-import` → `:fx/show-file-chooser` (`:open`, `*.gdtf`) | NEW event, existing effect (`events/core.clj:642`) | `:dmx-patch/import` button | Pure |
| `:dmx/gdtf-chosen {:file-path}` → `:dmx/read-gdtf {:path :on-result}` | NEW event, NEW effect | the chooser's `:on-result` | Pure; effect on a future |
| `:dmx/gdtf-imported {:profile}` or `{:error}` | NEW | `:dmx/read-gdtf`'s result | Pure: `assoc-in [:rig :dmx-profiles sha]`, or a notice |
| `:dmx/patch-fixture`, `:dmx/unpatch-fixture` | NEW in P3; P4 adds `:profile-id`/`:mode` | `views/dialogs/dmx_patch.clj` | Pure, undoable |
| `:dmx/confirm-dark {:fixture-id :dark}` | NEW | `:dmx-patch/confirm-dark` | Pure, undoable |
| `:dmx/gdtf-export` → `:fx/show-file-chooser` (`:save`, `:initial-file-name`) | NEW event, existing effect | `:dmx-patch/export`, `views/components/dmx_settings.clj` (P3) | Pure |
| `:dmx/gdtf-export-chosen {:file-path}` → `:dmx/write-gdtf {:path :on-result}` | NEW event, NEW effect | the chooser's `:on-result` | Pure; the effect builds `archive-bytes` and writes on a future |
| `:dmx/gdtf-exported {:path}` or `{:error}` | NEW | `:dmx/write-gdtf`'s result | Pure: a notice |

P1 plans a NEW `:ilda/write` (`01-phase-p1-midi-osc-ilda.md` §6); if both land, one generic bytes-to-file effect would serve both (cross-file note in the audit).

## 7. Data examples and invariants
**Profile EDN** (0-based offsets inside the app; GDTF's are 1-based, "highest to least significant", § Table 58):
```clojure
{:id "9f2c…sha256" :fixture-type-id #uuid "308ea87d-7164-42de-8106-a6d273f57a51"
 :name "ClubMax" :short-name "CM" :manufacturer "Acme" :gdtf-version "1.2" :laser? true
 :modes [{:name "Extended" :footprint 3
          :channels [{:name "Head_Pan" :break 1 :offsets [0 1] :resolution 16 :geometry "Head"
                      :default 32768 :highlight nil
                      :logical [{:attribute "Pan"
                                 :functions [{:name "Pan 1" :attribute "Pan" :dmx-from 0 :dmx-to 65535
                                              :phys-from -270.0 :phys-to 270.0 :sets []}]}]}
                     {:name "Beam_Shutter1" :break 1 :offsets [2] :resolution 8 :geometry "Beam"
                      :default 0 :highlight 255
                      :logical [{:attribute "Shutter1"
                                 :functions [{:name "Shutter1 1" :attribute "Shutter1" :dmx-from 0 :dmx-to 255
                                              :phys-from 0.0 :phys-to 1.0
                                              :sets [{:name "Open" :dmx-from 0 :dmx-to 31}
                                                     {:name "Closed" :dmx-from 32 :dmx-to 63}
                                                     {:name "Strobe" :dmx-from 64 :dmx-to 255}]}]}]}]}]}
```

**`DMXValue` → channel value** (§ Table 1):
| Text | Channel resolution | Value |
|---|---|---|
| `"255/1"` | 8 | 255 |
| `"255/1"` | 16 | 65535 (byte mirroring) |
| `"255/1s"` | 16 | 65280 (byte shifting) |
| `"32768/2"` | 16 | 32768 |
| `"NaN/1"`, `"x"`, `"300/1"` | 8 | refused as `:bad-value`; the attribute's spec default is used and the import reports it |

**Parsing a channel** (§ Tables 58-61):
| XML | Result |
|---|---|
| `<DMXChannel Offset="1,2" Geometry="Head" InitialFunction="Head_Pan.Pan.Pan 1">` with `<ChannelFunction Default="32768/2" …>` (1.1+) | `:offsets [0 1] :resolution 16 :default 32768` |
| 1.0 file: `Default="32768/2"` on `<DMXChannel>`, none on the function | the same: the function's `Default`, else the channel's (the fallback named in `parse-description`'s docstring) |
| `Offset="None"` | a virtual channel: `:offsets []`, never sent, not in the footprint |
| two functions, `DMXFrom="0/1"` and `"128/1"` | `:dmx-to` 127 and 255: GDTF has no `DMXTo`; a function ends at the next one's `DMXFrom` - 1, or the channel's maximum (§ Table 60) |
| `DMXBreak="2"` or `"Overwrite"` | the mode is kept but marked `:patchable? false` with the reason (§10) |

**Dark-state proposal** (Q-PR-0-b ★; the rule: a `Dimmer` function's value whose PhysicalFrom is 0, and a `Shutter(n)` channel set whose physical value is 0 or whose name is `closed`/`Closed`, § Table 61; the user confirms it in the patch dialog): for the mode above, `{2 32}` (the `Closed` set's `:dmx-from`); a mode with a `Dimmer` channel whose function's `:phys-from` is 0 adds `{<offset> 0}`. A laser profile with neither proposes `{}` and can't be confirmed until the user enters one.

**Export mapping** (P3b's `basic-v1` channel table, `03-phase-p3-dmx-artnet-sacn.md` §7.5 → GDTF Annex B attributes; the channel list and order come from `dmx/personality.clj`, not from this table; `extended-v1`'s extra channels are mapped when P3b-1 fixes its layout):
| P3b channel (`basic-v1`) | GDTF attribute (Annex B) | Notes |
|---|---|---|
| 1 Enable | `Shutter1` | channel sets `Closed` 0-127, `Open` 128-255, matching P3b's threshold |
| 2 Master | `Dimmer` | |
| 3 Cue page (reserved in v1) | `Control1` (`Control(n)`) | one channel set, `Reserved` 0-255 |
| 4 Cue slot | `Effects1` (`Effects(n)`) | channel sets `None` 0, then one per cell, row-major |
| 5/6 X, 16-bit | `Pan` | desks give position encoders and palettes; physical range *unverified* on desks |
| 7/8 Y, 16-bit | `Tilt` | |
| 9 Size | `Scale_XYZ` | |
| 10/11 Rotation, 16-bit | `Rot_Z` | |
| 12 Hue | `HSB_Hue` | |
No colour, speed or scan-rate channel: `basic-v1` has none (P3 cut scan rate as a safety limit's input, its §9).
Geometry: a top-level `Base` with one `Laser` child (GDTF 1.2, § Table 46, `ColorType="RGB"`); every `DMXMode` names `Base`. `AttributeDefinitions` lists each attribute used with its `Feature` (§ Tables 7-9).

**Invariants:**
- `parse-description` never returns a channel offset outside `0..(footprint-1)`, and no two addressed channels in a mode share an offset.
- A channel's functions have strictly increasing `:dmx-from` within its range; a file that breaks this is refused (`:bad-offset`), not reordered.
- Every number from the file passes `finite-attr`/`int-attr` or `dmx-value`: no `##NaN`, `##Inf` or text reaches state.
- A DOCTYPE anywhere is refused before any entity is expanded (`common.xml/input-factory`, DTD support off).
- `(parse-description (description table))` gives back the table's channels, at the same offsets and resolutions, in each exported mode.
- A patched fixture's channels in the universe equal its `:dark` values whenever BLACKOUT is on or the stream is stopped, and while `:dark-confirmed?` is false (Q-PR-0-b ★; P3c's `dmx.fixtures` enforces it, P4's test pins it).

## 8. Tests (named test vars + fixtures)
Fixtures are hand-written: `test-resources/gdtf/laser-head-1.2.gdtf` (two modes, 16-bit Pan/Tilt, a shutter with channel sets, a `Laser` geometry), `test-resources/gdtf/dimmer-1.0.gdtf` (`Default` on `DMXChannel`), `test-resources/gdtf/bad/` (DOCTYPE, `NaN/1`, overlapping offsets, no `DMXModes`, `DataVersion="0.88"`, an over-limit `description.xml`).
1. `laser-show.common.xml-test/doctype-refused-test`, plus the `laser-show.rekordbox.*` tests unchanged (step 1).
2. `laser-show.dmx.gdtf-test/dmx-value-mirroring-and-shifting-test` (the table above), `…/parse-modes-and-16bit-channels-test`, `…/default-falls-back-to-channel-in-1-0-test`, `…/virtual-and-multi-break-channels-test`, `…/refuses-bad-files-test` (each `bad/` file gives its `:reason`); `laser-show.state.gdtf-files-test/description-member-bounded-test`.
3. `laser-show.dmx.gdtf-test/dark-state-proposal-test`; `laser-show.dmx.fixtures-test/profiled-dark-on-blackout-and-unconfirmed-test` (P3c's namespace: BLACKOUT, stream stopped and unconfirmed each give the `:dark` bytes of a profiled fixture).
4. `laser-show.events.dmx-gdtf-test/import-then-patch-undo-test` (`:dmx/gdtf-imported` with a fixture profile, `:dmx/patch-fixture`, undo, redo; the rig autosaves and the show isn't unsaved); `laser-show.state.rig-file-test/rig-document-holds-only-rig-paths-test` and `laser-show.state.persistent-test` with the new `[:rig]` key; `laser-show.events.show-lock-test/blocked-events-name-real-events-test` with the new events. A profile with bad numbers goes in `laser-show.services.open-sweep-test`'s fixture rig.
5. `laser-show.dmx.gdtf-export-test/export-parses-back-test`, `…/export-is-deterministic-test` (same table → same bytes), `…/export-validates-against-xsd-test` (Q-PR-4-c A), `…/channel-names-unique-per-mode-test` (a rule the XSD skips).
6. `laser-show.ui-test.dmx-patch-test/import-patch-confirm-dark-test` and `…/export-button-writes-file-test` (headless TestFX; the file chooser's result is dispatched directly with a fixture path, as `rekordbox_import_test.clj` does).

**Manual checks** (add to `plans/2026-11-25-manual-checks.md` when P4 lands): import the exported file into grandMA3 onPC and MagicQ PC and drive the app's personality from each (no hardware, but a desk program an agent can't run); for each DMX laser model the owner patches, confirm the dark state really closes it (hardware).

## 9. Steps
Branch `protocols/p4-gdtf` off master after P3 lands. Each step is a commit; its check is the tests named for it in §8 plus `clj -M:kondo --lint src test --parallel --fail-level warning`.
1. `common.xml` extracted from `rekordbox/xml.clj`; tests 1.
2. `dmx/gdtf.clj` and `state/gdtf_files.clj` with the fixtures; tests 2. (Q-PR-4-a)
3. Dark-state proposal and the fixture-output pin. Ask-first: `Safety-reviewed:` trailer. Tests 3. (Q-PR-0-b)
4. The `[:rig :dmx-profiles]` key, events, effects, show lock; tests 4.
5. `dmx/gdtf_export.clj` (and the vendored XSD, `Oracle-change:` trailer); tests 5. (Q-PR-4-c)
6. The patch dialog; tests 6; the manual checks written.

Build-time steps for the integrator (files no lane edits): AGENTS.md § Outside Oracles names `test-resources/gdtf-reference/` (step 5, if Q-PR-4-c A); `plans/2026-11-25-manual-checks.md` gains the two checks in §8.

**Exit criteria:** every test in §8 green; the exported file validates (Q-PR-4-c); no fixture with a `Laser` geometry can be sent anything but its dark state without a confirmed `:dark`; the manual checks are listed.

## 10. Out of scope / alternatives considered
- **Multi-break modes and `GeometryReference` instancing** (`DMXBreak` 2+, `"Overwrite"`, § Table 58): read and shown, not patchable in P4, because P3's patch has one start address per fixture. A follow-up gives a patch entry one address per break.
- **Relations, macros, DMX profiles, emitters, wheels' images, models:** not read. Channel-set names cover the dialog's pickers.
- **MVR (My Virtual Rig, DIN SPEC 15801:2023-12)**: a zip holding a `GeneralSceneDescription.xml` and the `.gdtf` files of every fixture in a rig, with their addresses ([mvrdevelopment/spec](https://github.com/mvrdevelopment/spec/)). Importing an MVR's patch needs no 3D renderer, only this phase's parser and a list of addresses, so it is a natural follow-up; it is out of scope here because P4 patches a handful of fixtures by hand. MVR-xchange (live rig exchange) is out too.
- **GDTF Share download:** needs an account (`GDTF_Share_API` in mvrdevelopment/tools); local files only.
- **DOM parsing (`DocumentBuilderFactory`):** StAX is already hardened in this repo (`rekordbox/xml.clj:104-107`); one way of reading XML.
- **Replace or refactor (rule 12):** refactor: `rekordbox/xml.clj`'s helpers move without changing behaviour; everything else is new.

## 11. Lanes
One lane (`p4-gdtf` in the overview's §10). Steps 1-2 and 5 (export) need only P3b's `dmx/personality.clj` channel table, so they may start once `p3b` merges; steps 3-4 and 6 (import and patch) wait for `p3c`.
