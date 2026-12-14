# File format versions: contract

**Status:** Proposed (2026-12-13)   **Last verified against:** ae55a75c

Written for every ★ in `00-plan.md`'s questions. Where a non-★ answer changes a row, the row says so. Format numbers below 1 never exist; format 1 is what P1 writes.

## 1. The stamp

### 1.1 Where it is

```clojure
;; project-metadata.edn in a show zip (other keys as today: :config :timing :grid)
{:file/format 1
 :file/written-by "0.1.0"
 :config {…} :timing {:bpm 120.0} :grid {:size [8 4] :column-targets {}}}

;; resources/default-show/project-metadata.edn: no :file/written-by, so a VERSION bump
;; doesn't make persistent-test/default-show-round-trips-test red
{:file/format 1 :config {…} :timing {…} :grid {…}}

;; rig.edn (after rig-store/header's two comment lines)
{:file/format 1
 :file/written-by "0.1.0"
 :projectors {…} :virtual-projectors {…} :rig {…} :chains {:projector-effects {…}} :zone-groups {…}}

;; recent.edn
{:file/format 1 :file/written-by "0.1.0" :projects ["/Users/me/LaserShowProjects/club.zip"]}
```

Each key is outside every state path in `domains/document-paths` (`state/domains.clj:467-480`), so `replace-document` and `apply-rig-document` never read it. The stamp is read first, leniently (`{:default tagged-literal}`), so a file whose other content this build can't parse still says which format it is.

### 1.2 `file-format/status` (pure)

With `formats` at P1: `{:show {:current 1 :upgrades {} :since {1 "0.1.0"}}}` (the same for `:rig` and `:recent`). Rows 6–7 show a future build at format 3, `:upgrades {2 f}`, `:since {1 "0.1.0" 2 "0.3.0" 3 "0.5.0"}`.

| # | stamp | current | → status |
|---|---|---|---|
| 1 | `{:file/format 1 :file/written-by "0.1.0"}` | 1 | `{:status :current}` |
| 2 | `{:file/format 2 :file/written-by "0.3.0"}` | 1 | `{:status :newer :format 2 :written-by "0.3.0"}` |
| 3 | `{}`, or the file isn't a map | 1 | `{:status :unstamped}` |
| 4 | `{:file/format "1"}`, `1.0`, `##NaN`, `0`, `-1`, `nil` | 1 | `{:status :unstamped}` |
| 5 | `{:file/format 2}` (no `written-by`) | 1 | `{:status :newer :format 2 :written-by nil}` |
| 6 | `{:file/format 2 :file/written-by "0.4.1"}` | 3 | `{:status :older :format 2 :written-by "0.4.1"}`, read through `(f doc)` |
| 7 | `{:file/format 1 :file/written-by "0.2.0"}` | 3 | `{:status :too-old :format 1 :written-by "0.2.0" :steps-in "0.3.0"}` (`:since` of format 2) |

Invariants: `:file/format` counts only as a positive integer (`pos-int?`); `:older` exists only for `current − 1` and only when `:upgrades` has that key; a status never depends on `:file/written-by` (which is `"dev"` for a file a checkout or a test wrote: diagnostics/P1's `build-info/version` off the jar).

### 1.3 What each file does with each status

| status | show (`persistent/open-result`) | rig (`rig-store/read!`) | recent (`recent-file/read-file`) |
|---|---|---|---|
| `:current` | read as today | `{:status :ok :doc}` | `{:projects […]}` |
| `:older` | upgraded, then read; the next Save writes the current format | upgraded, `{:status :ok :doc}`; the next autosave writes the current format (`.bak` keeps the old) | upgraded |
| `:newer` | read; if a member or shape fails, `{:refused newer-text}`; else contents, and `[:project :newer-file]` set | `{:status :newer :doc}` (the doc when it passes `valid-rig-document?`, else none); never kept aside, no backup used | `{:projects […] :newer? true}` |
| `:unstamped` | `{:refused …}` | unreadable path: kept aside, backup tried, notice with the reason | `{:projects []}`, logged; the next remember writes over it |
| `:too-old` | `{:refused …}` | unreadable path, with the reason | `{:projects []}` |

## 2. Texts

| When | Where | Text |
|---|---|---|
| show `:unstamped` | open notice (`:file/project-load-failed` `:reason`), `startup-show` notice | `Could not open club.zip: it has no format number, so it wasn't saved by Laser Show 0.1.0 or later.` |
| show `:too-old` | the same | `Could not open club.zip: it was saved by Laser Show 0.2.0 in an older format. Open it in Laser Show 0.3.0 or later and save it, then open it here.` |
| show `:newer`, unreadable | the same | `Could not open club.zip: it was saved by Laser Show 0.3.0, a newer version (format 2; this one reads format 1).` |
| show `:newer`, opened (Q2 A) | `[:ui :notice]`, `:warning` | `club.zip was saved by Laser Show 0.3.0, a newer version. What this version doesn't know is left out, so Save can't write over it: use Save As to keep a copy.` |
| Save over it | `:file/save-failed` `:reason` | `Could not save club.zip: it was saved by a newer version. Use Save As.` |
| rig `:newer` (Q3 A) | banner (`rig_file_status.clj`) | `This rig file was saved by Laser Show 0.3.0, a newer version. It is used with every laser off, and changes here aren't saved.` |
| rig `:unstamped` / `:too-old` | the rig's notice (`unreadable-notice`) | today's text, with `Your rig file has no format number` / `Your rig file is in an older format (Laser Show 0.2.0)` in place of `Your rig file couldn't be read` |
| add-on `:api` missing | Settings → Add-ons | `Bad laser-show-addon.edn in acme-nova.jar: :api must be the output API it was built for (1)` |
| add-on `:api 2` | the same | `Built for output API 2; this app has API 1` |
| unknown effects (Q4) | Open's notice, `:warning` | `This show uses effects this version doesn't have: :acme/mask, :strobe-x. Cues with them stay dark.` (B: `… are skipped.`) |
| unknown zone key (Q5) | the card's `[:safety id]` error | `A safety zone has keys this version doesn't know: :blocked-areas` |

`0.1.0`, `0.3.0` stand for `build-info/version` and a file's `:file/written-by`; a missing `written-by` reads "a newer version", and `"dev"` (a file a checkout wrote) reads "a development build".

## 3. Add-on API 1

### 3.1 Descriptor

```clojure
{:id :acme/nova-bridge
 :name "Acme Nova output"
 :version "0.3.0"
 :api 1                                    ; required: laser-show.output.api/api-version it was built for
 :drivers [acme.nova.driver/driver]}
```

| `:api` | app API 1, `supported-apis #{1}` | → |
|---|---|---|
| `1` | | loads |
| absent, `nil`, `"1"`, `1.0` | | failed: `:api must be the output API it was built for (1)` |
| `2` | | failed: `Built for output API 2; this app has API 1`; nothing required |
| a later app at API 2, `supported-apis #{1 2}`, `:api 1` | | loads through API 1's adapter (§9.1 of the plan) |

The check goes after `:id` and before `:drivers` (its place in `7a1f115d^`), so §4.6's order table gets its row back. A driver map has no `:api` (one place, the descriptor).

### 3.2 Frame accessors (Q6 A)

```clojure
(def frame [[0.0 0.5 1.0 0.0 0.0] [0.1 -0.2 0 0 0]])   ; today's internal frame; a long can reach a driver (C-1)
```

| call | → |
|---|---|
| `(api/point-count frame)` | `2` |
| `(api/x frame 0)`, `(api/y frame 0)` | `0.0`, `0.5` |
| `(api/r frame 0)`, `(api/g frame 0)`, `(api/b frame 0)` | `1.0`, `0.0`, `0.0` |
| `(api/r frame 1)` | `0.0` (a double, from the long `0`) |
| `(api/blanked-at? frame 1)`, `(api/blanked-at? frame 0)` | `true`, `false` |
| `(api/x frame 2)` | throws `IndexOutOfBoundsException` |
| `(api/encode-points! layout buf frame 0 2)`, `(api/cut-frame frame 1)` | as today |

Removed from the API: `X Y R G B`, `blanked?` of a point. Kept: `compile-layout`, `bytes-per-point`, `encode-points!`, `scale-xy`, `scale-color`, `scan-duration-us`, `cut-frame`, `log`.

C-1 (`docs/OUTPUT_DRIVERS.md:139`) becomes: "A driver only gets frames that went through the safety zone and the cleaning step: finite values, either no points or at least two with a dark first point. Values are **not** guaranteed to be in range, so clamp them (the point encoder does). A frame is opaque: read it only with `laser-show.output.api` (`point-count`, `x` `y` `r` `g` `b`, `blanked-at?`, `encode-points!`, `cut-frame`). Its Clojure type can change in any release without a new API number." §1.1 drops "A frame is a vector of points" for the same words. `:12`'s "has no version number" sentence becomes "This is output API 1 (`laser-show.output.api/api-version`); a change that breaks an API 1 add-on raises it, and the app keeps loading API 1 add-ons (AGENTS.md § Saved Files and Add-ons)."

Accessor cost on the streaming thread (one per projector, at the driver's frame rate): one `nth` of the frame and one of the point, plus a `double` cast; *unverified*, and the encoder path, which every built-in and the sample driver use, doesn't change.

## 4. Safety zone keys (Q5 A; safety stage)

| zone | `safety/normalize` → |
|---|---|
| `nil` | `default-safety` (unchanged) |
| `{:limit [-0.5 -0.5 0.5 0.5]}` | `{:limit [-0.5 -0.5 0.5 0.5] :blocked []}` (unchanged) |
| `{:blocked [[0 0 1 1]]}` | `{:limit [-1.0 -1.0 1.0 1.0] :blocked [[0.0 0.0 1.0 1.0]]}` (unchanged) |
| `{:blocked-areas [[0 0 1 1]]}` | throws `A safety zone has keys this version doesn't know: :blocked-areas` (`::unreadable`) |
| `{:limit [-1 -1 1 1] :blocked [] :mask :audience}` | throws, naming `:mask` |

Through `guard-safety` (`backend/multi_engine.clj:93-103`) a throw sends `[]`; `rig-file/readable-zone` gives `::unreadable`, so Set up rig lists the laser under `:unreadable`. Invariant: the new clause only adds throws; every zone that normalized before normalizes to the same value. No limit, `edge-dwell`, stage order or expected value changes.

## 5. Unknown effects (Q4)

```clojure
{:effects [{:id #uuid "…01" :effect-id :scale :params {:x 0.5 :y 0.5}}
           {:id #uuid "…02" :effect-id :acme/mask :params {}}]}   ; :acme/mask not registered
```

| chain | A ★ | B |
|---|---|---|
| the one above, through `apply-effect-chain` | `[]` | the frame scaled, mask skipped (today) |
| `{:effects [{:effect-id :scale …}]}` | scaled (unchanged) | the same |
| a disabled unknown effect (`:enabled? false`) | as if it weren't there (unchanged: `item-enabled?` is checked first) | the same |
| a laser's calibration chain with an unknown effect (`multi_engine.clj:67-78`) | that laser dark | effect skipped, `[:calibration id]` "… skipped" |

Either way: `output-errors/report! [:effect <instance id>] "Unknown effect :acme/mask"` (WARN the first time, then at most every 10 s); `effects/unknown-effect-ids` on Open's chains → `#{:acme/mask}` for the notice. Invariant (A): an unknown effect never lets more light out than the chain would make with it removed.

## 6. Pins (committed before each change)

- P1: the round trips in `00-plan.md` §8 run green on the old code, then on the new with only the stamp added; `default-show-round-trips-test` changes in the commit that re-exports the resource.
- P3: `addons-test/loads-driver-from-jar-test` and `addon-driver-runs-on-the-streaming-thread-test` record the `udp` driver's datagrams before the fixture moves to the accessors; they must match after.
- P4: a contact sheet of a show with no unknown effect, before and after: identical.
- P5: `safety-test/normalize-test`, `normalize-never-widens-test`, `malformed-zone-throws-test` and `multi-engine-test/unreadable-safety-fails-closed-test` unchanged and green before and after.
