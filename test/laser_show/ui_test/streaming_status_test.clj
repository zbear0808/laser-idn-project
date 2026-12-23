(ns laser-show.ui-test.streaming-status-test
  "The toolbar's streaming status and the projector dot show what the output
   runtime reports is actually streaming, against the fake DAC (and with no
   projector enabled, that, with a link to the Projectors tab); the Host,
   Port and Scan rate fields apply on Enter or focus loss, not per keystroke."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.animation.frame :as frame]
            [laser-show.app :as app]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.css.core :as css]
            [laser-show.dev-config :as dev-config]
            [laser-show.events.core :as events]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.profiling.frame-profiler :as profiler]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.net UnknownHostException]
           [javafx.scene Node Parent]
           [javafx.scene.control Labeled]
           [javafx.scene.paint Color]
           [javafx.scene.shape Circle]))

(def ^:dynamic *dac* nil)

(defn- with-fake-dac [f]
  (let [fake (dac/start!)]
    (try
      (binding [*dac* fake] (f))
      (finally
        (output-runtime/drain! 2000)
        (dac/stop! fake)))))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app with-fake-dac)

(defn- projector [service-id host]
  {:name (str "Fake " service-id) :host host :port (:port *dac*) :service-id service-id
   :enabled? true :output-config {:color-bit-depth 8 :xy-bit-depth 16}})

(defn- with-unresolvable
  [host f]
  (let [resolve! @#'idn-driver/target-address!]
    (with-redefs-fn {#'idn-driver/target-address! (fn [engine]
                                                    (if (= host (:target-host engine))
                                                      (throw (UnknownHostException. (str host ": unknown host")))
                                                      (resolve! engine)))}
      f)))

(defn- fill-of [selector]
  (.getFill ^Circle (ui/query selector)))

(deftest toolbar-shows-streaming-n-of-m-test
  (let [robot (ui/robot)]
    (events/write-state! assoc :projectors {:a (projector 1 "127.0.0.1")
                                            :b (assoc (projector 2 "127.0.0.1") :enabled? false)})
    (ui/assert-text! "#streaming-status-label" "Not streaming")
    (ui/assert-text! "#stream-btn" "Stream")
    (ui/click! robot "#stream-btn")
    (ui/assert-text! "#stream-btn" "Stop streaming")
    (ui/assert-text! "#streaming-status-label" "Streaming to 1 of 1")
    (ui/assert-visible! ".status-indicator-connected")
    (ui/click! robot "#stream-btn")
    (ui/assert-text! "#streaming-status-label" "Not streaming")
    (ui/assert-text! "#stream-btn" "Stream")
    (is (dac/quiet? *dac* 300) "nothing streams after Stop")))

(deftest toolbar-counts-errors-test
  (with-unresolvable "unresolvable.test"
    (fn []
      (let [robot (ui/robot)]
        (events/write-state! assoc :projectors {:a (projector 1 "127.0.0.1")
                                                :b (projector 2 "unresolvable.test")})
        (ui/click! robot "#stream-btn")
        (ui/assert-text! "#streaming-status-label" "Streaming to 1 of 2 · 1 error")
        (ui/click! robot "#stream-btn")
        (ui/assert-text! "#streaming-status-label" "Not streaming")))))

(deftest ^:os-specific status-bar-labels-are-never-cut-off-test
  (with-redefs [dev-config/dev-mode? (constantly false)]
    (app/start-test!)
    (ui/sync-fx!)
    (ui/set-size! (ui/main-window) 1200 800)
    (events/write-state! tg/with-cue [0 0]
                         {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []}]})
    (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
    (ui/wait-for! #(some? (ui/query "#status-playing")))
    (let [p (fn [n] {:name n :host "10.0.0.9" :enabled? true})]
      (events/write-state!
       #(-> %
            (assoc :projectors {:a (p "Busy one") :b (p "Nova stage left") :c (p "Reopen one") :d (p "Status one") :e (p "Stuck one")})
            (assoc-in [:backend :streaming :running?] true)
            (assoc-in [:backend :streaming :status]
                      {:engines 5 :wanted 5 :pending? false
                       :projectors {:a {:state :error :error "In use by ShowCtl on 10.0.0.3" :busy? true}
                                    :b {:state :error :error "Output driver :acme/nova is not installed"}
                                    :c {:state :streaming :fps 60.7}
                                    :d {:state :streaming :fps 60.4}
                                    :e {:state :error :kind :stuck :error "The output driver is not responding"}}}))))
    (with-redefs [profiler/recent-stats (constantly {:render {:avg-us 346.0 :p95-us 1043.0 :max-us 2221.0}
                                                     :outputs [{:driver-id :idn :label "IDN" :projectors 4 :sends-per-s 240.0
                                                                :total {:avg-us 943.0 :p95-us 2526.0 :max-us 12451.0}
                                                                :render-us 346.0 :frame-us 300.0 :send-us 297.0
                                                                :wait-us 150.0 :queued-us nil}
                                                               {:driver-id :pangolin/fb3 :label "FB3" :projectors 1 :sends-per-s 61.0
                                                                :total {:avg-us 3600.0 :p95-us 5200.0 :max-us 9000.0}
                                                                :render-us 346.0 :frame-us 700.0 :send-us 2554.0
                                                                :wait-us 8100.0 :queued-us 29400.0}]})]
      (show-clock/tick! (System/nanoTime))
      (show-clock/tick! (System/nanoTime)))
    (ui/wait-for! #(= "0.3 ms (p95 1.0, max 2.2)" (ui/node-text "#status-frame-render")))
    (ui/wait-for! #(= "60.4–60.7 fps · 3 errors" (ui/node-text "#status-output-health")))
    (let [labels (ui/on-fx-thread
                  #(vec (filter (fn [n] (and (instance? Labeled n) (.isVisible ^Node n) (seq (.getText ^Labeled n))))
                                (tree-seq (fn [n] (instance? Parent n))
                                          (fn [^Parent n] (seq (.getChildrenUnmodifiable n)))
                                          (ui/query "#status-bar")))))
          summary (ui/query "#status-output-health")
          outputs (ui/query "#status-frame-outputs")]
      (is (<= 8 (count labels)) "Playing, the render, the outputs and Output, each a label and a value, for every user")
      (doseq [^Labeled l labels :when (not (#{summary outputs} l))]
        (is (= (.getText l) (ui/shown-text l)) (str "\"" (.getText l) "\" isn't cut off")))
      (testing "the latency gives way too, each driver's whole line in its tooltip"
        (is (= "IDN 0.9 ms · FB3 3.6 ms +29 ms queued" (ui/node-text "#status-frame-outputs")))
        (is (str/includes? (str (ui/on-fx-thread #(some-> (.getTooltip ^Labeled outputs) .getText)))
                           "FB3, 1 laser, 61 sends/s: 3.6 ms (p95 5.2, max 9.0) = render 0.3 + frame 0.7 + send 2.6")))
      (testing "the output summary gives way, all of it in its tooltip"
        (is (str/includes? (str (ui/on-fx-thread #(some-> (.getTooltip ^Labeled summary) .getText)))
                           "60.4–60.7 fps · 3 errors"))
        (is (str/includes? (str (ui/on-fx-thread #(some-> (.getTooltip ^Labeled summary) .getText)))
                           "Stuck one: The output driver is not responding")
            "and the errors")))))

(deftest no-projectors-enabled-links-to-the-projectors-tab-test
  (let [robot (ui/robot)]
    (events/write-state! assoc :projectors {:b (assoc (projector 2 "127.0.0.1") :enabled? false)})
    (ui/click! robot "#stream-btn")
    (ui/assert-text! "#streaming-status-label" "No projectors enabled")
    (ui/assert-text! "#stream-btn" "Stop streaming")
    (ui/assert-visible! "#streaming-projectors-link")
    (ui/click! robot "#streaming-projectors-link")
    (ui/wait-for! #(= :projectors (get-in (state/get-raw-state) [:ui :active-tab])))
    (testing "enabling one streams it, and the link goes"
      (events/write-state! assoc-in [:projectors :b :enabled?] true)
      (events/dispatch! {:event/type :idn/start-multi-streaming})
      (ui/assert-text! "#streaming-status-label" "Streaming to 1 of 1")
      (ui/wait-for! #(not (ui/visible? "#streaming-projectors-link"))))
    (ui/click! robot "#stream-btn")
    (ui/assert-text! "#streaming-status-label" "Not streaming")))

(deftest projector-dot-shows-status-test
  (with-unresolvable "unresolvable.test"
    (fn []
      (let [robot (ui/robot)]
        (events/write-state! assoc :projectors {:a (projector 1 "127.0.0.1")
                                                :b (projector 2 "unresolvable.test")})
        (ui/click! robot "#projectors-tab")
        (ui/wait-for! #(some? (ui/query "#projector-dot-a")))
        (is (= (Color/web (css/text-muted)) (fill-of "#projector-dot-a")) "not streaming")
        (ui/click! robot "#stream-btn")
        (ui/wait-for! #(= (Color/web (css/green)) (fill-of "#projector-dot-a")))
        (ui/wait-for! #(= (Color/web (css/red)) (fill-of "#projector-dot-b")))
        (ui/wait-for! #(str/starts-with? (str (ui/node-text "#projector-status-a")) "Streaming"))
        (ui/assert-text! "#projector-status-b" "Can't find host")
        (is (str/includes? (ui/tooltip-text "#projector-status-b") "can't find unresolvable.test on the network")
            "the error says why, in words")
        (is (str/includes? (ui/tooltip-text "#projector-status-b") "(java.net.UnknownHostException: unresolvable.test")
            "with the raw text a hover away")
        (ui/click! robot "#stream-btn")
        (ui/wait-for! #(= (Color/web (css/text-muted)) (fill-of "#projector-dot-a")))
        (ui/wait-for! #(= "Answers · IDN Mock" (ui/node-text "#projector-status-a")))
        (is (= "No answer from unresolvable.test" (ui/node-text "#projector-status-b"))
            "Stream off: what Stream on's address check found (a UI test checks loopback only)")))))

(deftest host-field-commits-on-enter-test
  (let [robot (ui/robot)
        host #(get-in (state/get-raw-state) [:projectors :a :host])
        port #(get-in (state/get-raw-state) [:projectors :a :port])]
    (events/write-state! #(-> %
                              (assoc :projectors {:a (projector 1 "127.0.0.1")})
                              (assoc-in [:projector-ui :active-projector] :a)))
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#projector-host-field")))
    (ui/fill! robot "#projector-host-field" "192.168.1")
    (ui/sync-fx!)
    (is (= "127.0.0.1" (host)) "typing alone applies nothing")
    (ui/fill! robot "#projector-host-field" "192.168.1.50")
    (ui/submit! robot "#projector-host-field")
    (ui/wait-for! #(= "192.168.1.50" (host)))
    (ui/fill! robot "#projector-host-field" "   ")
    (ui/submit! robot "#projector-host-field")
    (ui/assert-text! "#projector-host-field" "192.168.1.50")
    (is (= "192.168.1.50" (host)) "a blank host is put back, not applied")
    (ui/fill! robot "#projector-port-field" "abc")
    (ui/submit! robot "#projector-port-field")
    (ui/assert-text! "#projector-port-field" (str (port)))
    (ui/fill! robot "#projector-port-field" "7300")
    (ui/focus! robot "#projector-host-field")
    (ui/wait-for! #(= 7300 (port)))
    (is (= "192.168.1.50" (host)))))

(deftest scan-rate-field-commits-on-enter-test
  (let [robot (ui/robot)
        rate #(get-in (state/get-raw-state) [:projectors :a :scan-rate])]
    (events/write-state! #(-> %
                              (assoc :projectors {:a (assoc (projector 1 "127.0.0.1") :scan-rate 25000)})
                              (assoc-in [:projector-ui :active-projector] :a)))
    (ui/click! robot "#projectors-tab")
    (ui/assert-text! "#projector-scan-rate-field" "25000")
    (ui/fill! robot "#projector-scan-rate-field" "30k")
    (ui/sync-fx!)
    (is (= 25000 (rate)) "typing alone applies nothing")
    (ui/submit! robot "#projector-scan-rate-field")
    (ui/wait-for! #(= 30000 (rate)))
    (ui/assert-text! "#projector-scan-rate-field" "30000")
    (ui/fill! robot "#projector-scan-rate-field" "fast")
    (ui/submit! robot "#projector-scan-rate-field")
    (ui/assert-text! "#projector-scan-rate-field" "30000")
    (is (= 30000 (rate)) "text that isn't a rate is put back, not applied")
    (ui/fill! robot "#projector-scan-rate-field" "500")
    (ui/submit! robot "#projector-scan-rate-field")
    (ui/wait-for! #(= 1000 (rate)))
    (ui/assert-text! "#projector-scan-rate-field" "1000")
    (ui/fill! robot "#projector-scan-rate-field" "25,000")
    (ui/focus! robot "#projector-host-field")
    (ui/wait-for! #(= 25000 (rate)))))

(deftest projector-status-says-when-the-scan-rate-limits-the-fps-test
  (let [robot (ui/robot)
        lit (frame/from-vectors (for [i (range 1000)] [(- (/ (double i) 1000) 0.5) 0.0 1.0 1.0 1.0]))]
    (with-redefs-fn {#'me/projector-frame (constantly lit)}
      (fn []
        (events/write-state! assoc :projectors {:a (assoc (projector 1 "127.0.0.1") :scan-rate 25000)})
        (ui/click! robot "#projectors-tab")
        (ui/wait-for! #(some? (ui/query "#projector-dot-a")))
        (ui/click! robot "#stream-btn")
        (ui/wait-for! #(re-matches #"Streaming · \d+\.\d fps \(limited by scan rate\)"
                                   (str (ui/node-text "#projector-status-a"))))
        (ui/click! robot "#stream-btn")
        (ui/wait-for! #(= "Answers · IDN Mock" (ui/node-text "#projector-status-a")))))))

(deftest low-fps-chip-names-the-laser-and-opens-its-card-test
  (let [robot (ui/robot)]
    (events/write-state! assoc :projectors {:a (assoc (projector 1 "127.0.0.1") :name "Laser L" :scan-rate 25000)
                                            :b (assoc (projector 2 "127.0.0.1") :name "Laser R" :scan-rate 25000)})
    (fixtures/play! [7 3] (fixtures/circle-cue 3000 :target :auto.laser/b))
    (is (not (ui/visible? "#low-fps-chip")))
    (fixtures/with-clock
      (fn [_]
        (ui/click! robot "#stream-btn")
        (ui/assert-text! "#low-fps-chip" "LOW FPS · Laser R 14 fps")
        (is (= "Laser R: 14 fps (minimum 20) · −40% pts\nClick to see it."
               (ui/on-fx-thread #(.getText (.getTooltip ^javafx.scene.control.Label (ui/query "#low-fps-chip"))))))
        (testing "a click opens its card"
          (ui/click! robot "#low-fps-chip")
          (ui/wait-for! #(= :projectors (get-in (state/get-raw-state) [:ui :active-tab])))
          (ui/assert-text! "#projector-config-title" "CONFIGURE: Laser R"))
        (testing "both low: the lowest, and +1"
          (events/write-state! tg/assoc-cue-in [7 3] [:items 0 :target] :all)
          (ui/wait-for! #(= "LOW FPS · Laser L 14 fps +1" (ui/node-text "#low-fps-chip"))))
        (ui/click! robot "#stream-btn")))
    (testing "gone when nothing streams"
      (ui/wait-for! #(not (ui/visible? "#low-fps-chip"))))))

(deftest light-laser-shows-no-chip-test
  (let [robot (ui/robot)]
    (events/write-state! assoc :projectors {:a (assoc (projector 1 "127.0.0.1") :scan-rate 25000)})
    (fixtures/play! [7 3] (fixtures/circle-cue 400 :target :all))
    (fixtures/with-clock
      (fn [_]
        (ui/click! robot "#stream-btn")
        (ui/wait-for! #(get-in (state/get-raw-state) [:backend :streaming :status :projectors :a :load]))
        (ui/sync-fx!)
        (is (not (ui/visible? "#low-fps-chip")) "400 points at 25,000 pts/s: 62 fps")
        (is (false? (get-in (state/get-raw-state) [:backend :streaming :status :projectors :a :low?])))
        (ui/click! robot "#stream-btn")))))
