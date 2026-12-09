# Phase P4: GDTF (DIN SPEC 15800) Fixture Profiles

**Status:** Proposed (2026-12-09)   **Last verified against:** e8e8c886
**Depends on:** 2026-12-09-protocols/03-phase-p3-dmx-artnet-sacn   **Supersedes:** none   **Related findings:** none

## Start here
Addresses **"GTDF"** (interpreted as **GDTF — General Device Type Format, DIN SPEC 15800**, confirmed in `Q-PR-2`). Adds `.gdtf` import (patching real DMX laser projectors, shutters, and beam tables) and `.gdtf` export (generating a fixture profile for this app's P3 incoming DMX personality so grandMA3, ChamSys, Hog, and Capture patch it natively).

## 1. Current behaviour (`file:line`)
- Zero `.gdtf` parser, XML schema, fixture profile store, or DMX patch model exists in `src/` or `deps.edn`.
- `src/laser_show/state/rig_file.clj:24-28` stores only laser projector entries (`[:projectors]`, `[:virtual-projectors]`, `[:rig]`, `[:chains :projector-effects]`).

## 2. Root cause
Without GDTF profiles, P3 outgoing DMX (`dmx/fixture_output.clj`) only addresses raw 1-based channel offsets (`ch 1..512`), forcing operators to look up manufacturer DMX charts manually. Conversely, lighting desks controlling this app via P3 incoming DMX personality must manually build a console fixture profile unless this app exports a `.gdtf`.

## 3. Reuse / extend
| Existing thing (`file:line`) | How it's reused |
|---|---|
| `java.util.zip.ZipFile` / `clojure.data.xml` (or JDK `javax.xml.parsers.DocumentBuilderFactory`) | Zero new Maven dependencies needed to read `.gdtf` zips (`description.xml`, thumbnail `.png`) or write `.gdtf` zip archives. |
| `state/ilda_files.clj:16-74`, `animation/ilda_store.clj:29-47` | Mirror the SHA-256 content-addressed store + embedded zip entry pattern (`gdtf/<sha>.gdtf`) so show zips remain self-contained. |
| `dmx/fixture_output.clj` (**P3**), `dmx/personality.clj` (**P3**) | `fixture_output` binds semantic attributes (`Dimmer`, `Shutter1`, `ColorRGB_R/G/B`, `Pan`, `Tilt`, `PatternSelect`) from GDTF `DMXMode` channel functions; `gdtf_export` serializes P3's incoming personality tables. |
| `cue-timing/finite` | Guard every numeric GDTF `DMXFrom` / `PhysicalFrom` / `Default` attribute read from external `.gdtf` XML (`AGENTS.md § Bad values`). |

## 4. Changes per namespace
- `laser-show.dmx.gdtf` (**NEW**):
  - Pure parser from `InputStream` / XML DOM → normalized EDN fixture profile:
    - `:fixture-type-id` (UUID), `:name`, `:manufacturer`, `:short-name`, `:gdtf-version` (1.1 / 1.2)
    - `:dmx-modes [{:name str :footprint int :channels [{:offset [coarse fine?] :geometry str :default int :highlight int :attribute str :channel-functions [{:name :attribute :dmx-from :dmx-to :phys-from :phys-to :wheel ...}]}]}]`
    - `:wheels` (colour/gobo/pattern slots for UI pickers)
  - Validates zip size limit (≤ 32 MiB) and XML entity expansion disabled (`FEATURE_SECURE_PROCESSING` / disallow DOCTYPE against XXE).
- `laser-show.dmx.gdtf_export` (**NEW**):
  - Pure builder turning P3's incoming DMX Personality definition (`dmx/personality.clj`) into a valid GDTF 1.2 `description.xml` + `.gdtf` zip bytes (`LaserShow_Incoming_Mode.gdtf`), defining geometry `Root -> LaserHead`, `AttributeDefinitions`, and `DMXModes` (`Extended 24ch`, `Basic 12ch`).
- `laser-show.state.gdtf_store` (**NEW**): Runtime SHA-256 profile store + show zip embedding at `gdtf/<sha>.gdtf` (`state/persistent.clj`).
- `laser-show.events.handlers.dmx` (existing from P3): Handle `:gdtf/import`, `:gdtf/imported`, `:gdtf/export`, `:gdtf/exported`.
- `laser-show.views.dialogs.dmx_patch_dialog` (**NEW**): Choose imported `.gdtf` profile + `DMXMode`, assign `universe` + `start-address` (`1..512`, collision detector), bind to a zone/cue/safety-shutter role, plus "Export App .gdtf…" button.

## 5. State placement
| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `[:gdtf :profiles]` `{sha {:name :manufacturer :modes [...]}}` | Rig (`rig_file.clj:28`) & show zip (`gdtf/<sha>.gdtf`) | `events/handlers/dmx.clj` | Saved, undoable |
| `[:dmx :patch fixture-id :gdtf-sha]` & `:mode` | Rig (`rig_file.clj:28`) & show zip | `events/handlers/dmx.clj` | Saved, undoable |
| `gdtf-store/!cache` | Runtime atom | `events/core.clj` `:gdtf/read` effect | Never saved |

## 6. Events and effects
| Event / effect key | Exists? | Dispatched from (`file:line`) | Pure? |
|---|---|---|---|
| `:gdtf/import`, `:gdtf/export` | **NEW** | `views/dialogs/dmx_patch_dialog.clj`, `views/components/dmx_settings.clj` | Pure handler → file chooser + `:gdtf/read` / `:gdtf/write` |
| `:gdtf/read`, `:gdtf/write` | **NEW** | `events/core.clj:970` | Side effect (reads/writes `.gdtf` zip) |

## 7. Data examples and invariants
- **Parsed GDTF channel example (16-bit Pan):**
  - XML `<DMXChannel DMXBreak="1" Offset="1,2" InitialFunction="Head_Pan.Pan.Pan" Default="32768/2">`
  - → `{:offsets [0 1] :resolution 16 :default 32768 :attribute "Pan" :safety-blank? false}` (0-based offsets internally).
- **Parsed Shutter/Dimmer safety invariant:**
  - Channels whose primary attribute is `"Dimmer"` or `"Shutter1"` are tagged `:safety-blank? true` by default (editable only with explicit confirmation), forcing `0` output on `BLACKOUT`.
- **Export invariant:**
  - `gdtf/parse (gdtf_export/build-bytes personality)` round-trips cleanly with every channel offset `1..N`, non-overlapping `DMXFrom..DMXTo` ranges, and valid `GDTF` `DataVersion="1.2"`.
- **Security invariant:** XML parser disables external entities (`disallow-doctype-decl = true`) before reading untrusted `.gdtf` files from third parties.

## 8. Tests
- `laser-show.dmx.gdtf-test/parse-sample-gdtf-modes-and-16bit-channels-test` (fixture: minimal `.gdtf` zip in `test-resources/gdtf/test-laser.gdtf`)
- `laser-show.dmx.gdtf-test/rejects-xxe-and-bad-numbers-test` (fixture: XML with `DOCTYPE` and `NaN` `DMXFrom`)
- `laser-show.dmx.gdtf-export-test/export-parses-back-roundtrip-test` (fixture: P3 Extended/Basic personalities exported to `.gdtf` bytes and re-parsed by `gdtf/parse`)

## 9. Out of scope / alternatives considered
- **MVR (My Virtual Rig) 3D stage scene import:** Out of scope; GDTF covers fixture DMX capabilities without adding a 3D `.glb`/`.3ds` mesh renderer to JavaFX.
- **GDTF Share online API sync:** Out of scope; local `.gdtf` file import avoids network credentials and offline failures.
