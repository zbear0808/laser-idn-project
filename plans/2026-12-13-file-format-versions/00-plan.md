# File format versions: stamps on saved files, `:api 1` for add-ons, opaque frames

**Status:** In progress: P4 and P5 built on `alpha/integration3` (`94f5ab27`, merged with master there), not on master; P3 landed there without its version (the add-on API's opaque frame stays; `:api`, `api/api-version`, the `api2` fixture and the version check are removed); P1, P2 and P6 **Dropped** (owner, 2026-12-18: "i don't want api version numbers"; AGENTS.md § No Users Yet stands)   **Last verified against:** the `alpha/integration3` merge of origin/master (2026-12-17; the plan's citations are ae55a75c's)
**Depends on:** 2026-12-13-diagnostics/P1 (`common.build-info/version`)   **Supersedes:** none   **Related findings:** alpha-readiness 03 A1, A2, A3, A7; 02 F8 (and F2, F4); 01 F8; frame-copying Q8 (phase 6); 2026-12-13-machine-settings (its `settings.edn`, § Ordering)

Tier 2 (planning guide: saved files 1, outside APIs 3, safety 5). Paths are under `src/laser_show/` unless they start with `test/`, `docs/`, `plans/` or `resources/`. The contract is `01-contract.md`. NEW marks anything that doesn't exist yet.

## Start here

**Owner (2026-12-13):** every question in this plan is answered ★. 

**Owner (2026-12-18):** no version numbers anywhere: no stamp on a saved file, no add-on `:api`, no `api-version` var, no version check. AGENTS.md § No Users Yet stands as it is. So P1 (the stamps and the gate), P2 (newer files in the UI) and P6 (the AGENTS.md and planning-guide rewrite, §9.1, §9.2) are **Dropped**, and P3 keeps only its opaque frame: the add-on reads a frame through `laser-show.output.api`'s accessors, and its descriptor carries no API number.

What is left, built on `alpha/integration3` (merged with origin/master on that branch, not landed): P3 without its version (frames opaque), P4 (an effect this build doesn't have darkens its chain, and Open names it) and P5 (a safety zone with a key this build doesn't know throws, so it goes dark: a safety-stage change, which needs formal verification, several reviewers through different lenses and a performance check before it lands).

**Next is** landing `alpha/integration3` after P5's safety review; then delete this plan (rule 11). The sections below are the plan as written on 2026-12-13; read P1, P2, P6, §9.1 and §9.2 as history.

Read first: `01-contract.md` §1 (the stamp and the status table), then §1 here.

**(Dropped with P1.) What to tell the owner before P1 lands:** the owner's own `~/LaserShowProjects/rig.edn` and saved shows carry no stamp, so the first start of a P1 build keeps `rig.edn` aside (as it does any unreadable rig) and refuses the shows. To keep the rig, add `:file/format 1` at the top of its map by hand before that start. This is a manual step, not a migration (AGENTS.md § No Users Yet still holds until the alpha's tag).

### Claims from the reports, checked at HEAD

| Claim | Checked |
|---|---|
| 03 A1: no saved file has a format marker; an older build keeps only the paths it knows and Save writes that over the original | Confirmed: `persistent.clj:38-42`, `:150-162`, `:254-276`; `domains.clj:467-480` |
| 03 A1: `0509bb12` removed `rig-file/version`, `newer?`, `:newer` and read-only for it, and recent.edn's version | Confirmed (`git show 0509bb12`); the show zip **never** had a version (`git log -G version -- src/laser_show/state/persistent.clj` finds nothing) |
| 03 A2: a zone with an unknown key reads as the whole range | Confirmed: `safety/normalize` (`animation/safety.clj:57-77`) reads only `:limit` and `:blocked`; `{:blocked-areas […]}` gives `default-safety` |
| 03 A3: the add-on API has no version, and passes the internal frame | Confirmed: `7a1f115d` removed `:api`; `output/api.clj:14-23` exports the point indexes and `blanked?` of a point |
| 03 A7: an unknown effect id renders as nothing, silently | Confirmed: `animation/effects.clj:271` (`when-let [effect-def …]`), no report |
| 02 F8: nothing records which build wrote a file; `VERSION` isn't read at run time | Confirmed: `build.clj:6` reads `VERSION` only at build time; no `src/` reader |

## 1. Current behaviour (file:line)

**Show zip.** `persistent/project-files` (`state/persistent.clj:150-162`) writes three EDN members (`zip-filenames`, `:38-42`) holding the paths of `domains/document-paths` (`state/domains.clj:467-480`), no stamp. `read-project-and-ilda` (`:362-375`) reads every member strictly (`ser/load-from-zip`, `state/serialization.clj:141-146`, whose `read-edn-member` at `:66` refuses unknown tags) and checks the top-level shape (`checked-project-files`, `:97-121`); a failure logs and returns nil. `open-project` (`:384-396`) is called by the `:project/load` effect (`events/core.clj:206-211`, registered `:753`) and by `app/startup-show` (`app.clj:141-171`, call at `:151`). On nil, `:file/project-load-failed` (`events/handlers/menu.clj:217-220`) says only "Could not open X". On success, `prepare-open` (`menu.clj:177-193`) calls `apply-loaded-project` (`persistent.clj:254-276`): each mapped path takes the file's value or its default (`replace-at-path`, `:173-183`, `domains/loaded-value`, `:482-490`); anything else in the file is dropped. Save (`save-to`, `menu.clj:222-238`) writes over the open file with `write-project!` (`persistent.clj:419-459`), which reads the staged zip back and compares it.

**Rig.** `rig-file/rig-document` (`state/rig_file.clj:46-52`) writes the rig paths and the group copy, no stamp. `rig-store/read!` (`state/rig_store.clj:80-101`) parses strictly (`parse`, `:34-42`) and accepts any doc `valid-rig-document?` (`rig_file.clj:362-370`) passes; one that fails is moved aside (`keep-aside!`) and the backup used. `rig-load/loaded-rig` (`state/rig_load.clj:9-25`) makes the rig read-only only when another window holds the lock. The autosave skips a read-only rig (`events/handlers/rig_autosave.clj:13`). The banner has one text (`views/components/rig_file_status.clj:13-14`, `status-line` `:22-32`).

**Recent.** `recent-file/read-file` (`state/recent_file.clj:37-55`) takes any `{:projects [string …]}`; `remember!` (`:93-96`) always writes.

**Add-ons.** `addons/jar-problem` (`output/addons.clj:122-142`) checks `:id`, `:drivers` and `:platforms`, no API number. A stale add-on fails only by what no longer fits (`docs/OUTPUT_DRIVERS.md:12`, §4.6 `:703`). `output/api.clj` exports `X Y R G B` (`:14-18`), `blanked?` of a point (`:20-23`), `encode-points!` (`:37-42`), `cut-frame` (`:62-67`); §1.1 (`docs/OUTPUT_DRIVERS.md:27-35`) and C-1 (`:139`) tell drivers a frame is a vector of `[x y r g b]` vectors. The in-repo test add-ons read frames with `count` and `remove api/blanked?` (`test-resources/addons/udp/laser_show_test_addon/udp/driver.clj:17-21`, `sample/laser_show_test_addon/sample/helper.clj:5`).

**Unknown effects.** `make-effect-transducer` (`animation/effects.clj:264-292`) returns nil for an id `get-effect` (`:74-77`) doesn't know (`:271`), and `effect-transducers` (`:294-300`) drops it: the chain plays without it, with no log. An effect that throws while building is skipped too, but reported (`failed-to-build`, `:182-183`, `:290-292`).

**Zones.** `safety/normalize` (`animation/safety.clj:57-77`): `nil` is `default-safety` (`:20-22`); a map's `:limit` (default the whole range) and `:blocked` (default `[]`) are read, other keys ignored; malformed data throws, and `guard-safety` (`backend/multi_engine.clj:93-103`) then reports `[:safety id]` and sends `[]` (dark).

**App version.** `VERSION` (`1.0.0`) is read by `build.clj:6` into the jar manifest (`:76`) and by `release.yml:179`; nothing reads it at run time. The diagnostics plan's P1 adds `common.build-info/version` (the manifest's `Implementation-Version`, `"dev"` off the jar); this plan uses it.

## 2. Root cause

The files are dumps of state paths with no boundary marker: a reader can't tell "a key I don't know" from "a key I never wrote", so it fills defaults and drops the rest, and a writer can't tell a file it must not overwrite. Under No Users Yet that was right (legacy-removal P3 and Q6 deleted the markers on purpose). The add-on API's contract is the internal point type, so the API can't change the type without breaking every add-on.

## 3. Reuse / extend

| Existing thing (file:line) | How it's reused |
|---|---|
| `0509bb12`'s `rig-file/version`, `newer?`, `:newer` status in `rig-store/read!`, `rig-load`'s read-only for it, the `:newer` banner, recent's `:newer?` and `{:skipped :newer}` | Brought back almost as they were, keyed on the shared stamp (`:file/format`) instead of `:rig-file/version` / `:recent/version` |
| `0509bb12`'s lenient parse, `edn/read-string {:default tagged-literal}` | Reads only the stamp, so a newer file with a tag this build doesn't know is still "newer", not "unreadable" |
| `7a1f115d`'s `supported-apis`, `app-api`, the two `jar-problem` clauses, the `api2` fixture and `api-mismatch-is-not-loaded-test` | Restored in `addons.clj` and `test-resources/addons/api2/` (`git show 7a1f115d^:…`) |
| `ser/member-bytes` (`serialization.clj:124-139`) | Reads `project-metadata.edn`'s bytes alone for the stamp |
| `h/show-notice` (`events/helpers.clj:64`), `handle-file-save-failed`'s `:reason` (`menu.clj:240-243`) | The open-failure reason follows the save-failure pattern |
| `output-errors/report!` (`backend/output_errors.clj:56-71`) and `effect-error-key` (`effects.clj:188-192`) | The unknown-effect report: first time with a WARN, then throttled |
| `rig-file/readable-zone` and `set-up-question`'s `:unreadable` (`rig_file.clj:106-109`, `:134-144`), honest-status's `[:safety id]` card error (`backend/output_runtime.clj:198`) | An unknown zone key surfaces where an unreadable zone already does |

NEW namespace, justified: `laser-show.state.file-format` (one table of formats and readers for every stamped file; otherwise each reader grows its own). `common.build-info` is the diagnostics plan's (P1), not this one's.

## 4. Changes per namespace

### P1: stamps and the gate (`file-format-versions/p1`, after diagnostics/P1)
- `settings.edn` (machine-settings P2): whichever of this P1 and that P2 lands second adds `:settings` to `formats` and stamps it, as machine-settings' § Ordering says.
- `laser-show.state.file-format` (NEW, pure): `formats` (data: `{:show {:current 1 :upgrades {} :since {1 "0.1.0"}} :rig {…} :recent {…}}`); `stamp [kind]` → `{:file/format n :file/written-by (build-info/version)}`; `stamp-of [text]` → the two keys from an EDN map read leniently (`{:default tagged-literal}`), `{}` when it isn't one; `status [kind stamp]` → `01-contract.md` §1.2; `upgrade [kind status doc]` → doc at the current format (identity at format 1); `newer-text`, `refusal-text [kind status file-name]`.
- `laser-show.state.persistent` (existing): `project-files` (`:150`) stamps `project-metadata.edn`; `default-show-files` (`:345`) leaves out `:file/written-by`, so `resources/default-show/project-metadata.edn` (re-exported) holds `:file/format 1` only; `read-project-and-ilda` (`:362`) reads the stamp first and refuses `:unstamped` and `:too-old` with the contract's text; `open-project` (`:384`) is replaced by NEW `open-result [zip-path]` → `{:contents files}` or `{:refused text}` (callers: `events/core.clj:208`, `app.clj:151`); `apply-loaded-project` (`:254`) sets `[:project :newer-file]` from the contents' stamp; `read-default-show` (`:283`) requires `:current`.
- `laser-show.state.rig-file` (existing): `rig-document` (`:46`) adds `(file-format/stamp :rig)`.
- `laser-show.state.rig-store` (existing): `parse` (`:34`) becomes `{:stamp-status :doc}`; `read!` (`:80`): `:newer` never keeps the file aside or falls back to the backup; `:unstamped` and `:too-old` go down the unreadable path, with the reason in the notice.
- `laser-show.state.recent-file` (existing): `write!` (`:70`) stamps; `read-file` (`:37`) returns `:newer?`; `remember!` (`:93`) returns `{:skipped :newer}` for one.
- Tests: hand-made zips (`persistent_test.clj:773`) and rig docs (`rig_store_test.clj`) merge `(file-format/stamp :show)` or `(file-format/stamp :rig)` into what they write; no test helper is needed.

### P2: newer files in the UI (`file-format-versions/p2`, after P1)
- `laser-show.events.handlers.menu` (existing): `handle-file-project-loaded` (`:195`) adds the newer notice (Q2); `handle-file-project-load-failed` (`:217`) shows `:reason` when given; `save-to` (`:222`) refuses to write over `[:project :current-file]` while `[:project :newer-file]` is set, dispatching `:file/save-failed` with the contract's `:reason`.
- `laser-show.events.core` (existing): `effect-load-project` (`:206`) passes `{:refused text}` to `on-failed` as `:reason`.
- `laser-show.app` (existing): `startup-show` (`:141`) shows the refusal or newer text as its `:notice`.
- `laser-show.state.rig-load` (existing): `loaded-rig` (`:9`): `:newer` makes the rig read-only and turns every projector Off (Q3).
- `laser-show.views.components.rig-file-status` (existing): a `:newer` banner beside `locked-banner` (`:13`).

### P3: add-on API 1, frames opaque (`file-format-versions/p3`)
- `laser-show.output.addons` (existing): `jar-problem` (`:122`) requires `:api`, in `supported-apis` `#{1}` (restored from `7a1f115d`).
- `laser-show.output.api` (existing): NEW `api-version` (1), `point-count [frame]`, `x`, `y`, `r`, `g`, `b` `[frame i]` (each `^double`), `blanked-at? [frame i]`; `X Y R G B` and `blanked?` of a point go (Q6).
- `test-resources/addons/*/laser-show-addon.edn` get `:api 1`; `udp/driver.clj:17-21` and `sample/helper.clj:5` read frames through the accessors; `api2/` comes back.
- `docs/OUTPUT_DRIVERS.md`: `:12`, §1.1, C-1, §4.2, §4.4, §4.6 (contract §3).

### P4: unknown effects (`file-format-versions/p4`)
- `laser-show.animation.effects` (existing): `make-effect-transducer` (`:264`) returns NEW private `unknown-effect` for an id `get-effect` doesn't know and reports it once under `effect-error-key`; `apply-effect-chain` (`:328`) returns `[]` when any pair is `unknown-effect` (Q4 A); NEW `unknown-effect-ids [chains]` (pure) lists them.
- `laser-show.events.handlers.menu` (existing): `prepare-open` (`:177`) adds a notice naming them.

### P5: a zone key this build doesn't know fails dark (`file-format-versions/p5`, safety stage, Q5)
- `laser-show.animation.safety` (existing): `normalize` (`:57`) throws, through `bad` (`:37`), for a map with a key outside `#{:limit :blocked}`. No limit value, no other stage, and no test's expected value changes; `Safety-reviewed:` trailer.

### P6: the rules (`file-format-versions/p6`, lands with P1's merge)
- `AGENTS.md` § No Users Yet → §9.1's text; `state/` row of the directory table names `file_format.clj`; the Bad-values line names the stamp.
- `.agents/rules/planning-guide.md` tier-2 paragraph and rule 12 (c) → §9.2's text.
- `docs/CLJFX_STATE_MANAGEMENT.md` § Opening a show: the stamp check and the newer notice.

## 5. State placement

| Key / path | Lives in | Written by | Undo/dirty? |
|---|---|---|---|
| `:file/format`, `:file/written-by` in `project-metadata.edn`, `rig.edn`, `recent.edn` | the files only, never app state | `persistent/project-files`, `rig-file/rig-document`, `recent-file/write!` | no |
| `[:project :newer-file]` NEW, `nil` or `{:format n :written-by "…"}` | UI/session state, `defstate project` (`domains.clj:220`); `reset-session` resets it (`persistent.clj:229`) | `apply-loaded-project`, from `handle-file-project-loaded` (`menu.clj:195`) and `startup-show` (`app.clj:141`) | no; not a document path |
| `[:rig-file :status]` NEW value `:newer`, `[:rig-file :read-only?]` true | UI state, `defstate rig-file` (`domains.clj:437`) | `rig-load/loaded-rig`, at start (`app.clj:131-139`, before `state/init-state!`) | no |
| `[:projectors id :enabled?]` false for a newer rig | document (rig) | `loaded-rig` at start; the baseline is backfilled as today (`rig_load.clj:22`) | not dirty; the rig is read-only so it isn't written |
| add-on status `{:state :failed :error "Built for output API 2; this app has API 1"}` | existing `:addons/loaded` shape | `addons/load-all!` | no |

The newer notice and the banner are read by `subs` already wired to `[:ui :notice]` and `:rig-file` (`rig_file_status.clj` `rig-file-shown`, `fx/sub-val context :rig-file`).

## 6. Events and effects

| Event / effect key | Exists? | Dispatched from (file:line) | Pure? |
|---|---|---|---|
| `:project/load` effect | yes (`events/core.clj:206`) | `handle-file-open-result` (`menu.clj:149`) | effect; now passes `:reason` to `on-failed` |
| `:file/project-loaded` | yes (`menu.clj:195`) | the effect's `on-loaded` | yes; adds the newer and unknown-effect notices |
| `:file/project-load-failed` | yes (`menu.clj:217`) | the effect's `on-failed`; `menu.clj:215` | yes; shows `:reason` |
| `:file/save-failed` | yes (`menu.clj:240`) | `save-to` (`menu.clj:222`), NEW refusal branch | yes |
| `:recent/remember` effect | yes (`core.clj:213`) | `h/remember-recent` (`helpers.clj:180`) | effect; a newer file isn't written |
| `:rig/write` effect | yes | `rig_autosave.clj:23`, skipped while read-only (`:13`) | effect; unchanged |

No new event or effect key.

## 7. Data examples and invariants

`01-contract.md` §1–§5 hold the examples. Invariants:
1. No build writes over a file whose format is higher than its own (show, rig, recent).
2. Every file a build writes carries its kind's current format; `written-by` is that build's `VERSION`.
3. A file with no format, or one that isn't a positive integer, is never read as current.
4. A file one format older is read through exactly one upgrade; two or more older is refused, naming the version that steps it.
5. A file at the current format reads exactly as it does today (the existing round trips hold unchanged).
6. A zone or effect this build can't read never makes more light than it would with it (P4, P5).
7. An add-on that reads a frame only through `laser-show.output.api` keeps working when the frame's Clojure type changes.

## 8. Tests (named test vars + fixtures)

Pins first (rule 12 b): `persistent-test/a-filled-show-round-trips-test`, `persistent-test/default-show-round-trips-test`, `rig-store-test/round-trip-test`, `recent-file-test/write-reads-back-test`, `addons-test/loads-driver-from-jar-test`, `api-test/api-reexports-test`, `safety-test/normalize-test`, `multi-engine-test/unreadable-safety-fails-closed-test` pass on the old code first, and stay green except where a phase changes them on purpose (named below).

- P1: NEW `file-format-test/status-test` (§1.2's table as data); NEW `file-format-test/stamp-of-reads-a-newer-tag-test`; NEW `persistent-test/saved-show-carries-its-stamp-test`; NEW `persistent-test/unstamped-show-is-refused-test` (a zip written with `ser/save-to-zip!` and no stamp; `open-result` → `{:refused …}`); NEW `persistent-test/newer-show-opens-with-its-stamp-test` (format 2, plus an unknown tag in `content.edn`: refused with the newer text; without the tag: opens, `[:project :newer-file]` set); `persistent-test/default-show-round-trips-test` (changed: the resource has `:file/format 1`); NEW `rig-store-test/newer-rig-is-used-and-left-in-place-test`, `rig-store-test/unstamped-rig-is-kept-aside-test`; `rig-file-test/valid-rig-document-checks-shape-only-test` (unchanged); NEW `recent-file-test/newer-file-is-read-not-written-test`; `services.open-sweep-test/every-saved-number-made-bad-keeps-the-clock-running-test` (fixture gains `:file/format`).
- P2: NEW `menu-file-handlers-test/save-over-a-newer-show-is-refused-test`, `menu-file-handlers-test/save-as-a-new-file-from-a-newer-show-writes-test`, `menu-file-handlers-test/open-failure-says-why-test`; NEW `rig-load-test/newer-rig-is-read-only-with-lasers-off-test`; NEW `rig-file-status-test/newer-banner-test`; NEW TestFX `ui-test.menu-bar-test/opening-a-newer-show-says-so-test` (headless; a fixture zip with format 2; `ui/wait-for!` on the notice); `app-startup-test` gains a case for a refused reopen.
- P3: restored `addons-test/api-mismatch-is-not-loaded-test` (fixture `api2`); `addons-test/missing-descriptor-test` regains the `:api nil` row; `addons-test/stale-jar-fails-with-its-problem-test` (its third `testing` changes: no `:api` fails); NEW `api-test/frame-accessors-test` (§3.2's table); NEW `addons-test/test-addons-read-frames-only-through-the-api-test` (greps `test-resources/addons/**/*.clj` for `nth`, `first`, `count` on a frame, `api/X`); `addons-test/addon-driver-runs-on-the-streaming-thread-test` (unchanged result through the accessors).
- P4: NEW `effects-test/unknown-effect-darkens-its-chain-test`, `effects-test/unknown-effect-is-reported-once-test`, `effects-test/unknown-effect-ids-test`; NEW `menu-file-handlers-test/open-names-unknown-effects-test`; the contact sheet before and after for a show with one unknown effect (AGENTS.md § Testing, Frames).
- P5: NEW `safety-test/unknown-zone-key-throws-test` (§4's table); NEW `multi-engine-test/unknown-zone-key-goes-dark-test`; `safety-test/malformed-zone-throws-test`, `normalize-test`, `rig-file-test/unreadable-show-safety-stays-dark-test` unchanged.

## 9. Out of scope / alternatives considered

- **A separate `format.edn` member** in the zip, holding only the stamp: more robust to a newer build's syntax, but the brief puts it in `project-metadata.edn`, and the lenient stamp read (`{:default tagged-literal}`) covers new tags. Not chosen.
- **Per-file key names** (`:rig-file/version`, `:recent/version`, as `0509bb12` had): one shared `:file/format` lets one fn read all three.
- **A chain of upgrades from every old format**: the owner's rule is one step.
- **Converting frames at the driver boundary** for phase 6, instead of opaque frames: copies every frame, which is what phase 6 exists to stop (frame-copying Q8).
- **Enforcing C-6 / frame opacity at run time** (wrapping the frame): a per-frame allocation; the API says what's allowed, and 03 A8's trust text says the rest.
- **A4, A5, A6** (machine settings file, MIDI `:device`, OS config folders) and **LSPS** (has its own version byte, 03 A12): other plans; a file they add is stamped by §9.1's rule.
- **The clipboard** (clips pasted between builds): not a file; a pasted unknown effect follows Q4's rule in the render.
- **Replace or refactor (rule 12): refactor in place.** Each reader keeps its seam (`read-project-and-ilda`, `rig-store/read!`, `recent-file/read-file`, `addons/jar-problem`); only `open-project` is replaced by `open-result`, whose two callers are listed (§4 P1).

### 9.1 Proposed AGENTS.md text (replaces § No Users Yet whole)

> ## Saved Files and Add-ons: Versioned from the Alpha
>
> Until the alpha's first build is tagged, the app has no users (the owner, 2026-12-09); from that tag on, people outside keep the shows, rigs and add-ons it made (the owner, 2026-12-13). That line splits what may change outright.
>
> **Versioned: the show zip, `rig.edn`, `recent.edn` and the add-on API.**
> - Each saved file carries `:file/format n` and `:file/written-by` (the build's `VERSION`): in the show's `project-metadata.edn`, in `rig.edn` and in `recent.edn` (`state/file_format.clj`). An add-on's `laser-show-addon.edn` carries `:api n` (`output/api.clj` `api-version`).
> - A change that a build before it would misread (a key renamed, moved, removed or given a new meaning; a new key whose absence an older build reads as something else; a new tag) raises n in the same commit and adds one reader from n−1 (`file-format/formats` `:upgrades`), with a test that opens an n−1 fixture. One step only: a file two formats old is refused with a notice naming the version that steps it. For the add-on API, the app keeps loading API n−1 add-ons, through an adapter in `output/addons.clj`.
> - A new key an older build may safely ignore, a new optional driver key and a new `laser-show.output.api` fn don't raise n.
> - A file with no number is refused. A newer file is never written over: a show opens but Save goes to Save As, a rig is used read-only with its lasers off, recent.edn is read but not written. An add-on built for an API this build doesn't load fails with "Built for output API n; this app has API m".
> - Add-ons read frames only through `laser-show.output.api`'s accessors; the frame's Clojure type is not part of the API, and changing it doesn't raise n.
> - Until the alpha's tag, format 1 and API 1 may still change outright, with no number raised and no reader kept.
>
> **Not versioned: everything else.** Change it outright, delete the old reader, and add no migration, compatibility shim or deprecated alias: the bytes a DAC was sent, what the CDJ network saw, LSPS bridges (LSPS v1's version byte and its receiver rules, `docs/OUTPUT_DRIVERS.md` §3, are all a bridge gets), files made before format 1, debug dumps. Don't ask the owner whether those must still work: the answer is no.
>
> What still binds either way: the outside specs and oracles (IDN, Pro DJ Link, beat-link's API, the rekordbox files we only read; § Outside Oracles), and the safety stage (§ Safety Stage). A golden recorded before a refactor is still a good pin for behaviour you mean to keep; when a change means to alter the output, change the golden with it.

The top paragraph's references elsewhere in AGENTS.md change with it: the planning row ("§ No Users Yet") in the planning guide (§9.2), and nothing else in AGENTS.md cites the section. Older plans that say "AGENTS.md § No Users Yet" describe the rule as it was when they were written; they aren't edited.

### 9.2 Proposed planning-guide text

Tier 2's paragraph after the five path rules becomes:

> A tier-2 plan that changes a versioned file (the show zip, `rig.edn`, `recent.edn`) or the add-on API says, in its contract, whether a build before it would misread the change (AGENTS.md § Saved Files and Add-ons). If one would, the change raises the format or API number, and the contract shows an n−1 file or add-on, the reader or adapter that brings it to n, and the fixture test that opens it; if none would, it says why. A tier-2 plan that changes anything else (IDN or LSPS bytes, Pro DJ Link, the driver lifecycle, the safety stage) doesn't ask whether what was made before must still work: the answer is no. Either way its contract has two parts: a contract doc with EDN or byte examples, and a pin committed before the change (a byte test, a golden recorded first, or a round trip) for the behaviour it means to keep; where it means to change the output, it changes the pin in the same commit.

Rule 12 (c) becomes: "`persistent_test` and the add-on tests stay green, or the phase changes them on purpose; a change to a versioned file or the add-on API brings its n−1 reader and fixture (AGENTS.md § Saved Files and Add-ons)."

## 10. Lanes and merge order (optional: parallel agents)

| Lane | Branch | Owns (files, interfaces) | Focused tests | Merges after |
|---|---|---|---|---|
| files | `file-format-versions/p1` then `/p2` | `common/build_info.clj`, `state/file_format.clj`, `state/persistent.clj`, `state/rig_file.clj`, `state/rig_store.clj`, `state/rig_load.clj`, `state/recent_file.clj`, `events/handlers/menu.clj` (open/save), `events/core.clj` (`effect-load-project`), `app.clj` (`startup-show`), `views/components/rig_file_status.clj`, `resources/default-show/` | §8 P1, P2 | diagnostics/P1 |
| addons | `file-format-versions/p3` | `output/addons.clj`, `output/api.clj`, `test-resources/addons/`, `docs/OUTPUT_DRIVERS.md` | §8 P3 | files |
| effects | `file-format-versions/p4` | `animation/effects.clj`, `menu.clj`'s `prepare-open` (one notice line; merges after files) | §8 P4 | files |
| safety | `file-format-versions/p5` | `animation/safety.clj`, `safety_test`, `multi_engine_test` | §8 P5 | any; alone on its branch, `Safety-reviewed:` |
| rules | `file-format-versions/p6` | `AGENTS.md`, `.agents/rules/planning-guide.md`, `docs/CLJFX_STATE_MANAGEMENT.md` | `laser-show.comments-test`, the docs test | with files |

The integrator runs the gate once on the merged tree (`integrate` skill).

## Questions for the owner

**Q1. When the rule starts, and its words.** From the alpha on, a saved file or add-on that a build before it would misread gets a new format number and one reader from the previous number (§9.1). *A* ★ the §9.1 and §9.2 text as written, in force from the alpha's first tag; until then format 1 and API 1 can still change freely, so the plans still open before the alpha (MIDI `:device`, machine settings, grid addressing) need no reader. Costs nothing now. *B* in force from the day P1 merges: every format change between now and the alpha needs a reader, about one extra small fn and fixture per change. *C* your own wording. Blocks P6.

**Q2. A show made by a newer version.** Today an older version opens it, drops what it doesn't know, and Save writes the cut-down show over it. *A* ★ it opens, with a notice ("made by Laser Show 0.3.0, newer than this one; what this version doesn't know is left out, so Save is off for this file: use Save As"), and Save over that file is refused; the original stays whole. *B* refuse to open it at all: safest, but you can't look at a friend's newer show. *C* open it with editing locked (like the show lock): no lost work, more code across every editing handler. Blocks P2.

**Q3. A rig file made by a newer version.** The rig holds your projectors and safety zones. *A* ★ used, read-only (changes aren't saved, a banner says why), with every laser Off, so you turn each on knowingly; with safe-by-default P2, one whose zone this version can't see asks first. *B* used read-only with lasers as saved (what `0509bb12` removed did): a laser could start with a zone this version reads as the whole range. *C* not used: the rig starts empty, the file untouched. Blocks P2.

**Q4. An effect this version doesn't have** (from a newer version, or a removed effect). Today the cue plays without it, silently, so a mask or dimmer from a newer version is skipped and more light goes out. *A* ★ the cue (or laser calibration chain, or grid effect) that uses it plays dark, its status names the effect, and Open's notice lists the unknown effects. *B* skip it as today, but log it once and list it at Open: same light as today, now visible. Blocks P4.

**Q5. A safety zone with a key this version doesn't know** (safety stage: needs your yes). Today `{:blocked-areas […]}` (a typo, or a newer version's renamed key) reads as "no zone": the whole range. *A* ★ yes: that laser goes dark and its card says why ("A safety zone has keys this version doesn't know: :blocked-areas"); a zone with only `:limit` and `:blocked` is unchanged; `Safety-reviewed:` on the commit. *B* no: rely on Q3 (a newer rig's lasers start off) and leave `safety.clj` alone; a hand-edited typo still reads as the whole range. Blocks P5.

**Q6. How add-ons read a frame.** Today an add-on indexes each point as `[x y r g b]`, which locks the frame-copying plan's phase 6 (faster point type) out. *A* ★ replace: add `point-count`, `x`/`y`/`r`/`g`/`b` and `blanked-at?` to the API and remove the point indexes and point `blanked?` now, before API 1 freezes; the docs say the frame's type isn't part of the API. *B* add the accessors but keep the indexes too: a third-party add-on that uses the indexes breaks at phase 6 anyway. Blocks P3.

Reply all ★, or name the ids you'd change.
