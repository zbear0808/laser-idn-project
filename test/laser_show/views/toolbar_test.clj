(ns laser-show.views.toolbar-test
  "The toolbar's decisions as data: the Link button per Link state, what the BPM field
   takes, and the streaming status as descriptions (text, colour, Stop, failing lasers)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.test-support.desc :as desc]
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

(def ^:private indicators
  #{"status-indicator-connected" "status-indicator-connecting" "status-indicator-disconnected" "status-indicator-off"})

(deftest toolbar-dot-is-grey-when-off-test
  (let [s0 (assoc (desc/starter-state) :projectors {:a {:name "Laser L" :host "10.0.0.9" :enabled? true}})
        dot #(filterv indicators (desc/style-classes (desc/main-window % :grid) "streaming-indicator"))]
    (is (= ["status-indicator-off"] (dot s0)) "Stream off at launch: grey, not red")
    (is (= ["status-indicator-off"] (dot (-> s0 (assoc-in [:projectors :a :enabled?] false)
                                             (assoc-in [:backend :streaming :running?] true)
                                             (assoc-in output-runtime/status-path {:engines 0 :wanted 0 :pending? false :projectors {}}))))
        "Stream on with no laser On: grey too")))

(deftest toolbar-follows-published-start-progress-test
  (let [projector (fn [n host] {:name n :host host :enabled? true})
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
        (let [tree (desc/main-window (assoc-in s0 output-runtime/status-path status) :grid)]
          (is (= text (:text (desc/by-id tree "streaming-status-label"))))
          (is (= [indicator] (filterv indicators (desc/style-classes tree "streaming-indicator"))))
          (is (= "Stop streaming" (:text (desc/by-id tree "stream-btn"))))
          (is (= tooltip (desc/tooltip tree "streaming-status-label")) "the errors, by name; gone once none fails"))))))

(deftest stream-button-says-what-it-stops-test
  (let [s0 (desc/starter-state)
        off (desc/main-window s0 :grid)
        on (desc/main-window (assoc-in s0 [:backend :streaming :running?] true) :grid)]
    (is (= "Stream" (:text (desc/by-id off "stream-btn"))))
    (is (= "Open a stream to every laser that is on." (desc/tooltip off "stream-btn")))
    (is (= "Stop streaming" (:text (desc/by-id on "stream-btn"))) "not the transport's Stop")
    (is (= (str "Close every laser's stream. They go dark, and Stream opens them again. "
                "BLACKOUT (Esc) goes dark at once and keeps the streams open.")
           (desc/tooltip on "stream-btn")))))

(deftest the-toolbar-has-no-play-button-test
  (let [tree (desc/main-window (desc/starter-state) :grid)]
    (is (nil? (desc/by-id tree "play-btn")))
    (is (nil? (desc/by-id tree "stop-btn")))
    (is (= {:event/type :transport/retrigger} (:on-action (desc/by-id tree "retrigger-btn"))))))

(deftest status-band-tone-classes-test
  (let [band-classes #(set (desc/style-classes (desc/main-window % :grid) "status-band"))
        base (assoc (desc/starter-state) :projectors {:a {:name "Laser L" :host "10.0.0.9" :enabled? true}})
        failing (-> base
                    (assoc-in [:backend :streaming :running?] true)
                    (assoc-in output-runtime/status-path
                              {:engines 1 :wanted 1 :pending? false
                               :projectors {:a {:state :error :error "open failed"}}}))
        estop (assoc-in base [:vibe-runtime :estop?] true)]
    (is (contains? (band-classes base) "status-band-off"))
    (is (contains? (band-classes failing) "status-band-fault"))
    (is (contains? (band-classes estop) "status-band-dark"))))
