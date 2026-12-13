(ns laser-show.views.chrome-reads-test
  "What the chrome that is always on screen (the toolbar, the tab bar and
   the status bar) runs for the writes a show makes and for those set-up
   makes (tech-debt plan 11 P1). The vibe lint runs once for each projector
   write and each edit to a cell a vibe names (decision 11.2), and for
   nothing the show clock or the output runtime writes. Mounted with
   views.harness on the app's cache, the selectors' bodies counted around
   it."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.events.handlers :as handlers]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.subs :as subs]
            [laser-show.test-support.starter :as starter]
            [laser-show.views.harness :as harness]
            [laser-show.views.root :as root]
            [laser-show.views.status-bar :as status-bar]
            [laser-show.views.toolbar :as toolbar]))

(def ^:private watched
  {#'subs/vibe-lint :lint
   #'subs/connection-status :connection
   #'subs/low-fps-projectors :low-fps
   #'subs/playing-cues :playing-cues
   #'subs/vibes-tab-label :tab-label})

(defn- streaming
  [fps]
  {:engines 2 :wanted 2 :pending? false
   :projectors {:p1 {:state :streaming :fps fps} :p2 {:state :streaming :fps 60.0}}})

(defn- show-clock-status
  [state mtc-text]
  (:state (handlers/handle-event {:event/type :show-clock/status
                                  :status {:timecode {:state :running :fps 25 :text mtc-text}
                                           :cue-warnings {}
                                           :automation {}}
                                  :state state})))

(def ^:private chrome-show
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)
      (starter/apply-starter-effects)
      (assoc :projectors {:p1 (assoc (harness/projector 1) :safety {:limit [-0.9 -0.9 0.9 0.9] :blocked []})
                          :p2 (assoc (harness/projector 2) :safety {:limit [-0.8 -0.8 0.8 0.8] :blocked []})})
      (assoc-in [:backend :streaming :running?] true)
      (assoc-in [:backend :streaming :status] (streaming 59.8))
      (show-clock-status "00:00:01:00")))

(def ^:private chrome
  {:fx/type :v-box
   :children [{:fx/type toolbar/toolbar}
              {:fx/type @#'root/tab-bar}
              {:fx/type status-bar/status-bar}]})

(defn- chrome-runs
  [changes]
  (let [runs (atom {})
        counted (into {} (map (fn [[v k]] (let [f @v] [v (fn [& args] (swap! runs update k (fnil inc 0)) (apply f args))])))
                      watched)
        none (zipmap (vals watched) (repeat 0))]
    (rest (with-redefs-fn counted
            #(harness/each-render chrome-show state/cache-factory chrome changes
                                  (fn [step]
                                    (let [selectors @runs]
                                      (reset! runs {})
                                      {:views (count (:ran step)) :selectors (merge none selectors)})))))))

(deftest show-time-writes-leave-the-lint-alone-test
  (let [[unrelated clock output]
        (chrome-runs [harness/unrelated
                      #(show-clock-status % "00:00:01:01")
                      #(assoc-in % [:backend :streaming :status] (streaming 60.1))])]
    (is (= {:views 0 :selectors {:lint 0 :connection 0 :low-fps 0 :playing-cues 0 :tab-label 0}} unrelated)
        "nothing runs for a write no view reads")
    (is (= {:lint 0 :connection 0 :low-fps 0 :playing-cues 0 :tab-label 0} (:selectors clock))
        "the show clock's status (MTC, cue warnings, automation) runs none of them")
    (is (= {:lint 0 :connection 1 :low-fps 1 :playing-cues 0 :tab-label 0} (:selectors output))
        "a laser's new frame rate runs the streaming status and the LOW FPS chip, not the lint")))

(deftest set-up-writes-rerun-the-lint-test
  (let [[dragged slid]
        (chrome-runs [#(assoc-in % [:projectors :p1 :safety :limit] [-0.85 -0.9 0.9 0.9])
                      #(assoc-in % [:chains :cue-chains [0 0] :items 0 :params :radius] 0.6)])]
    (is (= {:views 0 :selectors {:lint 1 :connection 1 :low-fps 1 :playing-cues 0 :tab-label 0}} dragged)
        "a step of a safety-zone drag runs the lint once (W1), and what reads the projectors' names; no view")
    (is (= {:views 0 :selectors {:lint 1 :connection 0 :low-fps 0 :playing-cues 0 :tab-label 0}} slid)
        "a parameter of a cue Shapes hits runs the lint once (W2); no view")))
