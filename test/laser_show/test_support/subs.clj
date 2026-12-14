(ns laser-show.test-support.subs
  "The fixtures and helpers the subs tests share: states, a context over
   them, and counters of how often a sub runs."
  (:require
   [cljfx.api :as fx]
   [clojure.core.cache :as cache]
   [laser-show.animation.registries :as registries]
   [laser-show.events.handlers :as handlers]
   [laser-show.state.core :as state]
   [laser-show.state.domains :as domains]
   [laser-show.test-support.vibe-starter :as vibe-starter]))

(def cue-chain {:name "Intro"
                :items [{:type :group
                         :items [{:type :preset :preset-id :circle}
                                 {:type :preset :preset-id :star}]}
                        {:type :preset :preset-id :wave}]})

(def base-state
  (-> (domains/build-initial-state)
      (assoc-in [:chains :cue-chains] {[0 0] cue-chain
                                       [1 0] {:items [{:type :preset :preset-id :line}]}})
      (assoc-in [:chains :effect-chains] {[0 0] {:name "FX"
                                                 :active? true
                                                 :items [{:type :effect :effect-id :scale}
                                                         {:type :effect :effect-id :rotate}]}})
      (assoc-in [:playback :active-cues] {[0 0] {:run #uuid "00000000-0000-0000-0000-000000000001"}})
      (assoc-in [:grid :selected-cell] [0 0])))

(defn context [s]
  (fx/create-context s state/cache-factory))

(defn waiting-to-learn
  [s target-action]
  (assoc-in s [:ui :input-learn :active] {:learn-id #uuid "00000000-0000-0000-0000-0000000024c1" :owner :binding
                                          :capture (if (= :macro (:type target-action)) :continuous :press)
                                          :document-id (get-in s [:project :document-id])
                                          :target-action target-action}))

(defn status-write
  [ctx]
  (fx/swap-context ctx update-in [:backend :timecode :at-ms] (fnil inc 0)))

(defn comparison-context
  [s]
  (fx/create-context s #(cache/lru-cache-factory % :threshold 4096)))

(def grid-cells (for [row (range 4) col (range 8)] [col row]))

(defn counting
  [vars f]
  (let [counts (atom {})]
    (with-redefs-fn (into {} (for [[v kind] vars :let [body @v]]
                               [v (fn [ctx & args]
                                    (swap! counts update [kind (vec args)] (fnil inc 0))
                                    (apply body ctx args))]))
      #(f counts))))

(def hit-key {:source :midi :channel 0 :note 36})

(defn vibe-state
  []
  (-> (vibe-starter/state)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:config :input :trigger-map] {hit-key {:type :vibe :role :hit}})))

(defn handle
  [ctx event]
  (fx/swap-context ctx (fn [s]
                         (loop [s s event event]
                           (let [{s' :state next-event :dispatch} (handlers/handle-event (merge {:time 0} event {:state s}))]
                             (if next-event
                               (recur (or s' s) next-event)
                               (or s' s)))))))

(def dialog-u1 #uuid "00000000-0000-0000-0000-00000000d1a1")

(defn counted-calls
  [v]
  (let [calls (atom 0)
        original @v]
    [calls (fn [& args] (swap! calls inc) (apply original args))]))

(defn edit-steps
  [s shown edits]
  (loop [s s ctx (context s) edits edits acc []]
    (let [acc (conj acc [s ctx (shown ctx)])]
      (if-let [[edit & more] (seq edits)]
        (recur (edit s) (fx/swap-context ctx edit) more acc)
        acc))))

(defn runs-per-edit
  [vars s demand edits]
  (let [runs (atom {})
        counted (into {} (map (fn [[v k]] (let [f @v] [v (fn [& args] (swap! runs update k (fnil inc 0)) (apply f args))])))
                      vars)]
    (with-redefs-fn counted
      #(loop [ctx (doto (context s) demand) [edit & more] edits acc []]
         (if-not edit
           acc
           (let [ctx' (fx/swap-context ctx edit)]
             (reset! runs {})
             (demand ctx')
             (recur ctx' more (conj acc @runs))))))))

(defn published
  [ctx]
  (handle ctx (registries/published-event)))
