# Contract: exporters

For [`00-plan.md`](00-plan.md). P3 turns §1–§5 into `docs/EXPORTERS.md`.

## 1. The descriptor and the exporter map

```clojure
;; laser-show-addon.edn: :drivers, :exporters or both
{:id :acme/exports
 :name "Acme exports"
 :version "0.1.0"
 :exporters [acme.exports.json/exporter]}

;; the var
{:id :acme/json                    ; a qualified keyword no other exporter has
 :name "JSON"                      ; the menu says "JSON…"
 :extension "json"                 ; no dot; added when the typed name lacks it
 :input :document                  ; or :frames
 :kinds #{:cue :effects :show}     ; what it can export
 :fields [{:key :indent? :label "Indent" :type :boolean :default true}]
 :export! (fn [request write!] …)}
```

| Key | Rule | The problem, when it's broken |
|---|---|---|
| `:id` | a qualified keyword | ":id must be a qualified keyword" |
| `:name` | text, not blank | ":name must be text" |
| `:extension` | 1–16 letters and digits | ":extension must be letters and digits, such as \"json\"" |
| `:input` | `:document` or `:frames` | ":input must be :document or :frames" |
| `:kinds` | a non-empty set of `:cue :effects :show`; no `:effects` with `:frames` (effects alone draw nothing) | ":kinds …" |
| `:fields` | a driver's field specs (`docs/OUTPUT_DRIVERS.md` §1.3), `[]` for none | as a driver's |
| `:max-points` | `:frames` only, optional: a whole number from 1; 65535 when absent | ":max-points must be a whole number" |
| `:export!` | a function | ":export! must be a function" |

Loader messages: `Bad laser-show-addon.edn in x.jar: it needs :drivers or :exporters`; `Exporter :acme/json: :input must be …`; `Exporter id :acme/json is already taken by :other/addon`.

## 2. The request, `:input :document`

```clojure
{:kind :cue                        ; or :effects, :show
 :name "Tunnel"
 :config {:indent? true}           ; its fields' values, checked, defaults filled in
 :document {:type :cue-chain :name "Tunnel" :data {…the cue…} :ilda-files {"9f2c…" "logo.ild"}}}
```

- `:document` is what Save to Project Folder writes for a cue (`cue-doc`) or an effects cell (`effects-doc`). For a show it is `{:type :show :name "Intro" :data show :ilda-files {…}}`.
- It holds only nil, booleans, strings, keywords, symbols, numbers, UUIDs, vectors, lists, sets and maps. A map's keys can be any of them. A number can be `##NaN`.
- Its shape is the app's own, and any release can change it.
- `:ilda-files` names the ILDA files it plays. Their bytes aren't given.

## 3. The request, `:input :frames`

```clojure
{:kind :cue
 :name "Tunnel"
 :config {…}
 :fps 30.0  :bpm 120.0  :beats 4.0
 :frame-count 60
 :picture :sent                    ; or :drawn: before calibration and the safety zone
 :frames <reducible>}              ; (reduce f init (:frames request))
```

- Each frame is read with `laser-show.output.api`, as a driver's is.
- `reduce` gives exactly `:frame-count` frames in order, unless `f` returns `reduced`. Each is rendered when it is asked for. A second `reduce` throws.
- A frame with nothing lit is one dark point, never empty.
- `:bpm` is the tempo the cue plays at, so frame i is at beat `i × bpm / (60 × fps)`.

| Cue | fps | beats | `:frame-count` |
|---|---|---|---|
| 120 BPM | 30 | 4 | 60 |
| 120 BPM | 25 | 4 | 50 |
| 90 BPM | 30 | 1 | 20 |
| 120 BPM | 30 | 0.001 | 1 |

## 4. `:export!`

- Called once, on a background thread, with the add-on's classloader. It may block.
- `(write! bytes)` adds a byte array to the file. It keeps no reference to it.
- It returns `nil`, or `{:warning "One sentence."}` to say something was left out.
- To refuse, throw an `ex-info` whose message is the sentence to show. Any other throw shows "Couldn't write Tunnel.json: …".
- It writes nothing but through `write!`, and makes no light.

| What happens | The file | The notice |
|---|---|---|
| returns `nil` | written | "Exported Tunnel.json." |
| returns a `:warning` | written | "Exported Tunnel.json. <the warning>" (a warning) |
| every frame dark because calibration failed | written | "Exported Tunnel.ild, but every frame in it is dark. The laser's error: …" |
| throws `ex-info "A cue holds at most 8192 points."` | as it was | that sentence (an error) |
| writes nothing | as it was | "JSON wrote nothing." (an error) |

## 5. An example

```clojure
(def exporter
  {:id :acme/points :name "Point count" :extension "txt" :input :frames :kinds #{:cue :show} :fields []
   :export! (fn [{:keys [frames]} write!]
              (reduce (fn [i frame]
                        (write! (.getBytes (str i " " (api/point-count frame) "\n") "UTF-8"))
                        (inc i))
                      0 frames)
              nil)})
```

## 6. The dialog's state

```clojure
{:open? true :exporter :acme/json :kind :cue :key <playback key, or an effects cell's id> :title "Tunnel"
 :inputs {:indent? true}                                   ; its fields, as typed
 :lasers [:p1 :p2] :projector :p1 :picture :sent :beats 4.0 :fps 30.0}   ; :frames only
```

With `:input :frames` and no laser on: "No laser is on: turn one on to export what it is sent.", as today. With a bad field, Export… is off and the problem is under it.
