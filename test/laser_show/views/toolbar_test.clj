(ns laser-show.views.toolbar-test
  "The toolbar's decisions as data: what the Link button shows and does in
   each state of Link, and what the BPM field takes."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.toolbar :as toolbar]))

(def ^:private offline
  {:carabiner-connected? false :connecting nil :link-enabled? false :sync-enabled? false :link-bpm nil :link-peers 0})

(deftest link-button-follows-the-link-status-test
  (testing "not connected: one click connects Carabiner"
    (is (= {:tooltip "Carabiner not connected — click to connect"
            :event {:event/type :timing/carabiner-connect} :disable? false :active? false}
           (toolbar/link-button offline))))
  (testing "a connect waits: nothing to click twice"
    (is (= {:tooltip "Connecting to Carabiner…"
            :event {:event/type :timing/carabiner-connect} :disable? true :active? false}
           (toolbar/link-button (assoc offline :connecting 3)))))
  (testing "connected: the next click enables Link"
    (is (= {:tooltip "Carabiner ready - Click to enable Link"
            :event {:event/type :timing/link-toggle} :disable? false :active? false}
           (toolbar/link-button (assoc offline :carabiner-connected? true)))))
  (let [enabled (assoc offline :carabiner-connected? true :link-enabled? true :link-bpm 128.0 :link-peers 2)]
    (testing "Link on: the click toggles following its tempo"
      (is (= {:tooltip "Link enabled (128.0 BPM, 2 peers)\nClick to enable BPM sync"
              :event {:event/type :timing/toggle-link-sync} :disable? false :active? false}
             (toolbar/link-button enabled)))
      (is (= "Link enabled (waiting for tempo, 2 peers)\nClick to enable BPM sync"
             (:tooltip (toolbar/link-button (assoc enabled :link-bpm nil))))))
    (testing "following Link's tempo: shown active"
      (is (= {:tooltip "Syncing BPM from Ableton Link (128.0 BPM, 2 peers)\nClick to stop BPM sync"
              :event {:event/type :timing/toggle-link-sync} :disable? false :active? true}
             (toolbar/link-button (assoc enabled :sync-enabled? true)))))
    (testing "a dropped connection turns Link off: connect again, no longer shown following Link"
      (is (= (toolbar/link-button offline)
             (toolbar/link-button (assoc enabled :carabiner-connected? false :link-enabled? false :sync-enabled? true)))))))

(deftest parse-bpm-takes-a-positive-finite-tempo-test
  (is (= 128.0 (toolbar/parse-bpm "128")))
  (is (= 99.5 (toolbar/parse-bpm " 99.5 ")))
  (doseq [typed ["fast" "0" "-90" "" "NaN" "Infinity"]]
    (is (nil? (toolbar/parse-bpm typed)) (pr-str typed))))
