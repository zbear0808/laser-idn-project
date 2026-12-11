# Contract: one audience switch, and when a laser may emit (safe-by-default)

**Status:** Proposed (rewritten 2026-12-11 for No Users Yet; needs the owner's review)   **Last verified against:** 426648c2
The frozen part of `00-plan.md`: what P5 writes in saved files, the pin committed before P1, and the "may this laser emit now?" rules P2 and P3 enforce. Paths are under `src/laser_show/` unless they start with `test/`.

## 0. Old files

Nothing made before this change has to keep working (AGENTS.md § No Users Yet; the owner, 2026-12-09), so this contract doesn't ask. P5 changes what the writers save outright:
- No load converts anything. A `rig.edn` or a project zip opens as it was saved: no tag is added, no membership, no group definition. There is no `tag-rows` or `crowd-group` migration, and no old-files fixture or test.
- From P5 every writer sets both keys together (§3), so a laser whose two keys disagree is one a person edited by hand, or one saved before P5 and not touched since. P1's reading (either key makes a laser an audience laser, `00-plan.md` §4) protects it, and the check (P4) lists it.
- It is written for decision 1 A (`00-plan.md`). With 1 B, §3's two keys become one (membership), and §3's table loses its `:audience-split` rows.
- No version goes up: `rig-file/version` (`state/rig_file.clj:21-24`), `api-version` (`output/api.clj:24`) and the LSPS version byte are untouched. No add-on or bridge reads `:tags` or `:zone-groups`: the output driver API's driver map carries neither, and IDN and LSPS carry no rig data.

## 1. Where the keys are saved

| Key | Owner | Saved in | Read by |
|---|---|---|---|
| `[:projectors id :tags]` (a set; `events/handlers/projector.clj:570` also reads a vector) | rig | `rig.edn` `:projectors`; the zip's `hardware.edn` keeps a copy, read only to match a show onto this rig (`state/persistent.clj:78-82`, D-30) | vibes (`vibes/library.clj:77-80`; from P1 `rig/audience?`), the inspector |
| `[:projectors id :zone-groups]` (custom group ids, `state/domains.clj:360-361`) | rig | the same | routing (`routing/rig.clj:270-284`, `:338-351`); from P1 vibes too |
| `[:virtual-projectors id :tags]`, `:zone-groups` | rig | the same | vibes (`vibes/library.clj:82-88`) |
| `[:projectors id :enabled?]`, `[:projectors id :safety]` | rig | the same | `output-runtime/wanted` (`backend/output_runtime.clj:56-69`), the safety stage |
| `[:zone-groups :crowd]`, `[:zone-groups :graphics]` (definitions) | show | the zip's `hardware.edn` `:zone-groups` (`persistent.clj:81`); `rig.edn` `:zone-groups`, the rig's group copy (`rig_file.clj:46-56`, `:70-78`) | names, colours, the pickers (`rig/known-ref?`, `routing/rig.clj:138-144`) |

## 2. The pin's fixture

`test/laser_show/state/audience_rig.edn` (**NEW**) holds a `rig.edn` and a project zip's files in today's shape. They aren't old files: today's two switches have separate writers (`projector.clj:568-580`, `:620-628`), so today's UI makes every case here. One rig covers them all: (a) the box only, (b) the group only, (c) both, (d) neither, and the Graphics pair.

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
       :safety {:limit [-0.7 0.0 0.7 0.7] :blocked [[-0.1 0.0 0.1 0.2]]}}         ; (c) both, the tags a vector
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
                  :virtual-projectors {}    ; on this rig holds them (laser-show.test-support.rig-shows/show-file does the same)
                  :rig {:order [:a :b :c :d :e :f]}
                  :zone-groups {:crowd {:id :crowd :name "Crowd Scanning" :color "#E67E22"}
                                :graphics {:id :graphics :name "Graphics" :color "#9B59B6"}}}
  "content.edn" {:chains {:cue-chains {[0 0] {:target :crowd :items [{:type :preset :preset-id :circle}]}
                                       [1 0] {:target :all :items [{:type :preset :preset-id :circle}]}
                                       [2 0] {:target :graphics :items [{:type :preset :preset-id :circle}]}}}}}}
```

What today's code makes of it (the golden, §4, recorded on P1's base): E (on, not excluded, in order) is `[:b :d :f]`, so `rig/ref-entries` gives `:crowd [[:b nil nil] [:c nil nil]]`, `:graphics []` (`:e` is off) and `:all [[:b nil nil] [:d nil nil] [:f nil nil]]`; `library/audience-groups` is `#{:crowd :auto.laser/a :auto.laser/c}`. Cue `[1 0]` on All reaches `:b`, which is in Crowd Scanning, and a vibe that doesn't allow the audience still plays it: RS-1.

## 3. What P5 writes, and what a file opens as

**On load, nothing changes.** The fixture rig loaded at any phase is the file's, key for key (`rig-file-round-trip-test`, §4). From P1, `rig/audience?` reads either key, so:

| Output | Saved | `rig/audience?` (P1) | The check (P4) |
|---|---|---|---|
| `:a` | the box only | true | `:audience-split` with **Put it in** |
| `:b` | the group only | true | `:audience-split` with **Set it** |
| `:c` | both (a vector) | true | – |
| `:d` | neither | false | – |
| `:e` | Graphics, the group only | false | – |
| `:f` | Graphics, the box only | false | `:graphics-split` |
| `:vb` | the group only | true | – (the check reads `:projectors`) |

After P1, `audience-groups` is `#{:crowd :all :auto/left :auto/odd :auto.laser/a :auto.laser/b :auto.laser/c}` (`:b` is in All, and E's Left and Odd hold it), so cue `[1 0]` is an audience cue. `rig/ref-entries` is the golden's, entry for entry, in every phase: routing reads membership only, and no phase changes it on load.

**Crowd Scanning's definition.** New Project's starter has it (`domains.clj:445-449`), and from P5 nothing deletes it. A show without it (saved before P5 after a delete, or hand-edited) opens as saved, with no definition added. Gating doesn't read the definition: `rig/audience?` reads each laser's own keys.

**Written from P5.** Every writer sets both keys together (`00-plan.md` §7's switch table):

```clojure
;; ticking Scans the audience on :d, or :d's cell in the Crowd Scanning row
{:name "Stage D" … :zone-groups [:crowd] :tags #{:crowd-scanning}}
;; unticking either on :c
{:name "Truss C" … :zone-groups [] :tags #{}}
;; :a, untouched since the file was loaded: as it was
{:name "Truss A" … :zone-groups [] :tags #{:crowd-scanning}}
```

**Never:** no load adds or removes a tag, a membership or a definition, or touches `:enabled?`, `:exclude-from-all?`, `:safety`, a cue target or the order.

## 4. The pin, committed before the change

The first commit of P1, green on P1's base before any code changes:
- `test/laser_show/state/audience_rig.edn` (§2) and `test/laser_show/state/audience_rig_golden.edn` (**NEW**), written once by `record-golden!` in the test namespace: `{:refs <rig/ref-entries after apply-rig-document> :set-up-refs <after rig-file/set-up-from-show of the show onto an empty rig> :import-refs <after rig-file/import-new-lasers onto a rig holding :a only> :audience <library/audience-groups>}`. Before the set-up and import routing is taken, each laser brought in gets back the `:enabled?` the show had, at the base and in every phase, so P2's Off (decision 6, pinned by its own test) doesn't move this pin. No later phase regenerates it.
- `laser-show.state.audience-rig-test/routing-is-kept-test`: the three `:refs` equal the golden's, in every phase.
- `laser-show.state.audience-rig-test/audience-only-grows-test`: the golden's `:audience` is a subset of `audience-groups` now.
- `laser-show.state.audience-rig-test/rig-file-round-trip-test`: the rig paths of `rig-document` (`:projectors`, `:virtual-projectors`, `:rig`, `:chains`; `rig_file.clj:26-30`) for the loaded rig equal the file's, in every phase. The group copy is left out: its definitions are the show's (`rig_file.clj:46-56`).
- `persistent-test`, `laser-show.routing.rig-shows-test` (its rig, `laser-show.test-support.rig-shows/rig-state`, is built in the test: its Crowd laser has both keys and its Graphics lasers the group only, and no phase changes a load, so it routes as recorded) and `rig-file-test` stay green.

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
| 15 | Open | `menu.clj:222-248` | the rig stays as it is (D-30) | the same | unchanged | — |
| 16 | New | `persistent.clj:391-406` | the rig stays | the same | unchanged | — |
| 17 | Start-up | `app.clj:179-203` | `rig.edn`'s On kept; nothing emits until Stream | the same; the file opens as saved | unchanged | — |
| 18 | Stream on | `connection.clj:15-20` | every On laser emits | the same (dark-means-dark owns what may light again after a Stop) | unchanged | — |
| 19 | A projector map with no `:enabled?` | a hand-edited file | counts as On (`routing/rig.clj:41-44`, `output_runtime.clj:65`) | the same (`00-plan.md` Later work) | unchanged | — |

Where light *goes* also changes in P5, by the user's own click only: ticking Scans the audience now puts the laser in Crowd Scanning, so cues sent there start to draw on it (decision 1), and ticking Graphics puts it in the Graphics group (decision 3). No load does that: a file opens as saved (§3).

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
