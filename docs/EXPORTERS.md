# Exporters

An add-on can bring **exporters**: each writes a cue, a timeline show, the cue grid or an effects cell in a file format of its own. The user picks one from the **Export** menu of a cue, a show or an effects cell. The app finds the content, asks for the settings, renders the frames and writes the file. The exporter only turns what it is given into bytes.

This is an interface for add-ons, as [`OUTPUT_DRIVERS.md`](OUTPUT_DRIVERS.md) is: an add-on that uses only it, the descriptor and `laser-show.output.api` may have any licence. How a jar is built, installed and loaded is in [`OUTPUT_DRIVERS.md` §4](OUTPUT_DRIVERS.md#4-add-on-jars). `test-resources/addons/exporter/` in this repo is a small working example.

**What an exported file leaves out:** calibration and safety zones. It is the content, not what a laser is sent, so whatever plays it needs a safety zone of its own.

## 1. The descriptor and the exporter map

```clojure
;; laser-show-addon.edn: :drivers, :exporters or both
{:id :acme/exports :name "Acme exports" :version "0.1.0"
 :exporters [acme.exports.points/exporter]}

;; the var
{:id :acme/points                  ; a qualified keyword no other exporter has
 :name "Acme points"               ; the menu item
 :extension "txt"                  ; no dot
 :kinds #{:cue :show}              ; any of :cue :show :page :effects
 :fields []                        ; a driver's field specs
 :max-points 65535                 ; optional: frames are cut to it
 :export! (fn [request write!] …)}
```

| Key | Rule |
|---|---|
| `:id` | a qualified keyword |
| `:name` | text, not blank |
| `:extension` | 1 to 16 letters and digits |
| `:kinds` | a non-empty set of `:cue :show :page :effects` |
| `:fields` | field specs as in `docs/OUTPUT_DRIVERS.md` §1.3, `[]` for none |
| `:max-points` | absent (65535), or a whole number from 1 to 65535 |
| `:export!` | a function |

## 2. Pictures

A picture is `{:fps 30.0 :bpm 120.0 :beats 4.0 :frame-count 60 :frames <reducible>}`.

- `(reduce f init frames)` gives `:frame-count` frames in order, stopping early on `reduced`. Each is rendered when it is asked for. A second `reduce` throws.
- A frame is read with `laser-show.output.api`, as a driver's is. It is the cue with its effects, **before** any laser's calibration and safety zone, and before it is fitted to a laser.
- Every value is finite, and a frame has 1 to `:max-points` points. One with nothing lit is a single dark point. x and y can be outside −1..1: clamp them when encoding, as `api/scale-xy` does.
- `:frame-count` is `max(1, round(beats × 60 / bpm × fps))`.

## 3. The requests

Each has `:kind`, `:name` and `:config` (the fields' checked values, defaults filled in).

```clojure
;; :cue: one file, the whole cue's picture, as the preview draws it
{:kind :cue :name "Tunnel" :config {} :fps 30.0 :bpm 120.0 :beats 4.0 :frame-count 60 :frames …}

;; :show: called once per zone that is ever lit, a file each, all the same length
{:kind :show :name "Intro" :zone "Left" :config {} :fps 30.0 :bpm 128.0 :beats 64.0 :frame-count 900 :frames …}

;; :page: the cue grid, one file. No :frames of its own
{:kind :page :name "My show" :config {} :columns 8
 :cues [{:name "Tunnel" :col 0 :row 0 :fps 30.0 :bpm 120.0 :beats 4.0 :frame-count 60 :frames …}]}

;; :effects: an effects cell
{:kind :effects :name "Chase" :config {} :fps 30.0 :bpm 120.0 :beats 4.0 :frame-count 60
 :effects [{:effect-id :scale :name "Scale"
            :samples [{:x-scale 1.0 :y-scale 1.0 :uniform? false :smart? false} …]}   ; :frame-count of them
           {:effect-id :set-color :name "Set Color"
            :samples […]
            :by-point {:driver :point-index        ; or :pos-x :pos-y :radial
                       :repeats 1.0 :scroll 0.1    ; cycles per :time-unit
                       :time-unit :beats           ; or :seconds
                       :edge-behavior :clamp       ; or :wrap: the last keyframe blends into the first
                       :keyframes [{:position 0.0 :interpolation :linear :params {:red 1.0 :green 0.0 :blue 0.0}} …]}}
           {:effect-id :translate :name "Translate" :samples […] :by-point-params [:x]}]}
```

- `:effects` holds the enabled effects in order, groups opened.
- `:samples` are the effect's parameters at frame i, i.e. beat `i × beats / frame-count`. Together they are one loop.
- `:by-point` is there when the effect's keyframes run along the frame. Its `:params` replace those of the samples. A keyframe position is read at `frac(repeats × s + scroll × t)`, where s is the point's place, 0 to 1. Between two keyframes `:red`, `:green` and `:blue` mix as one colour, in Oklab; every other number on its own.
- `:by-point-params` names parameters that vary by point some other way. Their samples are only the first point's.

## 4. `:export!`

- Called on a background thread with the add-on's classloader.
- `(write! bytes)` adds a byte array to the file.
- It returns `nil`, or `{:warning "One sentence."}` when something was left out.
- To refuse, throw an `ex-info` whose message is the sentence to show.
- Nothing is at the chosen path until `:export!` has returned.

| What happens | The file | The notice |
|---|---|---|
| returns `nil` | written | "Exported Tunnel.ild." |
| returns a `:warning` | written | "Exported Tunnel.ild. <the warning>" (warning) |
| throws `ex-info "…"` | as it was | that sentence (error) |
| throws anything else | as it was | "Couldn't write Tunnel.ild: …" (error) |
| writes nothing | as it was | "<exporter> wrote nothing." (error) |

**A show** asks for a folder. The files go in a new folder there, named after the show ("Intro", or "Intro 2" when that is taken): `Intro - Left.ild`, `Intro - Right.ild`. The new folder is there only when every file was written.
