# Recorded shows: the saved shapes

What a show saves once performance recording has written into it: takes on a track, the items a pass records, and the keys that tie a copy to its take. This is the frozen contract of `plans/2026-12-02-performance-recording/` (00 §4 C-1 and C-2, and `plans/2026-12-02-performance-recording/03-takes-and-comping.md@e842569c` §4); the record, replay and automation phases check their shapes against it. A show is a timeline cue map in `[:chains :shows id]`, saved in the project's content.edn under `:chains :shows`. Every example here but Capture's take is in `test-resources/recorded-shows/recorded-show.edn`, which `laser-show.state.persistent-test/recorded-show-round-trips-test` saves and opens; Capture's take is the one `laser-show.timeline.recording-test/capture-stopped-lands-at-the-cursors-bar-test` checks.

There is no file version. A show with no takes normalizes to itself (`test/laser_show/timeline/takes_pin_test.clj`, on `test/laser_show/timeline/pre_takes/show.edn`).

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
         {:id k3 :name "Take 3" :spans []}                                              ; an inserted, empty lane
         {:id k4 :name "Capture" :spans [[24.0 32.0]] :recorded {:session cap-1 :pass 1}}]}  ; a Capture (R2): no :ended
```

- `:takes` is on leaf tracks only, top to bottom; absent means no lanes. A folder never has one.
- A take's `:id` is unique on its track. `:name` is text; a take without one shows as "Take n" by its place.
- `:spans` are what the take covers, silence included. Normal form: sorted, disjoint, touching spans merged, each `[s e]` two numbers with `s ≥ 0` and `e − s` at least 1/16 beat. They always cover the take's items.
- `:recorded` is on a take a pass made: its session, its pass number, and how the pass ended (`:wrap :jump :stop :punch-out :paused`). A take Capture made has its own session id, pass 1 and no `:ended`, and is named "Capture". A Kept take, an inserted lane and a duplicated take have none.
- `:takes-shown?` is `true` or absent. It is saved, but it is never an undo step and never an unsaved change, as a folder's `:collapsed?` and a track's `:muted?` aren't.
- `:record` is the record phase's: the inputs the track records. Arming is session state and never saved.

## C-2. Items

Lane items are top-level `:items` of the show like any clip, so every reader of a show's items reaches them.

```edn
;; a voice clip on take k1 of HIT
{:id v1 :type :group :name "Groove · Hit 2" :items [...]   ; a deep copy of the cue's items
 :target :auto/left                                       ; the cue's resolved target, never nil (:all when nothing set one)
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
{:id f1 :type :fx :name "Groove · Punch size" :effects [...] :fx/cell [:fx #e7] :fx/beat-offset 3.0
 :track-id t-look :take-id k6 :timeline/start 4.0 :timeline/duration 28.0
 :recorded {:vibe :vibe-1 :by :set :session rec-1 :pass 1}}

;; an automation item: one fader in one pass, [own beat, value] ascending from 0
{:id a1 :type :automation :name "Intensity" :slot :slider-1 :points [[0.0 1.0] [3.5 0.42] [12.0 1.0]]
 :track-id t-faders :take-id k7 :timeline/start 0.0 :timeline/duration 16.0
 :recorded {:session rec-1 :pass 1}}

;; a parameter curve: a track or folder effect's parameter, drawn by hand (C-4)
{:id a3 :type :automation :name "Set Hue · Hue" :param {:effect e7 :key :hue} :points [[0.0 0.0] [32.0 1.0]]
 :track-id t2 :timeline/start 0.0 :timeline/duration 32.0}

;; a recorded BLACKOUT: the dark, from its press to the next start
{:id b1 :type :blackout :track-id t-hit :take-id k1 :timeline/start 14.0 :timeline/duration 1.5
 :recorded {:session rec-1 :pass 1}}
```

- **Own time** is `beats − :timeline/start + :timeline/offset`. It drives a clip's modulators and keyframes, its children's included. The windows of nested children and effects stay absolute beats, so an offset never moves a child's window. Only a top-level item's offset counts.
- **`:timeline/offset`** is any finite number, absent when 0. A negative one is empty space before the clip's content: a clip draws nothing while its own time is below 0, its children and effects included. An item's **origin** is `:timeline/start − :timeline/offset`, where its own beat 0 falls.
- **`:take-id`** names a take of the item's own track; one that doesn't is dropped, and the item joins the main lane. `:track-id` stays the track's, so a lane item resolves its target as the main lane does.
- **`:take/source`** is on main-lane items only: the take and the lane item a copy came from. Its source item may be gone. A copy is *highlighted* in its source's lane while their origins are equal (within 1e-9), and *backed* while it still is its source cut to its own window; only a backed copy may be replaced without being kept.
- **No light of their own:** `:press`, `:fx`, `:automation` and `:blackout`. Where a show draws (its zone reach, the audience rule) counts none of them; an `:fx` item's reach counts through its effect cell's own refs (`:fx/cell`). `:fx` and `:automation` items change the light of the show they are in; a `:blackout` only takes it away, from its own show. A `:press` is a *mark*: an instant that is never cut. `:fx`, `:automation` and `:blackout` items are spans, cut like clips.
- **A copy keeps everything** it carries: `:target`, `:role`, `:recorded`, `:effects` (with their `:automation`, C-4), `:fx/cell`, `:fx/beat-offset`, `:slot`, `:param` and `:points`, and its timing exactly unless it is cut.
- An `:automation` item has a `:slot` (a fader curve) or a `:param` (a parameter curve, C-4), never both. A fader curve can also be drawn by hand: the track menu's Add Intensity Curve or Add Morph Curve puts one, from beat 0 over the show, on a curve track of its own, `{:curve-of {:slot :slider-1}}`, just under the track, one per fader. It starts flat (`timeline.automation/fader-start`): Intensity at 1.0, where the fader rests, so adding it changes nothing you see; Morph at 0.0. It plays as a recorded one does: only inside its span, handing back to the live fader outside it.
- **Length:** a show without `:timeline/length` ends at the last end of any item, main lane or lane, or of any take's span.

## C-3. How a pass reaches a track, and what edits keep

The op `{:op :add-take :track-id t :take {...}}` writes a pass onto one track (labelled "Record " and the take's name): `laser-show.timeline.model/apply-op` finds the track, `laser-show.timeline.takes/add-take` edits it and its items, and `apply-op` normalizes the show:

```edn
(model/apply-op cue {:op :add-take :track-id t
                     :take {:id k :name "Take 3" :span [s e] :mode :replace ; or :overdub
                            :items [...] :recorded {...}
                            :quiet {:fx? true :slots #{:slider-1} :bed? true :blackout? true}}})
```

1. A track that isn't a leaf, or a span under 1/16 beat: the show comes back as it was. A pass that short still keeps what was pressed in it: `laser-show.timeline.recording-takes/write-pass` gives each track with a press or a vibe change in it a span of 1/16 beat from the pass's start, and the other tracks nothing.
2. The pass's items get `:track-id t` and `:take-id k`, lose `:take/source`, keep their ids, and are cut to `[s e)` (`laser-show.timeline.takes/clip-to`): a clip keeps the part inside, its content in place; a mark stays when its start is inside; a piece under 1/16 beat goes.
3. `:overdub`: the take also gets copies (fresh ids, no source) of what you heard, the main lane's items in the span that `:quiet` didn't silence. `:quiet` is the pass's quiet layers (FX items while `:fx?`, the curves of `:slots`, bed clips while `:bed?`, BLACKOUTs while `:blackout?`); its `:tracks` is ignored here. The quiet ones go as in a replace.
4. A new take `k` goes at the bottom, named by `:name` or the next "Take n" (`laser-show.timeline.takes/next-take-name`), spanning `[[s e]]`, with the pass's `:recorded`. A take `k` already on the track gains the span and the items instead, and keeps its name and `:recorded` (`laser-show.timeline.takes/reusable-take` finds one with nothing after the pass's start).
5. What the main lane held in the span and no take backs (`laser-show.timeline.takes/backed?`: a copy still its source cut to its own window), and in `:overdub` the quiet ones, is first copied, cut to the span, into a new take "Kept n" just above `k`, with no `:recorded`. So nothing is lost, even while the show lock refuses Undo. With nothing to keep, no Kept take is made.
6. The track's main lane is cut out of the span (the parts outside stay, in time; a mark that starts inside goes), and a copy of each new lane item goes in, with a fresh id and `:take/source {:take-id k :item-id <its id>}`.
7. The show comes back normalized.

**Comp** (the op `{:op :comp :track-id :take-id :start :end}`, the whole take without a range) does steps 5 and 6 for an existing take over the range where its spans meet it. **Split** (the op `{:op :split-clips :clip-ids :at}`) cuts a clip in two with its content in place; a press is never split. **Trim** keeps content in place too: dragging a left edge moves the offset with it, below 0 before the content's start; an automation item's start stops at its curve's beat 0.

**Take edits:** `:rename-take`, `:delete-take`, `:delete-takes` (all, or `:unused? true`: those no main-lane copy names), `:move-take`, `:insert-take` (an empty lane, which also shows the lanes), `:duplicate-take` (its spans and copies of its items, no `:recorded`), and `:show-takes` (the live `:takes-shown?`). A take that goes takes its items with it; the main lane's copies stay and lose their source.

**What never happens:** no edit but a delete (of clips, a take, takes or the track) or a move off its lane takes an item off a take. A move off the lane is `:move-clips` with `:to-track` and no `:to-take` (onto that track's main lane, its own track's too) or `:set-clip-track`; both take the clip's press along; no pass or comp loses main-lane content that no take backs, but for a sliver under 1/16 beat at the span's edge; a copy keeps its original's target and replay keys.

## C-4. Parameter automation

A show can move an effect's number parameter along a curve of its own beats. A **clip effect**'s curve is an *envelope* on the effect instance; a **track or folder effect**'s is a `:param` curve item on a *curve track* of its own. `laser-show.timeline.automation` holds the rules below; `test-resources/recorded-shows/recorded-show.edn` holds one of each.

```edn
;; C-4.1 a clip effect's envelope: own beats of its clip, values 0..1 of the declared range
{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
 :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
            :automation {:x-scale [[0.0 0.55] [4.0 0.7] [8.0 0.55]]}}]}

;; C-4.2 a track effect, its curve track (just under t1) and its curve
{:id t1 :type :track :name "Track 1" :effects [{:id e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}
{:id t2 :type :track :name "Set Hue · Hue" :curve-of {:effect e7 :key :hue}}
{:id a3 :type :automation :name "Set Hue · Hue" :param {:effect e7 :key :hue}
 :points [[0.0 0.0] [32.0 1.0]] :track-id t2 :timeline/start 0.0 :timeline/duration 32.0}
```

**C-4.1 Points.** A point is `[beat v]` or `[beat v shape]`: `beat` an own beat, `v` from 0 to 1, mapped onto the parameter's declared `[:min :max]` (`:x-scale`'s −5..5: 0.5 is 0.0, 0.6 is 1.0, 0.7 is 2.0), rounded to a whole number for an `:int` parameter. `shape` names the segment to the next point, a key of `laser-show.animation.interpolation/interpolation-fns`; every segment is read as linear.

**C-4.2 What can be automated.** A `:float` or `:int` parameter with both bounds, of an effect that doesn't run in the zone stage. An envelope plays only on an effect of a timeline clip's chain, or of a child of a group clip, read at the top-level clip's own beat; on any other effect (a track's, a grid cell's) it is inert. A `:param` curve plays only for a number parameter of a track or folder effect of its own show. A curve track, or a `:param` curve, that drives no such parameter goes, with its curves, on open and after every edit: removing an effect, or deleting its track or folder, removes its curve tracks in the same undo step. Several effects with one id (by hand edit) are all driven: a clip's effect that shares a track effect's id is driven by that track effect's curves too, since a clip's context carries its show's. A `:curve-of` track holds that parameter's curves, and no clip, take lane, recording input or effect of its own. A grid cell's timeline cue plays its clips' envelopes, but not `:param` curves: the param index is built for shows only (the editor and Automate open shows only).

**C-4.3 Values between and beyond points, and overrides.** Linear between points; before the first point the first value, after the last the last. An envelope covers its whole clip, so it never snaps back inside it. The curve wins over the parameter's static value, modulator and keyframes, for its own key only, unless that key is **overridden**: in the effect's `:automation-off`, a set of keys, `{:id e1 :effect-id :scale :params {:x-scale 2.0} :automation {:x-scale [[0.0 0.55] [8.0 0.55]]} :automation-off #{:x-scale}}` plays X scale 2.0 and keeps the envelope. One set covers both kinds: a clip effect's envelope and a track or folder effect's `:param` curves. A hand edit of an automated parameter of a show's clip, track or folder effect (its slider, its field, ∿, a visual editor, or a keyframe's value) adds its key, in the same undo step; an edit on the grid, a grid cell's timeline cue included, never does. Re-Enable (one parameter, or the whole show) removes it, and so does any point edit on that parameter's curve.

**C-4.4 Which track curve plays.** Of the playing `:param` curves for one (effect, key), the one with the latest start at or before the show's beat wins (a tie: the later in show order), read at its own beat; before every start, the earliest. A curve holds its last value past its end, until another starts: a track parameter has no live control to hand back to. A muted curve track, an auditioned take or a recording pass's `:tracks` quiets a curve as any item; a pass's `:slots` never does.

**C-4.5 Normal form**, on open and after every edit:
- each key's points are sorted by beat (stably: two points at one beat are a jump), with values clamped to 0..1; so are a `:param` curve's and a fader curve's `:points`;
- a point that isn't two finite numbers (and an optional shape) goes, and so does a shape that isn't a known name;
- a key with no point left goes, and `:automation` goes with its last key;
- an effect's `:automation-off` (C-4.3) is kept as the set of its keywords, on a clip's, a track's or a folder's effect; a key nothing automates any more (no envelope on that effect, no `:param` curve for it) goes, and so does a set that holds none, or isn't a collection.

Points outside a clip's window are kept: they come back when it is trimmed out again. Clip edits (split, trim, move, copy, Kept take, comp, duplicate) never rewrite an envelope's points: a copy carries them with fresh effect ids.

**C-4.6 Recorded parameter moves** (`laser-show.timeline.param-recording`). With Automation Arm on (`[:recording :settings :automation-arm?]`, session state like the other Record options, never saved) and Record recording a show, every number parameter of its effects records: the top-level effects of its clips, on the main lane or a take lane, and its tracks' and folders' effects; never a zone-stage effect. No track is armed for it and it adds no route, so it quiets nothing and lays no take; with no track armed, Record records automation only. A hand edit of such a parameter is not overridden (C-4.3) while it records.
- **A touch**, as Ableton's mouse touch: a hand edit of the parameter (its slider, field, ∿ or a visual editor) marks it in the session, and the next tick opens a touch that lasts while the press the edit was made in (its slider's, or a visual editor's drag) stays open; an edit with no press (a typed value) is one tick long, whatever other press is open. A value that changes with no hand on it (Undo, Redo, keyframes switched on) records nothing, and an Undo of a recorded move drops that move from the pass, as Live records no move you took back. While a touch is open its hand value plays over its envelope or curve; once it ends they play again. Turning the arm off, or Stop, ends it; a press aborted with Escape drops what it played.
- **A run**: while a pass is open each tick of a touch adds `[show beat v]`; a touch held into a new pass (a loop's wrap, a punch-in) starts its run there at the pass's start, and the pass's end ends each run with its last value.
- **The write**, in the pass's one undo step ("Record Take n" with a take, "Record Automation" without one), with the hand edits made while the session recorded folded into it, as Live makes one recording one step; a recorded parameter's press still held keeps going, its moves so far in that step. Any other press held across the write (a clip's drag, a grid slider) is its own step, under it, and goes on from the document after the write. Each run, thinned as a fader's samples are, replaces the points of its envelope or `:param` curve over the run's span, the old values kept at the span's edges, so nothing outside it changes. On a clip the run is cut to the clip's window; on a track or folder effect each part goes into the curve that plays there (C-4.4), which is stretched to cover it. A run of one point (a typed value) adds that point. A parameter with no envelope or curve yet gets one: an envelope key, or a curve (and a curve track, unless an empty one for it is there) starting at 0 at the value it had before the touch, which then holds the value the run left, as Live's first recording of a control does.

## The Record binding

A show's input bindings (`[:config :input :trigger-map]`, saved with the show) can hold Record's learned control as the action `{:type :record}`, for example `{{:source :osc :id :record} {:type :record}}`: its press toggles Record (`laser-show.events.handlers.recording`), timed by the input; its release does nothing. A binding whose `:type` the build doesn't know plays nothing. Capture's learned control is the action `{:type :capture}` in the same map: its press keeps what was just played as a take (performance recording R2); its release does nothing. Record's arm, its session, its log and Capture's always-on log are session state under `[:recording]`, never saved.
