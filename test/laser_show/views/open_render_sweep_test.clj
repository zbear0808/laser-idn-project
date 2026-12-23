(ns laser-show.views.open-render-sweep-test
  "Every number test-support.open-sweep's saved show holds, made ##NaN, ##Inf, text or
   nil, opened as Open opens it, then each screen that shows it mounted with what holds
   the number selected: no screen may throw. A show's :timeline/length
   isn't swept. laser-show.services.open-sweep-test plays the same shows."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.registries :as registries]
            [laser-show.state.grid :as grid]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.open-sweep :as sweep]
            [laser-show.views.harness :as harness]
            [laser-show.views.root :as root]))

(def ^:private dialogs (into {} root/dialog-registry))

(defn- dialog-content
  [{:keys [fx/context dialog-id]}]
  (:content ((deref (dialogs dialog-id)) {:fx/context context})))

(defn- dialog
  [dialog-id event selected]
  {:events [event] :selected selected :desc {:fx/type dialog-content :dialog-id dialog-id}})

(defn- tab
  [id]
  {:events [{:event/type :ui/set-active-tab :tab-id id}] :desc {:fx/type root/main-layout}})

(defn- held-id
  [state path n]
  (when (< n (count path))
    (:id (get-in state (subvec path 0 n)))))

(defn- cue-screens
  [state [_ _ id field :as path]]
  (let [k (grid/cue-key id)
        [col row] (grid/slot-of state k)
        items? (= :items field)]
    (cond-> [(dialog :cue-chain-editor {:event/type :cue-chain/open-editor :col col :row row}
                     (when items?
                       {[:cue-chain col row] (held-id state path 5)
                        [:item-effects col row] (when (= :effects (get path 5)) (held-id state path 7))}))]
      (not items?) (conj (tab :grid))
      (= :target-steps field) (conj (dialog :step-grid-editor {:event/type :step-grid/open :cue-key k} nil)))))

(defn- effect-cell-screens
  [state [_ _ id :as path]]
  (let [[col row] (grid/slot-of state (grid/fx-key id))]
    [(dialog :effect-chain-editor {:event/type :effect-chain/open-editor :col col :row row}
             {[:effect-chain col row] (held-id state path 5)})]))

(defn- show-screens
  [state [_ _ id field _ in-track :as path]]
  (let [track (when (= :tracks field)
                (held-id state path (if (= :items in-track) 7 5)))]
    (cond-> [(-> (dialog :timeline-cue-editor {:event/type :shows/open-editor :show-id id}
                         {[:timeline-tracks id] track})
                 (assoc :clip (when (= :items field) (held-id state path 5)) :show-id id))]
      (not (#{:items :tracks} field)) (conj (tab :shows)))))

(defn- screens-of
  [state [_ & path]]
  (let [[root kind id :as path] (vec path)]
    (case (when (= :chains root) kind)
      :cue-chains (cue-screens state path)
      :effect-chains (effect-cell-screens state path)
      :shows (show-screens state path)
      :projector-effects [(assoc (tab :projectors) :laser id
                                 :selected {[:projector-effects id] (held-id state path 5)})]
      (mapv tab [:grid :vibes :perform :shows :effects :projectors :zones :settings]))))

(defn- on-screen
  [state {:keys [events selected clip show-id laser]}]
  (cond-> (reduce-kv (fn [s component-id id] (cond-> s (some? id) (harness/selected component-id #{id})))
                     (apply desc/run state events)
                     selected)
    clip (assoc-in [:ui :timeline-editor show-id :selection] #{clip})
    laser (assoc-in [:projector-ui :active-projector] laser)))

(defn- trouble
  [state screen]
  (try (harness/mounted (on-screen state screen) harness/lru-512 (:desc screen) [] (constantly nil))
       (catch Throwable e
         (str (.getSimpleName (class e)) " " (ex-message e) " at "
              (first (filter #(str/includes? (str %) "laser_show") (.getStackTrace e)))))))

(defn- show-length?
  [[_ _ shows _ field]]
  (and (= :shows shows) (= :timeline/length field)))

(deftest every-saved-number-made-bad-still-draws-test
  (let [base (desc/run (sweep/base-state) (registries/published-event))
        files (persistent/project-files base)
        opened #(persistent/apply-loaded-project base % "/tmp/x.zip")
        as-saved (opened files)
        swept (into {} (remove (comp show-length? val)) (sweep/swept-paths files))
        screens (into {} (map (juxt identity #(screens-of as-saved %))) (vals swept))
        failures (for [p (vals swept) b sweep/bad-values
                       :let [state (opened (assoc-in files p b))]
                       screen (screens p)
                       :let [r (trouble state screen)]
                       :when r]
                   [p b (:events screen) r])]
    (is (< 200 (count swept)) "the show holds the saved numbers")
    (is (empty? (for [screen (distinct (mapcat val screens))
                      :let [r (trouble as-saved screen)]
                      :when r]
                  [(:events screen) r]))
        "the show as saved")
    (is (empty? failures) (str/join "\n" (map pr-str failures)))))
