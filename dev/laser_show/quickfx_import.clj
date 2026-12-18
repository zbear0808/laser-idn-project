(ns laser-show.quickfx-import
  "Ship BEYOND's QuickFX effects (plans/2026-12-16-quickfx-effects/00-plan.md@c57244c3 P2): (import! dir)
   reads proj-beyond-fb's convert-quickfx-idn projects in dir (NN-<bank>.zip, each with its
   .import-report.json) and writes, under resources/examples/effects/, an effect file per cell
   its report doesn't call blocked, the index and SOURCES.md; (default-show!) then puts
   default-effects into the default show and exports it. Dev only."
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.animation.keyframes :as kf]
            [laser-show.default-show :as default-show]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.domains :as domains]
            [laser-show.state.examples :as examples]
            [laser-show.state.grid :as grid]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.serialization :as ser])
  (:import [java.io File]))

(def effects-dir
  "The checkout's copy of the classpath folder examples/effects-folder."
  (str "resources/" examples/effects-folder))

(def default-effects
  "The default show's effects grid besides its Master at [0 3]: {[col row] [bank name]},
   a row of colours, one of motion, and intensity, hue and colour chases."
  (merge
   (zipmap (map #(vector % 0) (range 8))
           (map #(vector :color-1 %) ["Red" "Orange" "Yellow" "Green" "Cyan" "Blue" "Magenta" "White"]))
   (zipmap (map #(vector % 1) (range 8))
           (map #(vector :movements %) ["L / R" "Up / down" "Rock" "Throb" "Zoom" "Bounce" "Circle" "Beat Bounce"]))
   {[0 2] [:intensity "Pulse"] [1 2] [:intensity "Flash"] [2 2] [:intensity "Strobe"]
    [3 2] [:recolor "Hue Scroll"] [4 2] [:color-2 "RGB Cycle"] [5 2] [:color-2 "RGB"]
    [6 2] [:color-2 "Red White"] [7 2] [:color-1 "Red Green"]}))

(defn- bank-of
  [^File zip]
  (when-let [[_ n layer] (re-matches #"(\d+)-(.+)\.zip" (.getName zip))]
    {:n n :name layer
     :id (keyword (str/replace (str/lower-case layer) #"[^a-z0-9]+" "-"))
     :zip zip
     :report (io/file (.getParentFile zip) (str n "-" layer ".import-report.json"))}))

(defn- read-report
  [^File f]
  (json/read-str (slurp f) :key-fn keyword))

(defn- grid-order [[col row]] [row col])

(defn- delete-tree!
  [^File f]
  (when (.isDirectory f)
    (doseq [c (.listFiles f)] (delete-tree! c)))
  (.delete f))

(defn- reason
  [{:keys [diagnostics]}]
  (str/join "; " (distinct (keep #(some % [:message :reason]) diagnostics))))

(defn- import-bank!
  [{:keys [id name zip report]}]
  (let [{:keys [source effects_grid] :as rep} (read-report report)
        cells (kf/filled (get-in (persistent/read-project (str zip)) ["content.edn" :chains :effect-chains]))
        reported (into {} (map (juxt (juxt :col :row) identity)) (:cells effects_grid))
        kept (sort-by (comp grid-order key)
                      (filter (fn [[cell _]] (not= "blocked" (:fidelity (reported cell)))) cells))
        folder (io/file effects-dir (clojure.core/name id))
        written (vec (for [[cell fx] kept
                           :let [{:keys [path error]} (cell-file/write! :effect (str folder) fx)]]
                       (if error
                         (throw (ex-info error {:bank id :cell cell}))
                         {:file (.getName (io/file path)) :cell cell})))]
    {:index {:id id :name name :effects written}
     :notes {:name name :source source :sha (:project_sha256 rep)
             :cells (sort-by (comp grid-order (juxt :col :row)) (:cells effects_grid))
             :files (into {} (map (juxt :cell :file)) written)}}))

(defn- note-rows
  [{:keys [cells files]}]
  (for [{:keys [col row name fidelity] :as c} cells]
    (format "| `[%d %d]` | %s | %s | %s | %s |" col row name fidelity
            (if-let [f (files [col row])] (str "`" f "`") "not shipped")
            (let [r (reason c)] (if (str/blank? r) "" r)))))

(defn- sources-md
  [notes]
  (str/join
   "\n"
   (concat
    ["# Example effects"
     ""
     "The file browser's EXAMPLE EFFECTS list these (`laser-show.state.examples/effect-banks`): a folder per bank, an effect file per effect (`laser-show.state.cell-file`), in the bank's grid order (`index.edn`). Dragged onto an effects cell, one loads off. The default show's effects grid is a subset (`laser-show.quickfx-import/default-effects`)."
     ""
     "## Source"
     ""
     "Each folder is one layer of the QuickFX effects bank of the stock **BEYOND Workspace Version 5.8** that Pangolin BEYOND 5.8.0.2193 ships (the same workspace as the example shows, `resources/examples/SOURCES.md`). They were converted by `proj-beyond-fb`'s `convert-quickfx-idn`, a project per layer with an `.import-report.json` giving each cell's fidelity, and written here by `(laser-show.quickfx-import/import! dir)`, which reads those projects with this app's project reader and skips every cell the report calls blocked (the converter writes nothing for one)."
     ""
     "Fidelity, from the reports: **editable**, the effect as BEYOND plays it, in this app's own effects and settings; **sampled**, a BEYOND wave this app has no shape for, sampled into keyframes; **approximate**, close, with the difference the report gives; **blocked**, not converted."
     ""]
    (mapcat (fn [{:keys [name source sha] :as n}]
              (concat [(str "### " name)
                       ""
                       (str "Layer " (:layer source) " of `" (:file source) "` (sha256 `" (:sha256 source) "`); the converted project's sha256 `" sha "`.")
                       ""
                       "| Cell | Name | Fidelity | File | Why |"
                       "|---|---|---|---|---|"]
                      (note-rows n)
                      [""]))
            notes))))

(defn import!
  "Write the example effects from the converter's projects in dir, replacing
   effects-dir: an effect file per cell its report doesn't call blocked, index.edn and
   SOURCES.md. Returns the index. (import! \"../proj-beyond-fb/_temp/quickfx/out\")"
  [dir]
  (let [banks (->> (.listFiles (io/file dir))
                   (keep bank-of)
                   (filter #(.isFile ^File (:zip %)))
                   (sort-by :n))
        _ (delete-tree! (io/file effects-dir))
        done (mapv import-bank! banks)
        index (mapv :index done)]
    (.mkdirs (io/file effects-dir))
    (spit (io/file effects-dir "index.edn")
          (str ";; The example effect banks, in order: written by (laser-show.quickfx-import/import! dir).\n"
               (binding [*print-length* nil *print-level* nil] (ser/serialize index :pretty? true))))
    (spit (io/file effects-dir "SOURCES.md") (sources-md (mapv :notes done)))
    index))

(defn- example-cell
  [index bank name]
  (let [{:keys [effects]} (some #(when (= bank (:id %)) %) index)
        cells (keep (fn [{:keys [file]}]
                      (let [r (cell-file/read-file :effect (str (io/file effects-dir (clojure.core/name bank) file)))]
                        (when (= name (:name r)) (:cell r))))
                    effects)]
    (or (first cells)
        (throw (ex-info (str "No example effect " name " in " bank) {:bank bank :name name})))))

(defn default-show!
  "Export the default show with default-effects on its effects grid, off, read from
   effects-dir, beside its Master; every other effects cell goes. Returns the paths."
  []
  (let [index (edn/read-string (slurp (io/file effects-dir "index.edn")))
        state (persistent/default-show-state (domains/build-initial-state) (persistent/read-default-show))
        master (grid/chain-at state :effects [0 3])
        cells (assoc (into {} (map (fn [[at [bank name]]] [at (example-cell index bank name)])) default-effects)
                     [0 3] master)]
    (default-show/export! (-> state
                              (assoc-in [:chains :effect-chains] (into {} (map (fn [[at cell]] [(default-show/slot-id :effects at) cell])) cells))
                              (assoc-in [:grid :effects] (into {} (map (fn [[at]] [at (default-show/slot-id :effects at)])) cells)))
                          default-show/dir)))
