(ns laser-show.output.exporter
  "The exporter registry: a runtime atom {exporter-id exporter}, an exporter a map
   of data and one fn, :export!, that turns a cue, a show, the cue grid or an effects
   cell into a file's bytes. Add-ons bring them at startup; the app has none of its own.
   descriptors is the fn-free copy app state holds."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [laser-show.output.driver :as driver]
            [laser-show.output.fields :as fields]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def kinds
  "What an exporter can take: a cue, a timeline show (a file per zone), the cue grid as
   one page, an effects cell."
  #{:cue :show :page :effects})

(def most-points
  "The most points a frame given to an exporter has, when it sets no :max-points."
  65535)

(def ^:private required-keys
  [:id :name :extension :kinds :fields :export!])

(defonce ^:private !exporters
  (atom {}))

(defn validate
  "What's wrong with exporter against the exporter contract: a vector of problem
   strings, empty when it is valid."
  [exporter]
  (if-not (map? exporter)
    ["an exporter must be a map"]
    (let [{:keys [id name extension max-points export!] takes :kinds} exporter
          given (fn [k ok?] (and (contains? exporter k) (not ok?)))]
      (cond-> (into [] (comp (remove #(contains? exporter %)) (map #(str "missing " %))) required-keys)
        (given :id (qualified-keyword? id)) (conj ":id must be a qualified keyword")
        (given :name (and (string? name) (not (str/blank? name)))) (conj ":name must be text")
        (given :extension (and (string? extension) (re-matches #"[A-Za-z0-9]{1,16}" extension)))
        (conj ":extension must be 1 to 16 letters and digits")
        (given :kinds (and (set? takes) (seq takes) (set/subset? takes kinds)))
        (conj ":kinds must be a set of :cue :show :page :effects")
        (contains? exporter :fields) (into (fields/problems (:fields exporter)))
        (given :max-points (fields/whole-in-range {:min 1 :max most-points} max-points))
        (conj (str ":max-points must be a whole number from 1 to " most-points))
        (given :export! (fn? export!)) (conj ":export! must be a function")))))

(defn lookup
  "The registered exporter with id, or nil."
  [id]
  (get @!exporters id))

(defn register!
  "Add exporter to the registry. Throws an ex-info with :problems when it is invalid or
   its id is taken. Returns exporter."
  [exporter]
  (let [id (:id exporter)
        refuse #(throw (ex-info (str "Invalid exporter " (pr-str id)) {:exporter id :problems %}))]
    (some-> (seq (validate exporter)) vec refuse)
    (let [[old _] (swap-vals! !exporters #(if (contains? % id) % (assoc % id exporter)))]
      (when (contains? old id)
        (refuse [(str "Exporter id " id " is already taken")])))
    exporter))

(defn unregister!
  "Take the exporter with id out of the registry."
  [id]
  (swap! !exporters dissoc id)
  nil)

(defn registered
  "Every registered exporter map."
  []
  (vec (vals @!exporters)))

(defn descriptors
  "{id {:id :name :extension :kinds :fields :addon}} of every registered exporter,
   without its fn, for app state. :addon is the add-on that brought it."
  []
  (update-vals @!exporters
               #(assoc (select-keys % [:id :name :extension :kinds :fields]) :addon (::driver/addon %))))
