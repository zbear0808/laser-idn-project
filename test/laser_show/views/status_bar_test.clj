(ns laser-show.views.status-bar-test
  "Unit tests for status bar view components."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest testing is]]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.views.status-bar :as status-bar]))

(deftest status-item-test
  (testing "a value with :shrink? gives way when the bar is too narrow, all of it in its tooltip"
    (let [[label val-label] (:children (status-bar/status-item {:label "Output" :value "60.4–60.7 fps · 3 errors" :shrink? true}))]
      (is (= :use-pref-size (:min-width label)) "the label still doesn't")
      (is (nil? (:min-width val-label)))
      (is (= "60.4–60.7 fps · 3 errors" (get-in val-label [:tooltip :text]))))))

(def ^:private two-drivers
  {:render {:avg-us 2100.0 :p95-us 3400.0 :max-us 6100.0}
   :outputs [{:driver-id :pangolin/fb3 :label "FB3" :projectors 1 :sends-per-s 61.0
              :total {:avg-us 3600.0 :p95-us 5200.0 :max-us 9000.0}
              :render-us 2100.0 :frame-us 700.0 :send-us 800.0 :wait-us 8100.0 :queued-us 29400.0}
             {:driver-id :idn :label "IDN" :projectors 2 :sends-per-s 120.0
              :total {:avg-us 3050.0 :p95-us 4100.0 :max-us 7200.0}
              :render-us 2100.0 :frame-us 610.0 :send-us 340.0 :wait-us 180.0 :queued-us nil}]})

(deftest frame-stats-texts-test
  (testing "the render, and each output driver's total a frame, in ms"
    (is (= {:render "2.1 ms (p95 3.4, max 6.1)"
            :outputs "FB3 3.6 ms +29 ms queued · IDN 3.1 ms"
            :outputs-tooltip (str "FB3, 1 laser, 61 sends/s: 3.6 ms (p95 5.2, max 9.0) = render 2.1 + frame 0.7 + send 0.8;"
                                  " waited 8.1 ms for its laser's thread; 29.4 ms queued on the device\n"
                                  "IDN, 2 lasers, 120 sends/s: 3.1 ms (p95 4.1, max 7.2) = render 2.1 + frame 0.6 + send 0.3;"
                                  " waited 0.2 ms for its laser's thread")}
           (status-bar/frame-stats-texts two-drivers))))
  (testing "nothing sends: the render alone"
    (is (= {:render "2.1 ms (p95 3.4, max 6.1)"} (status-bar/frame-stats-texts (assoc two-drivers :outputs [])))))
  (testing "no stats yet: nothing to show"
    (is (nil? (status-bar/frame-stats-texts nil)))
    (is (nil? (status-bar/frame-stats-texts {}))))
  (is (= ["Render" "Latency"] (map :label (get-in (status-bar/frame-stats-status {}) [:desc :children])))))

(defn- cue
  [col row preset-id preset-count]
  {:col col :row row :name nil :first-preset-id preset-id :preset-count preset-count :timeline? false})

(deftest playing-list-test
  (is (nil? (status-bar/playing-list [])) "nothing plays: no item")
  (is (= "A1 Circle" (status-bar/playing-list [(cue 0 0 :circle 1)])))
  (testing "each cue by its cell and the name on its cell: a custom name, or the first preset and \"+n\""
    (is (= "A1 Intro · B3 Star +2"
           (status-bar/playing-list [(assoc (cue 0 0 :circle 1) :name "Intro") (cue 2 1 :star 3)]))))
  (testing "two by name, then how many more"
    (is (= "A1 Circle · A2 Square · +2"
           (status-bar/playing-list [(cue 0 0 :circle 1) (cue 1 0 :square 1)
                                     (cue 2 0 :triangle 1) (cue 3 0 :star 1)])))
    (is (= "A1 Circle · A2 Square · +1"
           (status-bar/playing-list [(cue 0 0 :circle 1) (cue 1 0 :square 1) (cue 2 0 :triangle 1)]))))
  (testing "shows alone, and counted with the cues"
    (is (= "♪ One More Time" (status-bar/playing-list [] [{:title "One More Time"}])))
    (is (= "A1 Circle · ♪ Strobe · +1"
           (status-bar/playing-list [(cue 0 0 :circle 1)] [{:title "Strobe"} {:title "Untitled"}])))))

(deftest output-health-text-test
  (let [on (fn
             ([state errors] {:running? true :state state :errors errors})
             ([state errors status-text] {:running? true :state state :errors errors :status-text status-text}))
        streaming (fn [fps] {:state :streaming :fps fps})]
    (testing "nothing while streaming is off, or has nothing to stream: the toolbar says so"
      (is (nil? (status-bar/output-health-text {:running? false :state :stopped :errors []} nil)))
      (is (nil? (status-bar/output-health-text {:running? false :state :stopping :errors []} nil)))
      (is (nil? (status-bar/output-health-text (on :idle []) {}))))
    (testing "while none streams yet or the outputs change, what the toolbar says"
      (is (= "Starting…" (status-bar/output-health-text (on :starting [] "Starting…") nil)))
      (is (= "Starting…" (status-bar/output-health-text (on :starting [] "Starting…") {:a {:state :starting}})))
      (is (= "Updating outputs…"
             (status-bar/output-health-text (on :starting [] "Updating outputs…") {:old (streaming 59.8) :a (streaming 59.8)}))))
    (is (= "Starting…" (status-bar/output-health-text (on :streaming []) {:a {:state :starting}}))
        "on, but no projector draws yet")
    (testing "the frame rate the projectors draw"
      (is (= "59.8 fps" (status-bar/output-health-text (on :streaming []) {:a (streaming 59.8)})))
      (is (= "59.8 fps" (status-bar/output-health-text (on :streaming []) {:a (streaming 59.8) :b (streaming 59.8)})))
      (is (= "25.0–59.8 fps" (status-bar/output-health-text (on :streaming []) {:a (streaming 59.8) :b (streaming 25.0)}))
          "the slowest and the fastest")
      (is (= "59.8 fps" (status-bar/output-health-text (on :mixed [] "Streaming to 1 of 2 · 1 starting")
                                                        {:a (streaming 59.8) :b {:state :starting}}))
          "the one that streams while the other starts"))
    (testing "and how many fail"
      (is (= "59.8 fps · 1 error"
             (status-bar/output-health-text (on :error ["B: no host"])
                                            {:a (streaming 59.8) :b {:state :error :error "no host"}})))
      (is (= "2 errors"
             (status-bar/output-health-text (on :error ["A: x" "B: y"])
                                            {:a {:state :error :error "x"} :b {:state :error :error "y"}}))))
    (testing "an error while an old engine retires: no rate, as a report can be the old engine's, but what the toolbar says"
      (is (= "Updating outputs… · 1 error"
             (status-bar/output-health-text (assoc (on :error ["A: open failed"] "Updating outputs… · 1 error") :retiring? true)
                                            {:old (streaming 59.8) :a {:state :error :error "open failed"}}))))))

(deftest output-health-shows-no-retiring-engine-test
  (let [health (fn [status]
                 (select-keys (status-bar/output-health
                               {:fx/context (fx/create-context
                                             (-> (domains/build-initial-state)
                                                 (assoc-in [:backend :streaming :running?] true)
                                                 (assoc-in [:backend :streaming :status] status))
                                             state/cache-factory)})
                              [:value :tooltip]))]
    (testing "an output fails while an old engine, still streaming, retires: not the old engine's rate"
      (is (= {:value "Updating outputs… · 1 error" :tooltip "Updating outputs… · 1 error\na: open failed"}
             (health {:engines 2 :wanted 1 :pending? true
                      :projectors {:old {:state :streaming :fps 59.8} :a {:state :error :error "open failed"}}}))))
    (testing "while only a command is pending, every report is of a wanted output: its rate shows"
      (is (= {:value "59.8 fps · 1 error" :tooltip "59.8 fps · 1 error\nb: open failed"}
             (health {:engines 2 :wanted 2 :pending? true
                      :projectors {:a {:state :streaming :fps 59.8} :b {:state :error :error "open failed"}}}))))))
