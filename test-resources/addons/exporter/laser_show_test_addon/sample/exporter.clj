(ns laser-show-test-addon.sample.exporter
  "A sample exporter: a line of text per frame, how many points it has, for each
   picture it is given, or a line per effect. Its helper namespace is only required
   while it exports, so that require finds it only if the caller's context classloader
   is the add-on's own."
  (:require [laser-show.output.api :as api]))

(defn- write-picture! [{:keys [name zone frames]} prefix write!]
  (let [line #(write! (.getBytes (str % "\n") "UTF-8"))]
    (line (str name (when zone (str " / " zone))))
    (reduce (fn [i frame]
              (line (str prefix i " " (api/point-count frame)))
              (inc i))
            0 frames)))

(def exporter
  {:id :test/points
   :name "Point counts"
   :extension "txt"
   :kinds #{:cue :show :page :effects}
   :fields [{:key :prefix :label "Prefix" :type :string :default "frame "}]
   :export! (fn [{:keys [kind config cues effects] :as request} write!]
              (requiring-resolve 'laser-show-test-addon.sample.helper/describe)
              (case kind
                (:cue :show) (write-picture! request (:prefix config) write!)
                :page (run! #(write-picture! % (:prefix config) write!) cues)
                :effects (doseq [{:keys [effect-id samples]} effects]
                           (write! (.getBytes (str effect-id " " (count samples) "\n") "UTF-8"))))
              nil)})
