# Dark means dark: the contract

**Status:** Proposed (2026-12-03)   **Last verified against:** 426648c2
Part of [00-plan.md](00-plan.md). Paths are under `src/laser_show/` unless they start with `test/`. **NEW** marks what doesn't exist yet.

This is what each stop control does, and what may light after it, today and after the plan. It's frozen by the pin in §3: one test per row, committed first, asserting **Today**. Each phase then flips its rows to **After** in the same commit as the code.

## 1. Semantics

**Kind:**
- **pin**: the same before and after. The test never changes without a new decision.
- **tightening**: less light, or a slower way back. AGENTS.md lets that through, but a row that changes something you decided still needs your yes.
- **loosening**: a stop that stops less. It always needs your yes.

**Starts** means every way a cue or show starts: a grid click (Toggle on a cell not in play, Retrigger on any cell); a bound key, note or OSC address (`:trigger-cue`, its momentary press); HIT, ACCENT or FLASH; the Shows table's and bar's ▶ (`:shows/play`, `:shows/toggle-play`); a pad's show toggle (`:shows/toggle-run`); and the timeline editor's Play (`:timeline/play`, `:timeline/toggle-play`). All of them go through `cue-timing/activate-cue` (`animation/cue_timing.clj:336-351`).

**Whose yes each decision needs** (decisions are in 00-plan.md, Start here):
- **Your yes, because it changes something you answered or loosens a stop:**
  - 2: O4 C said no separate laser output button. This is Perform's BLACKOUT shown on every tab, but it's your call whether it counts.
  - 4 and 5: they change V2 A.
  - 6: a loosening, against D10 A's "a stop key that can't be hijacked".
- **Tightening, free under AGENTS.md, but asked because it changes what a control does:** 1, 3, 7 and 8. Decision 7 overrides S-Z1-3, which the zones plan chose, not you.
- **No safety change:** 9.

| Row | Input | Today: what lights after it | After | Kind · decision | Flips in | Test (`laser-show.events.dark-contract-test/…`) |
|---|---|---|---|---|---|---|
| R1 | ■, Space or Transport → Stop, while playing | nothing the show draws; the cues held for ▶ (`timing.clj:102-111`); a test pattern or Identify stays lit (`multi_engine.clj:205-211`) | the same, and the pattern and Identify go off | pin + tightening · 7 (S-Z1-3) | P2 | `r01-stop-test` |
| R2 | ▶, Space or Transport → Play, stopped, no BLACKOUT | every held cue | the same | pin | — | `r02-play-after-stop-test` |
| R3 | a start, stopped with cues held, no BLACKOUT | every held cue **and** the started one (`cue_timing.clj:350`) | the started one only; the held cues are let go (a show that timecode drives is stopped for its episode, as `grid.clj:67-75`). A Toggle click on a held cell stops it and lights nothing (unchanged) | tightening · 1 | P2 | `r03-start-after-stop-test` |
| R4 | Esc, main window, no learn waiting | as R1 while playing; nothing while stopped (the hidden item is disabled, `title_bar.clj:156-163`) | BLACKOUT on (R7's press), playing or not. Never off | tightening · 3 | P3 | `r04-escape-test` |
| R5 | Esc while a learn waits | the learn cancelled **and** R1 (`keyboard.clj:48-49`) | the learn cancelled, the key consumed, nothing else | **loosening** · 6 | P3 | `r05-escape-during-a-learn-test` |
| R6 | the toolbar BLACKOUT **NEW**: a press; while on, a hold | — (it doesn't exist) | as R7: the same state and the same gestures | new · 2 | P3 (added) | `r06-toolbar-blackout-test` |
| R7 | Perform's BLACKOUT pad, or its learned key or note | a press: the vibe's voices and FX cells off, the transport stopped, the grid cues and shows held, a pattern masked. A second press: R12 (`engine.clj:471-490`) | a press: the same dark, and the pattern and Identify off. While on, a tap: nothing but the notice. While on, a hold of 1 s, then its release: R12 | tightening · 5 (V2 A's "until pressed again") | P2 (pattern), P3 (hold) | `r07-blackout-pad-test` |
| R8 | a start during BLACKOUT | the started cue **and** every held cue; the vibe keys stay off (V2 A) | nothing. The start joins the held cues (dashed), and `:playing?` stays false | tightening · 4 (**changes V2 A**) | P2 | `r08-start-during-blackout-test` |
| R9 | ▶, Space or Transport → Play during BLACKOUT | every held cue (`timing.clj:78-83`) | nothing, and the notice | tightening · 4 | P2 | `r09-play-during-blackout-test` |
| R10 | HIT, ACCENT, FLASH or VIBE during BLACKOUT | nothing (`engine.clj:507`) | the same | pin (V2 A) | — | `r10-vibe-keys-during-blackout-test` |
| R11 | timecode or a CDJ takes a show over during BLACKOUT | with nothing held: the show lights (`install-chase`, `timing.clj:221-240`); with cues held: it waits held | it waits held, always | tightening · 4 | P2 | `r11-timecode-during-blackout-test` |
| R12 | what comes back with the light | everything held, and the vibe's bed and FX set, through the `:transport/play` it dispatches, which runs inline in the same turn (`engine.clj:476-484`, `events/core.clj:31-33`) | the same set (with starts that joined during BLACKOUT, without cells toggled off during it), by the same path. No test pattern comes back | pin (the set) · 5 (the gesture) | P3 (the hold) | `r12-restore-test` |
| R13 | the test pattern and Identify during BLACKOUT | the toggle turns the pattern on (masked dark), and it lights when the light comes back. Identify is taken and shows nothing for 3 s (`projector.clj:756-775`, `:934-943`) | the toggle only turns it off; Identify changes nothing; the buttons say why | tightening · 7 | P2 | `r13-test-pattern-test` |
| R14 | Stream's Stop | every stream closed, so no laser gets a frame; the cues keep their state; Stream lights what plays; it never asks (`connection.clj:22-26`) | the same (only its words change, P4) | pin · 9 | — | `r14-stream-stop-test` |
| R15 | any row above under SHOW LOCK | none refused (`show_lock.clj:9-11`, `:34-108`) | the same, `:vibe/blackout-on` and the hold included | pin | P3 (adds the new event) | `r15-show-lock-test` |
| R16 | File → New or Open during BLACKOUT (not under SHOW LOCK, which refuses both, `show_lock.clj:45`) | BLACKOUT off; nothing plays; the next start lights (`persistent.clj:317`) | BLACKOUT stays on; nothing plays; the next start waits held | tightening · 8 | P3 | `r16-new-and-open-test` |
| R17 | an old file's `{:type :blackout}` binding; a `{:type :stop-all}` one | both as R1 (`triggers.clj:172-173`) | `:blackout` as R4; `:stop-all` as R1 | tightening · 3 | P3 | `r17-saved-blackout-binding-test` |
| R18 | a hold on BLACKOUT that ends without its release (window focus lost, a device retired, the watchdog after 60 s) | — (a press records no hold) | the hold goes; BLACKOUT stays on | new · 5 | P3 | `r18-hold-without-release-test` |
| R19 | Undo or Redo while stopped or in BLACKOUT | the transport stays stopped; an emptied cell's intent goes, and none starts (`events/handlers/history.clj:124-144`) | the same | pin | — | `r19-undo-while-dark-test` |

**These hold today and after, and the tests check them:**
- Esc never turns BLACKOUT off (R4).
- Removing a cue never starts the transport (`cue_timing.clj:353-367`).
- Retrigger never opens a stopped transport; it only restarts the clocks (`timing.clj:113-120`). `r02-play-after-stop-test` pins it.
- The safety stage doesn't change: `projector-frame`, `guard-safety`, `engine-inputs` and the pattern's clamps stay as they are.
- During BLACKOUT, effect cells still switch, and a zone map pad still switches maps, so the map can be set before the light comes back (zones SQ-12). Neither lights anything on its own.

## 2. EDN, before and after

UUIDs are shortened (`#uuid "…a"`). `s1` is a show, and `tc` a show that follows timecode.

### 2.1 Stop, then a start (R1, R3)
```clojure
;; before: a cue and a show play; :p1 shows the test pattern
{:playback {:playing? true
            :active-cues {[0 0] {:run #uuid "…a"}
                          [:show s1] {:run #uuid "…b" :timeline? true :start-beat 0.0}}
            :active-cell [:show s1]}
 :projector-ui {:calibrating-projector-id :p1 :identify {}}}

;; ■ — today: held, the pattern still on
{:playback {:playing? false :active-cues {[0 0] {:run #uuid "…a"} [:show s1] {…}}
            :requests {:restart {:id #uuid "…r1"}}}
 :projector-ui {:calibrating-projector-id :p1 :identify {}}}
;; ■ — after: the same playback, the pattern off
{:projector-ui {:calibrating-projector-id nil :identify {}}}

;; then a click on [1 0] — today: three cues light
{:playback {:playing? true :active-cell [1 0]
            :active-cues {[0 0] {…} [:show s1] {…} [1 0] {:run #uuid "…c"}}}}
;; after: one
{:playback {:playing? true :active-cell [1 0] :active-cues {[1 0] {:run #uuid "…c"}}}}

;; held, a show timecode drives; a click on [1 0] after
{:playback {:playing? false :active-cues {[:show tc] {:chasing? true :timeline? true :chase-id e}}}}
=> {:playback {:playing? true :active-cues {[1 0] {:run #uuid "…c"}} :chase-stopped {[:show tc] e}}}
```

### 2.2 BLACKOUT, a start during it, and the light coming back (R7, R8, R12)
```clojure
;; before: the vibe's bed and a HIT, and a grid cue
{:playback {:playing? true
            :active-cues {[0 1] {:run #uuid "…b1"}
                          [0 0] {:run #uuid "…h1" :decay-beats 1.0 :hold? false}
                          [2 0] {:run #uuid "…g1"}}}
 :vibe-runtime {:current :vibe-1 :blackout? false :held {}
                :voices {:bed {:cell [0 1] :run #uuid "…b1"}
                         :hit {:cell [0 0] :run #uuid "…h1" :mode :decay}}
                :fx-on [[0 3]]}}

;; the press — today and after (after: :playing? false in this same event, from wrap-blackout,
;; not only in the :transport/stop it dispatches)
{:playback {:playing? false :active-cues {[2 0] {:run #uuid "…g1"}}
            :requests {:restart {:id #uuid "…r2"}}}
 :vibe-runtime {:current :vibe-1 :blackout? true :held {} :voices {} :duck {} :fx-on []}}

;; R8: a click on [1 0] — today: the room lights; Perform: "BLACKOUT · vibe keys off · 2 grid cues are playing"
{:playback {:playing? true :active-cues {[2 0] {…} [1 0] {:run #uuid "…d"}} :active-cell [1 0]}}
;; after: both held (dashed); Perform's banner "BLACKOUT · 2 cues held"
{:playback {:playing? false :active-cues {[2 0] {…} [1 0] {:run #uuid "…d"}} :active-cell [1 0]}}

;; R12 today: a second press at 9000, then the :transport/play it dispatches (inline, the same turn)
{:vibe-runtime {:blackout? false :entered-at 9000 :voices {:bed {:cell [0 1] :run #uuid "…b2"}} :fx-on [[0 3]]}}
{:playback {:playing? true :active-cues {[2 0] {…} [1 0] {…} [0 1] {:run #uuid "…b2"}}}}

;; R12 after: a tap at 9000–9200 changes nothing but the notice
{:vibe-runtime {:blackout? true :held {}}  :ui {:notice {:text "BLACKOUT is on. Hold BLACKOUT for 1 s to bring the light back." :level :info}}}
;; a press at 9500 starts the hold
{:vibe-runtime {:blackout? true :held {:blackout {:at 9500 :src :pad}}}}
;; its release at 10600 (≥ 1000 ms later), then its :transport/play, in the same turn
{:vibe-runtime {:blackout? false :held {} :entered-at 10600
                :voices {:bed {:cell [0 1] :run #uuid "…b2"}} :fx-on [[0 3]]}
 :playback {:playing? true :active-cues {[2 0] {…} [1 0] {…} [0 1] {:run #uuid "…b2"}}}}
```

### 2.3 Timecode during BLACKOUT (R11)
```clojure
;; before
{:playback {:playing? false :active-cues {} :requests {:restart {:id #uuid "…r2"}}}
 :vibe-runtime {:blackout? true}}
;; the report :show-clock/apply-chase gets
{:cell [:show tc] :active? true :chase-id e :expected-owner :none
 :start {:restart #uuid "…r2" :allowed? true} :clock {:chase-id e}}   ; with its document id and version
;; today: the room lights
{:playback {:playing? true :active-cell [:show tc]
            :active-cues {[:show tc] {:chasing? true :timeline? true :chase-id e}}}}
;; after: held
{:playback {:playing? false :active-cell [:show tc]
            :active-cues {[:show tc] {:chasing? true :timeline? true :chase-id e}}}}
```

### 2.4 Esc (R4, R5)
```clojure
;; the Transport menu's Escape item (title-bar/transport-menu-items)
;; today, playing (stopped: the same with :disable true)
{:text "Stop (blackout)" :visible false :accelerator [:escape] :disable false
 :on-action {:event/type :transport/stop}}
;; after, BLACKOUT off, playing or not / BLACKOUT on
{:text "BLACKOUT" :accelerator [:escape] :disable false :on-action {:event/type :vibe/blackout-on}}
{:text "BLACKOUT is on" :accelerator [:escape] :disable true :on-action {:event/type :vibe/blackout-on}}

;; keyboard/decide, a learn waiting
(decide {:key-id :escape :phase :pressed :learning :press})
;; today {:consume? false :emit nil :cancel-learn? true}   after {:consume? true :emit nil :cancel-learn? true}
;; no learn: both {:consume? false :emit nil :cancel-learn? false}
```

### 2.5 A saved binding (R17)
```clojure
;; [:config :input :trigger-map] {{:source :midi :channel 0 :note 40} {:type :blackout}}
;; triggers/handle-input with that note-on
;; today {:dispatch {:event/type :transport/stop :source-trigger {:type :blackout} :source-input {…}}}
;; after {:dispatch {:event/type :vibe/blackout-on :source-trigger {:type :blackout} :source-input {…}}}
```

### 2.6 The test pattern and Identify (R1, R13)
```clojure
{:projector-ui {:calibrating-projector-id :p1 :identify {:p2 15000}}}
;; :transport/stop — today unchanged; after {:calibrating-projector-id nil :identify {}}
;; during BLACKOUT:
{:event/type :projectors/toggle-calibration :projector-id :p1}
;; today {:calibrating-projector-id :p1} (masked dark, and lit again when the light comes back); after: unchanged (nil)
{:event/type :projectors/identify :projector-id :p2 :time 20000}
;; today {:identify {:p2 23000}} and a :dispatch-later; after {:state s}, nothing else
```

### 2.7 New and Open, and a lost hold (R16, R18)
```clojure
(:vibe-runtime (persistent/new-project-state busy))   ; busy has :blackout? true
;; today the initial runtime, :blackout? false    after the same with :blackout? true

;; a hold begun at 5000, then the window loses focus: {:event/type :vibe/release-all :only :pad}
;; after {:vibe-runtime {:blackout? true :held {}}}   still dark
;; the watchdog at 65 000: {:event/type :vibe/release :role :blackout :reason :watchdog}
;; after {:vibe-runtime {:blackout? true :held {} :problem {:role :blackout :why :stuck-key}}}
```

## 3. The pin

- **P1 commits `test/laser_show/events/dark_contract_test.clj` (NEW) alone**, every row asserting **Today**. It goes to master and must pass there before P2 starts. R6 has no "today" and is added by P3. R18's "today" pins that a BLACKOUT press records no hold.
- **Fixture.** `dark-contract-world` is `domains/build-initial-state` (`state/domains.clj:646`) with:
  - cues at `[0 0]` (Toggle), `[1 0]` (Retrigger) and `[2 0]`;
  - shows `s1` and `tc` (`tc` follows timecode, as `transport-walk-test`'s `mtc-show` does, `transport_walk_test.clj:66`, `:92-93`);
  - a vibe with its bed at `[0 1]`, HIT on `[0 0]` and an FX set of `[0 3]`;
  - lasers `:p1` and `:p2`, on, with `[:backend :streaming :running?]` true.

  `dark-contract-run` sends an event through `events/handle-event-pipeline` (`events/core.clj:924-966`), so `wrap-blackout` and the show lock are in the path. It runs any `:dispatch` inline, and a `:show-clock/read` with a given clock, as `transport_walk_test.clj:102-116` does. The rows about menu items read `title-bar/transport-menu-items` (`views/components/title_bar.clj:146-169`) with a context built as `subs-test` builds one (`test/laser_show/subs_test.clj:52-53`). R5 calls `keyboard/decide` (`input/keyboard.clj:37-57`). R17 calls `triggers/handle-input` (`events/handlers/triggers.clj:235-263`). R16 calls `persistent/new-project-state` (`state/persistent.clj:391`) and `apply-loaded-project` (`:354`). The helper names are this plan's own (AGENTS.md: unique per lane).
- **Flipping.** A phase changes a row's expected value in the commit that changes the code, and names the row in the message, for example `feat(transport): a start after Stop plays alone (dark-means-dark 01 R3)`. It carries `Safety-reviewed: decision 1 answered <date>`. A pin row (R2, R10, R14, R15, R19) never flips.
- **The walk and the fuzz** guard the invariants between rows:
  - `transport-walk-test/transport-invariants-hold-for-random-steps-test` (`TRANSPORT_FUZZ_SEEDS`);
  - `engine-fuzz-test/engine-invariants-hold-for-random-events-test` (`VIBE_FUZZ_SEEDS`).

  Both gain 00-plan §7.2's invariants 1, 3 and 4 in P2, and the hold in P3, with a 200-seed sweep before each merge.

## 4. Compatibility and versions

- **Saved files:** no key or shape changes, so there's no migration. `[:config :input :trigger-map]`'s `{:type :blackout}` keeps its shape and tightens its meaning (R17). An old file opens as before. `persistent-test`, `migration-test`, `legacy-shows-test` and the add-on tests stay green. `persistent-test/session-reset-clears-vibe-runtime-test` is the one that changes (R16).
- **Wire and add-ons:** nothing changes. No `api-version`, no LSPS byte, no IDN change. Frames still reach every driver through the sanitizer.
- **Events:** `:vibe/press` and `:vibe/release` with `:role :blackout` keep their names. While dark a press now begins a hold. **NEW** `:vibe/blackout-on` is idempotent and only ever turns BLACKOUT on. `:transport/play`, `:transport/stop` and `:transport/retrigger` keep their names and payloads.
- **State:** `[:vibe-runtime :blackout?]` keeps its path, so the readers in `00-plan.md` §1.3, the plugins plan's hooks and honest-status's band need no change. It outlives New and Open (R16).
