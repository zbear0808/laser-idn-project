# Grid addressing: contract

The examples are for G1 ★ (B), G2 ★ (a) and G3 ★ (a). Ids are shortened: `#c1` stands for `#uuid "…"`.

## 1. Saved show, before and after

`content.edn` today (`resources/default-show/content.edn`, `state/domains.clj:358-369`):
```clojure
{:chains {:cue-chains    {[0 0] {:name "Circle" :items [{:type :preset :id #uuid "f7dd…" :preset-id :circle …}]}
                          [1 0] {:items […]}}
          :effect-chains {[0 3] {:active? true :items [{:effect-id :master …}]}}
          :shows         {#s1 {:editor-type :timeline :items […]}}}}
```
After P1 and P2:
```clojure
{:chains {:cue-chains    {#c1 {:name "Circle" :items [{:type :preset :id #uuid "f7dd…" :preset-id :circle …}]}
                          #c2 {:items […]}}
          :effect-chains {#e1 {:active? true :items [{:effect-id :master …}]}}
          :shows         {#s1 {:editor-type :timeline :items […]}}}}
```
`project-metadata.edn`, the `[:grid]` row (`domains.clj:473-474`):
```clojure
;; before
{:grid {:size [8 4] :column-targets {0 :zone-group/left}}
 :config {:grid {:cols 8 :rows 4} …}}                            ; [:config :grid] is never read
;; after
{:grid {:size [8 4] :column-targets {0 :zone-group/left}
        :cues    {[0 0] #c1 [1 0] #c2}
        :effects {[0 3] #e1}}
 :config {…}}                                                    ; [:config :grid] deleted
```

## 2. What the reader accepts (`state/persistent.clj` `check-grid!`)

| File holds | Result |
|---|---|
| `:cue-chains {#c1 {…}}`, `:cues {[0 0] #c1}` | opens |
| `:cue-chains {[0 0] {…}}` (a `[col row]` key) | refused: `content.edn at [:chains :cue-chains [0 0]] is not a cue id (a uuid)` |
| `:cues {[0 0] #c9}` with no `#c9` in `:cue-chains` | refused: `project-metadata.edn at [:grid :cues [0 0]] names no cue` |
| `:cues {[0 0] #c1 [1 0] #c1}` | refused: `… places cue #c1 twice` |
| `#c3` with items but in no layout | refused: `… cue #c3 is not on the grid` |
| `:cues {[9 0] #c1}` with `:size [8 4]` | opens; P3's `:grid/set-size` can't shrink past it, and the grid grows to show it (size = max(size, the layout's extent)) |
| `:cues {[-1 0] #c1}` or `{[0.5 0] #c1}` | refused: `… is not a [col row] slot` |

There is no migration, because there are no users yet (AGENTS.md). If this lands after the alpha's first tag (file-format-versions Q1), this table is format 2's reader, and that plan keeps a format-1 reader for `[col row]` files.

## 3. Bindings (`[:config :input :trigger-map]`)

The key never changes. It's what the device sends (`triggers/bindings.clj:10-23`), built from what `input/midi.clj` emits through `input-events/note-on` (`input/events.clj:18-26`):
```clojure
;; before
{{:source :midi :channel 0 :note 36} {:type :trigger-cue    :target [0 0] :behavior :momentary}
 {:source :keyboard :id :q}          {:type :trigger-effect :target [0 3]}
 {:source :midi :channel 0 :note 40} {:type :toggle-show    :target [:show #s1]}}
;; after
{{:source :midi :channel 0 :note 36} {:type :trigger-cue    :target [:cue #c1] :behavior :momentary}
 {:source :keyboard :id :q}          {:type :trigger-effect :target [:fx #e1]}
 {:source :midi :channel 0 :note 40} {:type :toggle-show    :target [:show #s1]}}
```
OSC addresses (`input/osc.clj:10-55`) map to notes, so they're unchanged. What a press dispatches:

| Binding target | Press, toggle behaviour | Press and release, `:momentary` |
|---|---|---|
| `[:cue #c1]` | `{:event/type :grid/trigger-key :key [:cue #c1]}` | `:grid/activate-key` / `:grid/release-key` |
| `[:fx #e1]` | `{:event/type :effects/toggle-key :key [:fx #e1]}` | the same, with `:fx/event true/false` |
| `[:cue #gone]` (deleted) | none: `remove-trigger-targets` already dropped it | none |

## 4. Vibes (`[:config :vibes :library]`)

```clojure
;; before
{:v1 {:hit {:cells [[0 0] [1 0]]} :accent {:cells [[2 0]]} :flash {:cue [3 0] :fx [[0 3]]} :bed [0 1] :fx [[1 3]]}}
;; after
{:v1 {:hit {:cells [[:cue #c1] [:cue #c2]]} :accent {:cells [[:cue #c3]]}
      :flash {:cue [:cue #c4] :fx [[:fx #e1]]} :bed [:cue #c5] :fx [[:fx #e2]]}}
```
The session runtime (`:voices {role {:cell k :run}}`, `:fx-on`, `:bags`, `:duck`) holds the same keys and isn't saved.

## 5. A show's recorded items (P1t and P2; skipped if H-1 cuts the Shows stack)

```clojure
;; before (test-resources/recorded-shows/recorded-show.edn)
{:type :group :recorded {:role :hit :voice :hit :cell [2 0] :vibe :v1 :session #r :pass 1}}
{:type :fx :fx/cell [4 1] :effects […] :recorded {:by :set :session #r :pass 1}}
;; after
{:type :group :recorded {:role :hit :voice :hit :cell [:cue #c3] :vibe :v1 :session #r :pass 1}}
{:type :fx :fx/cell [:fx #e7] :effects […] :recorded {:by :set :session #r :pass 1}}
```
A recorded clip keeps its own copy of the cue's items (`recording.clj:965-971`), so a show still plays after its cue is deleted. `:recorded :cell` is used only for where the clip draws (the column target via `slot-of`); a cue that's gone falls back to the show's default target. A deleted effect cell's `[:fx #e7]` matches no live cell, so the FX item plays (`replay.clj:262-273`).

## 6. Play keys (session)

```clojure
;; before
{:playback {:active-cues {[0 0] {:run #r1} [:show #s1] {:run #r2}}
            :chase-sources {:next 3 :cells {[2 1] 2}}}}
;; after
{:playback {:active-cues {[:cue #c1] {:run #r1} [:show #s1] {:run #r2}}
            :chase-sources {:next 3 :cells {[:cue #c6] 2}}}}
```
`timeline.shows/key-order` puts cue keys first, sorted by their slot's `[col row]`, which is the order today's `compare` on `[col row]` gives. So reports and chase order stay as they are. A key whose cue isn't placed sorts after the placed ones, by id.

## 7. Pins committed before the change (P0)

- `laser-show.events.grid-addressing-test` (NEW, §8 of the plan). Its five tests drive only positional events, `:grid/move-cell {:from-col 0 :from-row 0 :to-col 3 :to-row 1}`, `:grid/clear-cell {:col 0 :row 0}` and `:trigger/input` with the note-on above, and assert what plays and what's pooled **by slot** (through `subs` or `ex/active-cues` mapped to slots by a test helper that differs per phase, named uniquely `grid-addressing-slot-of`). They pass on ae55a75c-era code, and must pass unchanged in assertion after P1 and P2. Only the helper's body changes.
- Changed on purpose in P1's commit: `persistent-test` round trips (the new shape above), `resources/default-show/*.edn` re-exported, `test-resources/recorded-shows/*.edn` (§5), and the `open-sweep-test` fixture.
- Not changed in P1: `replay-frames-golden.edn`, `automated-frames-golden.edn`. In P2 they may change only where two or more point-effect cells are lit at once (reading order, G2). The P2 commit says which frames changed and shows the contact sheet.
