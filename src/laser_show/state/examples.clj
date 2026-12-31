(ns laser-show.state.examples
  "The example shows and effects the app ships, converted from BEYOND
   workspaces (resources/examples/SOURCES.md, resources/examples/effects/SOURCES.md):
   File > Open Example opens a show as File > New opens the default show, with
   no file; the file browser's Examples list each show's cues and each bank's effects."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.routing.refs :as refs]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.persistent :as persistent]))

(def examples
  "The shipped examples in menu order: :id names its folder under
   resource-folder, :name is the menu item."
  [{:id :sheets-1 :name "Sheets 1"}
   {:id :sheets-2 :name "Sheets 2"}
   {:id :waves-1 :name "Waves 1"}
   {:id :waves-2 :name "Waves 2"}
   {:id :cones-1 :name "Cones 1"}
   {:id :boxes-1 :name "Boxes 1"}
   {:id :boxes-2 :name "Boxes 2"}
   {:id :fans-of-beams-1 :name "Fans of Beams 1"}
   {:id :fans-of-beams-2 :name "Fans of Beams 2"}
   {:id :hot-beams-1 :name "Hot Beams 1"}
   {:id :hot-beams-2 :name "Hot Beams 2"}
   {:id :mixed-2 :name "Mixed 2"}
   {:id :classic-statics :name "Classic Statics"}
   {:id :abstracts-2 :name "Abstracts 2"}
   {:id :nice-lasers :name "Nice Lasers"}
   {:id :vox :name "Vox"}
   {:id :keyboard :name "Keyboard"}
   {:id :live-control :name "Live Control"}
   {:id :auto-cues :name "Auto Cues"}])

(def split-examples
  "The examples whose cues each send their repeated parts to zones of their
   own: Left and Right, or the groups Zone 1 to Zone 8. As examples, with
   :split? true; each is in the folder split/."
  (mapv (fn [[folder label]] {:id (keyword (str "split-" folder)) :name (str label " (split)") :split? true})
        [["sheets-1" "Sheets 1"]
         ["sheets-2" "Sheets 2"]
         ["waves-1" "Waves 1"]
         ["waves-2" "Waves 2"]
         ["cones-1" "Cones 1"]
         ["cones-2" "Cones 2"]
         ["boxes-1" "Boxes 1"]
         ["boxes-2" "Boxes 2"]
         ["fans-of-beams-1" "Fans of Beams 1"]
         ["fans-of-beams-2" "Fans of Beams 2"]
         ["hot-beams-1" "Hot Beams 1"]
         ["hot-beams-2" "Hot Beams 2"]
         ["keys-2" "Keys 2"]
         ["keys-3" "Keys 3"]
         ["mixed-1" "Mixed 1"]
         ["mixed-2" "Mixed 2"]
         ["classic-statics" "Classic Statics"]
         ["simples" "Simples"]
         ["simples-texture" "Simples Texture"]
         ["simples-lined-points" "Simples Lined Points"]
         ["simples-point" "Simples Point"]
         ["waves-bcp-1" "Waves BCP 1"]
         ["sheets-bcp-1" "Sheets BCP 1"]
         ["sheets-bcp-2" "Sheets BCP 2"]
         ["sheets-bcp-3" "Sheets BCP 3"]
         ["waves-bcp-2" "Waves BCP 2"]
         ["spokes-bcp-1" "Spokes BCP 1"]
         ["spokes-bcp-2" "Spokes BCP 2"]
         ["points-bcp-1" "Points BCP 1"]
         ["points-bcp-2" "Points BCP 2"]
         ["points-bcp-3" "Points BCP 3"]
         ["mixed-3-bcp" "Mixed 3 (BCP)"]
         ["brush-beams" "Brush Beams"]
         ["brush-beams-2" "Brush Beams 2"]
         ["brush-gobos" "Brush Gobos"]
         ["bckgrnds-3" "Bckgrnds 3"]
         ["abstracts-2" "Abstracts 2"]
         ["abstracts-3" "Abstracts 3"]
         ["brush-abstracts-1" "Brush Abstracts 1"]
         ["brush-abstracts-2" "Brush Abstracts 2"]
         ["brush-abstracts-3" "Brush Abstracts 3"]
         ["brush-abstracts-bonus" "Brush Abstracts Bonus"]
         ["nice-lasers" "Nice Lasers"]
         ["vox" "Vox"]
         ["keyboard" "Keyboard"]
         ["live-control" "Live Control"]
         ["auto-cues" "Auto Cues"]]))

(def resource-folder
  "The classpath folder of the examples: resources/examples/ in a checkout,
   examples/ in the jar."
  "examples/")

(defn example
  "The entry of examples or split-examples with id, nil when there is none."
  [id]
  (u/seek #(= id (:id %)) (concat examples split-examples)))

(defn folder
  "The classpath folder of example id's members."
  [id]
  (str resource-folder
       (if (:split? (example id)) (str/replace-first (name id) "split-" "split/") (name id))
       "/"))

(defn read-example
  "Example id's contents as read-project gives a zip
   (persistent/read-show-resource), nil when id isn't an example or it
   doesn't read."
  ([id] (read-example id io/resource))
  ([id resource-fn]
   (when (example id)
     (persistent/read-show-resource (folder id) resource-fn))))

(def effects-folder
  "The classpath folder of the example effects: a folder per bank and its index.edn,
   [{:id :name :effects [{:file :cell [col row]}]}], the banks and their effects in order."
  (str resource-folder "effects/"))

(defn- read-effect-banks
  [resource-fn]
  (let [banks (some-> (resource-fn (str effects-folder "index.edn")) slurp edn/read-string)]
    (if (vector? banks) banks [])))

(def ^:private !effect-banks
  (delay (read-effect-banks io/resource)))

(defn effect-banks
  "The example effect banks in order, from the index (effects-folder): [] when it
   isn't there."
  []
  @!effect-banks)

(defn effect-folder
  "The classpath folder of example effect bank id's files."
  [id]
  (str effects-folder (name id) "/"))

(defn browser-path?
  "Is path an example's folder in the file browser's Examples, read from the
   classpath, not a folder on disk?"
  [path]
  (and (string? path) (str/starts-with? path resource-folder)))

(defn- cue-entries
  [path cues layout zone-groups]
  (vec (for [[cell id] (sort-by (fn [[[col row]]] [row col]) layout)
             :let [cue (get cues id)]
             :when (map? cue)]
         {:kind :example-cue :path path :cell cell :cue cue
          :zone-groups (select-keys zone-groups (refs/cue-refs cue))
          :name (cell-file/cue-name cue)})))

(defn- effect-entries
  [path effects resource-fn]
  (vec (for [{:keys [file cell]} effects
             :let [text (some-> (resource-fn (str path file)) slurp)
                   {fx :cell fx-name :name} (when text (cell-file/effects-of text file))]
             :when fx]
         {:kind :example-effect :path path :cell cell :effects fx :name fx-name})))

(defn- list-show
  [path resource-fn]
  (let [{:keys [id name]} (u/seek #(= path (folder (:id %))) (concat examples split-examples))
        contents (some-> id (read-example resource-fn))
        cues (get-in contents ["content.edn" :chains :cue-chains])]
    (cond
      (nil? id) {:error (str path " isn't an example.")}
      (nil? cues) {:error (str "Couldn't read the example " name ".")}
      :else {:entries (cue-entries path cues
                                   (get-in contents ["project-metadata.edn" :grid :cues])
                                   (get-in contents ["hardware.edn" :zone-groups]))})))

(defn list-folder
  "The file browser's listing of an example's folder: a show's cues, row by row, each
   {:kind :example-cue :path :cell [col row] :cue :name :zone-groups (those the cue names)}, or a bank's effects in its index's
   order, {:kind :example-effect :path :cell :effects :name}; {:error text} for neither."
  ([path] (list-folder path io/resource))
  ([path resource-fn] (list-folder path resource-fn (effect-banks)))
  ([path resource-fn banks]
   (if-let [{:keys [name effects]} (some #(when (= path (effect-folder (:id %))) %) banks)]
     (let [entries (effect-entries path effects resource-fn)]
       (if (seq entries)
         {:entries entries}
         {:error (str "Couldn't read the example effects " name ".")}))
     (list-show path resource-fn))))
