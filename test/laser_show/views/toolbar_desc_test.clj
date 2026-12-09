(ns laser-show.views.toolbar-desc-test
  "The toolbar's streaming status for the status the output runtime
   published ([:backend :streaming :status], :output/write-status), as
   descriptions (test-support.desc): the text, the indicator's colour, Stop,
   and the failing lasers by name in the tooltip. The buttons and keys are
   laser-show.ui-test.toolbar-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.root :as root]))

(def ^:private indicators
  #{"status-indicator-connected" "status-indicator-connecting" "status-indicator-disconnected"})

(deftest toolbar-follows-published-start-progress-test
  (let [projector (fn [n host] {:name n :host host :enabled? true :zone-groups [:all]})
        starting {:state :starting}
        streams {:state :streaming :fps 59.8}
        s0 (-> (desc/starter-state)
               (assoc :projectors {:a (projector "Laser L" "10.0.0.9")
                                   :b (projector "Laser R" "10.0.0.10")})
               (assoc-in [:backend :streaming :running?] true))]
    (doseq [[status text indicator tooltip]
            [[{:engines 2 :wanted 2 :pending? false :projectors {:a starting :b starting}}
              "Starting…" "status-indicator-connecting" nil]
             [{:engines 2 :wanted 2 :pending? false :projectors {:a streams :b starting}}
              "Streaming to 1 of 2 · 1 starting" "status-indicator-connecting" nil]
             [{:engines 1 :wanted 2 :pending? false :projectors {:a streams :b {:state :error :error "open failed"}}}
              "Streaming to 1 of 2 · 1 error" "status-indicator-disconnected" "Laser R: open failed"]
             [{:engines 2 :wanted 2 :pending? false :projectors {:a streams :b streams}}
              "Streaming to 2 of 2" "status-indicator-connected" nil]]]
      (testing text
        (let [tree (desc/render (desc/context (assoc-in s0 output-runtime/status-path status)) {:fx/type root/main-layout})]
          (is (= text (:text (desc/by-id tree "streaming-status-label"))))
          (is (= [indicator] (filterv indicators (desc/style-classes tree "streaming-indicator"))))
          (is (= "Stop" (:text (desc/by-id tree "stream-btn"))))
          (is (= tooltip (desc/tooltip tree "streaming-status-label")) "the errors, by name; gone once none fails"))))))
