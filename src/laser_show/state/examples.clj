(ns laser-show.state.examples
  "The example shows the app ships, converted from BEYOND's 5.8 workspace
   (resources/examples/SOURCES.md): File > Open Example opens one as File >
   New opens the default show, with no file."
  (:require [clojure.java.io :as io]
            [laser-show.state.persistent :as persistent]))

(def examples
  "The shipped examples in menu order: :id names its folder under
   resource-folder, :name is the menu item."
  [{:id :sheets-1 :name "Sheets 1"}
   {:id :waves-1 :name "Waves 1"}
   {:id :cones-1 :name "Cones 1"}
   {:id :boxes-1 :name "Boxes 1"}
   {:id :fans-of-beams-1 :name "Fans of Beams 1"}
   {:id :mixed-2 :name "Mixed 2"}
   {:id :classic-statics :name "Classic Statics"}
   {:id :abstracts-2 :name "Abstracts 2"}])

(def resource-folder
  "The classpath folder of the examples: resources/examples/ in a checkout,
   examples/ in the jar."
  "examples/")

(defn example
  "The entry of examples with id, nil when there is none."
  [id]
  (some #(when (= id (:id %)) %) examples))

(defn folder
  "The classpath folder of example id's members."
  [id]
  (str resource-folder (name id) "/"))

(defn read-example
  "Example id's contents as read-project gives a zip
   (persistent/read-show-resource), nil when id isn't one of examples or it
   doesn't read."
  ([id] (read-example id io/resource))
  ([id resource-fn]
   (when (example id)
     (persistent/read-show-resource (folder id) resource-fn))))
