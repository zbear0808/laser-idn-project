# Contract: one audience switch, and when a laser may emit (safe-by-default)

**Status:** Proposed (2026-12-03)   **Last verified against:** 426648c2
The frozen part of `00-plan.md`: what P5 converts in saved files, the pins committed before it, and the "may this laser emit now?" rules P2 and P3 enforce. Paths are under `src/laser_show/` unless they start with `test/`.

## 0. The question for the owner

**"Must files, add-ons or bridges made before this change still work?"** ★ **Yes.** The ★ answer assumes:
- Every project zip and `rig.edn` written before opens, routes exactly as before (D-22), and keeps every laser's On as it was saved.
- The only conversion on load: a laser or virtual projector listing Crowd Scanning or Graphics without its mark gets the mark (it only holds light back: vibes count more lasers as the audience), and a show without Crowd Scanning gets its definition (a name and a colour; definitions route nothing).
- A file written after opens in a build before with the same routing and the same or stricter audience gating, because both keys are written together.
- No add-on or bridge reads `:tags` or `:zone-groups`: the output driver API's driver map (`output/api.clj`, `api-version` at `:24`) carries neither, and IDN and LSPS carry no rig data. **No version goes up**: `rig-file/version` stays 1 (`state/rig_file.clj:21-24`), `api-version` and the LSPS version byte are untouched.

*If the owner answers No* (old files may change meaning): `tag-rows` could also add tag-only lasers to their group. That breaks D-22 and is not recommended (decision 2's otherwise).

## 1. Where the keys are saved

| Key | Owner | Saved in | Read by |
|---|---|---|---|
| `[:projectors id :tags]` (a set; an old file may hold a vector, `events/handlers/projector.clj:570`) | rig | `rig.edn` `:projectors`; the zip's `hardware.edn` keeps a copy, read only to match a show onto this rig (`state/persistent.clj:78-82`, D-30) | vibes (`vibes/library.clj:77-80`; from P1 `rig/audience?`), the inspector |
| `[:projectors id :zone-groups]` (custom group ids, `state/domains.clj:360-361`) | rig | the same | routing (`routing/rig.clj:270-284`, `:338-351`); from P1 vibes too |
| `[:virtual-projectors id :tags]`, `:zone-groups` | rig | the same | vibes (`vibes/library.clj:82-88`) |
| `[:projectors id :enabled?]`, `[:projectors id :safety]` | rig | the same | `output-runtime/wanted` (`backend/output_runtime.clj:56-69`), the safety stage |
| `[:zone-groups :crowd]`, `[:zone-groups :graphics]` (definitions) | show | the zip's `hardware.edn` `:zone-groups` (`persistent.clj:81`); `rig.edn` `:zone-groups`, the rig's group copy (`rig_file.clj:46-56`, `:70-78`) | names, colours, the pickers (`rig/known-ref?`, `routing/rig.clj:138-144`) |

## 2. The old files: the fixture

`test/laser_show/state/audience_files.edn` (**NEW**) holds a `rig.edn` and a project zip's files, written as a build at 426648c2 writes them. One rig covers every case: (a) the box only, (b) the group only, (c) both, (d) neither, and the Graphics pair.

```clojure
{"rig.edn"
 {:rig-file/version 1
  :projectors
  {:a {:name "Truss A" :host "10.0.0.11" :port 7255 :service-id 0 :stable-id [:host "10.0.0.11" 0]
       :enabled? true :exclude-from-all? true :zone-groups [] :tags #{:crowd-scanning}
       :safety {:limit [-0.8 -0.2 0.8 0.6] :blocked []}}                          ; (a) the box only
   :b {:name "Truss B" :host "10.0.0.12" :port 7255 :service-id 0 :stable-id [:host "10.0.0.12" 0]
       :enabled? true :exclude-from-all? false :zone-groups [:crowd] :tags #{}}   ; (b) the group only, in All, zone never set
   :c {:name "Truss C" :host "10.0.0.13" :port 7255 :service-id 0 :stable-id [:host "10.0.0.13" 0]
       :enabled? true :exclude-from-all? true :zone-groups [:crowd] :tags [:crowd-scanning]
       :safety {:limit [-0.7 0.0 0.7 0.7] :blocked [[-0.1 0.0 0.1 0.2]]}}         ; (c) both, the tags an old vector
   :d {:name "Stage D" :host "10.0.0.14" :port 7255 :service-id 0 :stable-id [:host "10.0.0.14" 0]
       :enabled? true :exclude-from-all? false :zone-groups [] :tags #{}}         ; (d) neither, zone never set
   :e {:name "Gfx E" :host "10.0.0.15" :port 7255 :service-id 0 :stable-id [:host "10.0.0.15" 0]
       :enabled? false :exclude-from-all? false :zone-groups [:graphics] :tags #{}}   ; Graphics, the group only
   :f {:name "Stage F" :host "10.0.0.16" :port 7255 :service-id 0 :stable-id [:host "10.0.0.16" 0]
       :enabled? true :exclude-from-all? false :zone-groups [] :tags #{:graphics}}    ; Graphics, the box only
  :virtual-projectors {:vb {:name "D upper" :parent-projector-id :d :zone-groups [:crowd] :tags #{}}} ; a virtual projector, the group only
  :rig {:order [:a :b :c :d :e :f] :middle :split :split-width 0.75}
  :chains {:projector-effects {}}
  :zone-groups {:crowd {:id :crowd :name "Crowd Scanning" :description "Audience scanning projectors" :color "#E67E22"}
                :graphics {:id :graphics :name "Graphics" :description "Graphics-specific projectors" :color "#9B59B6"}}}
 "show"
 {"project-metadata.edn" {:config {}}
  "hardware.edn" {:projectors {}            ; filled by the test with the rig's six and :vb, as a show saved
                  :virtual-projectors {}    ; on this rig holds them (legacy-shows-test/show-file does the same)
                  :rig {:order [:a :b :c :d :e :f]}
                  :zone-groups {:graphics {:id :graphics :name "Graphics" :color "#9B59B6"}}} ; Crowd Scanning deleted in an old build
  "content.edn" {:chains {:cue-chains {[0 0] {:target :crowd :items [{:type :preset :preset-id :circle}]}
                                       [1 0] {:target :all :items [{:type :preset :preset-id :circle}]}
                                       [2 0] {:target :graphics :items [{:type :preset :preset-id :circle}]}}}}}}
```

What a build at 426648c2 makes of it (the golden, §4): E (on, not excluded, in order) is `[:b :d :f]`, so `rig/ref-entries` gives `:crowd [[:b nil nil] [:c nil nil]]`, `:graphics []` (`:e` is off) and `:all [[:b nil nil] [:d nil nil] [:f nil nil]]`; `library/audience-groups` is `#{:crowd :auto.laser/a :auto.laser/c}`. Cue `[1 0]` on All reaches `:b`, which is in Crowd Scanning, and a vibe that doesn't allow the audience still plays it: RS-1.

## 3. The conversion, and what is written after

`migration/tag-rows` [outputs] (**NEW**, `state/migration.clj`): each output (projector or virtual projector) that lists a tag's group (`rig/tag-groups`: `:crowd` → `:crowd-scanning`, `:graphics` → `:graphics`) without the tag gets the tag, its `:tags` made a set. Nothing else, and the map comes back `identical?` when nothing needs it. It runs on `rig.edn` at start (`rig-file/apply-rig-document`, `rig_file.clj:533-549`, from `app.clj:192`) and on a show's `hardware.edn` before Set up rig and Import, after `migration/zones-z2-rig` (`rig_file.clj:296`, `:446`). Open never runs it on this rig (D-30).

| Output | Before | After `tag-rows` | Why |
|---|---|---|---|
| `:a` | the box only | unchanged | routes as before (D-22, decision 2); the check lists `:audience-split` with **Put it in** |
| `:b` | the group only | `:tags #{:crowd-scanning}` | the safer reading (decision 2); already counted as the audience from P1 |
| `:c` | both (a vector) | unchanged (`identical?`) | a writer that touches it writes a set |
| `:d` | neither | unchanged | |
| `:e` | Graphics, the group only | `:tags #{:graphics}` | the pair agrees; nothing reads this tag |
| `:f` | Graphics, the box only | unchanged | routes as before; the check lists `:graphics-split` |
| `:vb` | the group only | `:tags #{:crowd-scanning}` | as `:b` |

`migration/crowd-group` [state] (**NEW**): a show whose `:zone-groups` has no `:crowd` gets `{:id :crowd :name "Crowd Scanning" :description "Lasers set to Scans the audience" :color "#E67E22"}`. It runs in `persistent/apply-loaded-project` after `retired-keys`, before `mark-clean` (`persistent.clj:383-388`), so the show isn't unsaved for it. New Project's starter has it already (`domains.clj:445-449`).

**After the conversion** (the fixture rig loaded by P5): `rig/ref-entries` is unchanged, entry for entry; `audience-groups` is `#{:crowd :all :auto/left :auto/odd :auto.laser/a :auto.laser/b :auto.laser/c}` (P1 already gave this: `:b` is in All, and E's Left and Odd hold it), so cue `[1 0]` is an audience cue; the show's `:zone-groups` holds Crowd Scanning again.

**Written after P5.** Every writer sets both keys together (`00-plan.md` §7's switch table):

```clojure
;; ticking Scans the audience on :d, or :d's cell in the Crowd Scanning row
{:name "Stage D" … :zone-groups [:crowd] :tags #{:crowd-scanning}}
;; unticking either on :c
{:name "Truss C" … :zone-groups [] :tags #{}}
;; :a, untouched since the file was loaded: as it was
{:name "Truss A" … :zone-groups [] :tags #{:crowd-scanning}}
```

A build at 426648c2 opening a file written after reads both keys as it always did: the same routing, and gating that is the same or stricter.

**Never:** `tag-rows` and `crowd-group` remove no tag, membership or definition, and touch no `:enabled?`, `:exclude-from-all?`, `:safety`, cue target or order. **Idempotent:** `(tag-rows (tag-rows x))` is `identical?` to `(tag-rows x)`; `(crowd-group (crowd-group s))` is `identical?` to `(crowd-group s)`.

## 4. The pins, committed before the change

The first commit of P1, green on 426648c2 before any code changes:
- `test/laser_show/state/audience_files.edn` (§2) and `test/laser_show/state/audience_golden.edn` (**NEW**), written once by `record-golden!` in the test namespace: `{:refs <rig/ref-entries after apply-rig-document> :set-up-refs <after rig-file/set-up-from-show of the show onto an empty rig> :import-refs <after rig-file/import-new-lasers onto a rig holding :a only> :audience <library/audience-groups>}`. Before the set-up and import routing is taken, each laser brought in gets back the `:enabled?` the show had, at the base and in every phase, so P2's Off (decision 6, pinned by its own test) doesn't move this pin. No later phase regenerates it.
- `laser-show.state.audience-files-test/old-files-route-as-before-test`: the three `:refs` equal the golden's, in every phase.
- `laser-show.state.audience-files-test/audience-only-grows-test`: the golden's `:audience` is a subset of `audience-groups` now.
- `laser-show.state.audience-files-test/rig-file-round-trip-test`: the rig paths of `rig-document` (`:projectors`, `:virtual-projectors`, `:rig`, `:chains`; `rig_file.clj:26-30`) for the loaded rig equal the file's (from P5, the file's after one `tag-rows`). The group copy is left out: its definitions are the show's (`rig_file.clj:46-56`).
- With P5: `laser-show.state.migration-test/tag-rows-test` (the table above), `tag-rows-is-idempotent-test`, `crowd-group-test`. `persistent-test`, `migration-test`, `routing.legacy-shows-test` (`test/laser_show/routing/legacy_shows_test.clj:43-53`: its Crowd laser has both keys, its Graphics lasers the group only, and its rig is built in the test, so nothing converts it) and `rig-file-test` stay green.

## 5. May this laser emit now?

"Holds back" means the row keeps light from starting or adds a question; none of the rows lets light reach somewhere new without the user's own click. The show lock refuses rows 3–14 while it is on (`events/show_lock.clj:51-64`), as today.

| # | A laser becomes On by | Dispatched from | Today | After | Kind | Decision |
|---|---|---|---|---|---|---|
| 1 | A scan finds a new output | `:projectors/scan-complete` (`projector.clj:228-275`) | Off (`:170`, `:188`) | Off | — | — |
| 2 | A scan finds a known unit at a new address | `routing/rig.clj:785-789` | keeps its On, so it emits at the new address while streaming | the same: it is the same unit | unchanged | — |
| 3 | **Add Manual…** | `add_projector_manual.clj:153` → `projector.clj:433-445`, `:345-390` | On (`:379`, `:389`); emits at once while streaming, across its whole range | Off | holds back | 4 (01 Q2) |
| 4 | The card's On, zone set | `rig_strip.clj:191-193` → `projector.clj:545-554` | On at once | On at once | unchanged | — |
| 5 | **The card's On, zone never set** | the same | On at once, the whole range, nothing asked | asks, streaming or not; its Allow turns it on and records the whole range as its zone | holds back | 5 (01 Q1, 05 Q2) |
| 6 | Turn on every output of … | `rig_strip.clj:357-363` → `projector.clj:294-316` | every output On at once | as 4 and 5, in one question | holds back | 5 |
| 7 | `:projectors/toggle-enabled`, `:projectors/set-service-enabled` | tests only (`projector.clj:319-329`, `:530-538`) | On at once | as 4 and 5 | holds back | 5 |
| 8 | `:projectors/update-settings` with `:enabled?` | no view (`projector.clj:475-508`) | On | ignored, as `:driver` is | holds back | — |
| 9 | **Import n new lasers…** | `rig_report.clj:259-261` → `rig.clj:266-275` | as the show had them (Q-ZR-8 A): On, at the show's addresses and with its zones; emits at once while streaming | Off, with the show's zones and calibration; a notice names them | holds back | 6 (reopens Q-ZR-8) |
| 10 | **Set up rig** | `rig_report.clj:80` → `rig.clj:207-219` | the show's lasers On; asks only for a laser already outputting whose zone grows, and none is on when it asks | a laser that comes in: Off; one already here keeps its On; asks (P3) if it would grow a live zone, unmark an audience laser or put one back in All | holds back | 6 |
| 11 | Use the show's for … | `rig_report.clj:205` → `rig.clj:283-322` | On unchanged; asks if a live zone grows (D-28) | the same | unchanged | — |
| 12 | **Undo or Redo** that turns a laser on, or brings back a removed laser that was on | `title_bar.clj:118`, ⌘Z → `history.clj:184-211` | silent; emits at once while streaming | asks while streaming; with Stream off it restores and the line says so | holds back | 7 (08 Q1) |
| 13 | Undo or Redo that grows a live zone | the same | asks (D-28) | the same question, word for word | unchanged | — |
| 14 | Undo or Redo that unmarks an audience laser or puts it back in All | the same | silent | asks, streaming or not | holds back | 7 |
| 15 | Open | `menu.clj:222-248` | the rig stays as it is (D-30) | the same; an old show gets Crowd Scanning's definition | unchanged | 1 |
| 16 | New | `persistent.clj:391-406` | the rig stays | the same | unchanged | — |
| 17 | Start-up | `app.clj:179-203` | `rig.edn`'s On kept; nothing emits until Stream | the same; `tag-rows` marks group-only lasers | holds back (gating) | 2 |
| 18 | Stream on | `connection.clj:15-20` | every On laser emits | the same (dark-means-dark owns what may light again after a Stop) | unchanged | — |
| 19 | A projector map with no `:enabled?` | a hand-edited file | counts as On (`routing/rig.clj:41-44`, `output_runtime.clj:65`) | the same (`00-plan.md` Later work) | unchanged | — |

Where light *goes* also changes in P5, by the user's own click only: ticking Scans the audience now puts the laser in Crowd Scanning, so cues sent there start to draw on it (decision 1), and ticking Graphics puts it in the Graphics group (decision 3). No load does that (decision 2).

## 6. The questions' protocol

Every question is `guard/ask-review` (`events/safety_guard.clj:317-337`). Its Allow comes back through `:ui/confirm` (`events/handlers/ui.clj:96-118`) as `{:event/type <the asking event's type> :review-id n :confirmed? true}`; `:confirmed? true` without the open question's `:review-id` asks again, and an Allow applies only while `guard/review-answer` (`:339-357`) isn't stale and what it asked about is the same.

```clojure
;; P2, one laser
[:ui :dialogs :confirm :safety-review]
{:id 12 :geometry 0 :intent {:event/type :projectors/set-enabled :projector-id :s1 :enabled? true}}
;; P2, several outputs: the never-set ones are :zones' keys, so their versions are kept
{:id 13 :intent {:event/type :projectors/enable-all-by-ip :address "10.0.0.5"} :zones {:h1 nil} :geometries {:h1 0}}
;; P3, an Undo that only grows a live zone: today's record, unchanged (history-handlers-test :862-865)
{:id 14 :intent {:event/type :edit/undo} :zones {:p1 {:limit [-0.5 -0.5 0.5 0.5] :blocked []}} :geometries {:p1 3}}
;; P3, any other Undo or Redo
{:id 15 :intent {:event/type :edit/undo
                 :changes {:starting [:s2] :growing [] :unmarked [] :rejoined [] :audience-growing []}}
 :zones {:s2 {:limit [-0.5 -0.5 0.5 0.5] :blocked []}} :geometries {:s2 4}}
```
