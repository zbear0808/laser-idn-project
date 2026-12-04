# Recorded shows: the saved shapes

What a show saves once performance recording has written into it: takes on a track, the items a pass records, and the keys that tie a copy to its take. This is the frozen contract of `plans/2026-12-02-performance-recording/` (00 §4 C-1 and C-2, `03-takes-and-comping.md` §4); the record, replay and automation phases check their shapes against it. A show is a timeline cue map in `[:chains :shows id]`, saved in the project's content.edn under `:chains :shows`. Every example here is in `test-resources/recorded-shows/recorded-show.edn`, which `laser-show.state.persistent-test/recorded-show-round-trips-test` saves and opens.

There is no file version. A show with takes need not open in a build from before takes; a show saved before takes opens and plays exactly as before (`test/laser_show/timeline/takes_pin_test.clj`, with its golden in `test/laser_show/timeline/pre_takes/`).

Ids in the examples are short names; in a show they are uuids. `[s e)` is a window from beat `s` up to `e`.

## C-1. A track

```edn
{:id t-hit :type :track :name "HIT" :color "#E67E22"
 :record {:input #{:hit}}             ; the roles it records: :hit :accent :flash :vibe :blackout, :fx, :fader-1 :fader-2
 :takes-shown? true                   ; its take lanes are shown: a live field, like :collapsed?
 :takes [{:id k0 :name "Kept 1" :spans [[0.0 8.0]]}                                    ; what a pass recorded over
         {:id k1 :name "Take 1" :spans [[0.0 16.0]]
          :recorded {:session rec-1 :pass 1 :ended :wrap}}                             ; a take a pass made
         {:id k2 :name "Take 2" :spans [[0.0 8.0] [16.0 24.0]] :recorded {:session rec-1 :pass 2 :ended :stop}}
         {:id k3 :name "Take 3" :spans []}]}                                            ; an inserted, empty lane
```

- `:takes` is on leaf tracks only, top to bottom; absent means no lanes. A folder never has one.
- A take's `:id` is unique on its track. `:name` is text; a take without one shows as "Take n" by its place.
- `:spans` are what the take covers, silence included. Normal form: sorted, disjoint, touching spans merged, each `[s e]` two numbers with `s ≥ 0` and `e − s` at least 1/16 beat. They always cover the take's items.
- `:recorded` is on a take a pass made: its session, its pass number, and how the pass ended (`:wrap :jump :stop :punch-out :paused`). A Kept take, an inserted lane and a duplicated take have none.
- `:takes-shown?` is `true` or absent. It is saved, but it is never an undo step and never an unsaved change, as a folder's `:collapsed?` and a track's `:muted?` aren't.
- `:record` is the record phase's: the inputs the track records. Arming is session state and never saved.

## C-2. Items

Lane items are top-level `:items` of the show like any clip, so every reader of a show's items reaches them.

```edn
;; a voice clip on take k1 of HIT
{:id v1 :type :group :name "Groove · Hit 2" :items [...]   ; a deep copy of the cue's items
 :target :zone/a                                          ; the cue's resolved target, never nil (:all when nothing set one)
 :track-id t-hit
 :take-id k1                                              ; on lane k1 of its track; absent: the main lane
 :timeline/start 1.0 :timeline/duration 0.94
 :timeline/offset 0.5                                     ; beats into its own time at its start; absent: 0
 :recorded {:role :hit :voice :hit :cell [2 0] :vibe :vibe-1 :session rec-1 :pass 1 :allow-audience? false}}

;; its copy on the main lane
{:id v1c ... :track-id t-hit :take/source {:take-id k1 :item-id v1}}

;; press items: :role is the pulse source it replays
{:id p1 :type :press :role :hit :track-id t-hit :take-id k1
 :timeline/start 1.0 :timeline/duration 0.39 :press {:src :input :vibe :vibe-1}
 :recorded {:session rec-1 :pass 1}}
{:type :press :role :hit :press {:continued? true :src :input} ...}                       ; a hold carried over from the pass before
{:type :press :role :vibe :timeline/duration 0.0625 :press {:to :vibe-2 :from :vibe-1 :src :pad} ...}   ; a vibe change
{:type :press :role :vibe :press {:to :vibe-1 :from nil :src :input :pulse? false} ...}  ; one that pulsed nothing live

;; an FX item: one effect cell's point effects while the vibe had it on
{:id f1 :type :fx :name "Groove · Punch size" :effects [...] :fx/cell [4 1] :fx/beat-offset 3.0
 :track-id t-look :take-id k6 :timeline/start 4.0 :timeline/duration 28.0
 :recorded {:vibe :vibe-1 :by :set :session rec-1 :pass 1}}

;; an automation item: one fader in one pass, [own beat, value] ascending from 0
{:id a1 :type :automation :name "Intensity" :slot :slider-1 :points [[0.0 1.0] [3.5 0.42] [12.0 1.0]]
 :track-id t-faders :take-id k7 :timeline/start 0.0 :timeline/duration 16.0
 :recorded {:session rec-1 :pass 1}}

;; a recorded BLACKOUT: the dark, from its press to its release
{:id b1 :type :blackout :track-id t-hit :take-id k1 :timeline/start 14.0 :timeline/duration 1.5
 :recorded {:session rec-1 :pass 1}}
```

- **Own time** is `beats − :timeline/start + :timeline/offset`. It drives a clip's modulators and keyframes, its children's included. The windows of nested children and effects stay absolute beats, so an offset never moves a child's window. Only a top-level item's offset counts.
- **`:timeline/offset`** is any finite number, absent when 0. A negative one is empty space before the clip's content: a clip draws nothing while its own time is below 0, its children and effects included. An item's **origin** is `:timeline/start − :timeline/offset`, where its own beat 0 falls.
- **`:take-id`** names a take of the item's own track; one that doesn't is dropped, and the item joins the main lane. `:track-id` stays the track's, so a lane item resolves its target as the main lane does.
- **`:take/source`** is on main-lane items only: the take and the lane item a copy came from. Its source item may be gone. A copy is *highlighted* in its source's lane while their origins are equal (within 1e-9), and *backed* while it still is its source cut to its own window; only a backed copy may be replaced without being kept.
- **No light of their own:** `:press`, `:fx`, `:automation` and `:blackout`. `:fx` and `:automation` items change the light of the show they are in; a `:blackout` only takes it away, from its own show. A `:press` is a *mark*: an instant that is never cut. `:fx`, `:automation` and `:blackout` items are spans, cut like clips.
- **A copy keeps everything** it carries: `:target`, `:role`, `:recorded`, `:effects`, `:fx/cell`, `:fx/beat-offset`, `:slot` and `:points`, and its timing exactly unless it is cut.
- **Length:** a show without `:timeline/length` ends at the last end of any item, main lane or lane, or of any take's span.
