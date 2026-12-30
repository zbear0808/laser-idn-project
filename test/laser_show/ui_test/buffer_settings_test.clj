(ns laser-show.ui-test.buffer-settings-test
  "Settings → Buffer: a short real test on a fake queue, cancelled and then run
   to its end, its result used, and a laser with a lead of its own put back on
   this computer's."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.output.driver :as driver]
            [laser-show.output.lead-advice :as lead-advice]
            [laser-show.output.recording-driver :as rd]
            [laser-show.services.dry-run :as dry-run]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- phase [] (get-in (state/get-raw-state) [:backend :lead-test :phase]))

(defn- click-shown! [selector]
  (ui/scroll-into-view! selector)
  (ui/click! (ui/robot) selector))

(defn- laser [id]
  {:name (name id) :driver :test/fifo :driver-config {} :stable-id [:manual :test/fifo id] :zone-groups []
   :exclude-from-all? false :enabled? true :scan-rate 30000})

(deftest test-this-computer-and-use-its-result-test
  (let [{rec-driver :driver} (rd/recording-driver {:id :test/fifo :fifo {:capacity 8192 :scan-rate 30000} :keep 10
                                                   :block-send-ms #(when (= 99 (mod % 100)) 45)})
        lead #(get-in (state/get-raw-state) [:config :output :lead-ms])]
    (driver/register! (assoc rec-driver :open-dry (:open rec-driver)))
    (try
      (with-redefs [lead-advice/standard-times {:warm-secs 1 :secs 1}]
        (ui/click! (ui/robot) "#settings-tab")
        (ui/scroll-into-view! "#buffer-test-start")
        (ui/assert-visible! "#buffer-test-why-not")
        (ui/assert-disabled! "#buffer-test-start")
        (events/write-state! #(-> %
                                  (assoc :projectors {:own (assoc (laser :own) :lead-ms 40) :follows (laser :follows)})
                                  (assoc-in [:projector-ui :active-projector] :own)
                                  (assoc-in [:backend :output :drivers] (driver/descriptors))))
        (ui/wait-for! #(ui/enabled? "#buffer-test-start"))
        (click-shown! "#buffer-test-start")
        (ui/wait-for! #(some? (ui/query "#buffer-test-progress")))
        (is (nil? (ui/query "#buffer-test-start")))
        (click-shown! "#buffer-test-cancel")
        (ui/wait-for! #(= :done (phase)))
        (ui/assert-text! "#buffer-test-headline" "The test was stopped before its end, so it has no result.")
        (is (nil? (ui/query "#buffer-test-use")))
        (click-shown! "#buffer-test-start")
        (ui/wait-for! 20000 #(some? (ui/query "#buffer-test-use")))
        (is (nil? (lead)) "nothing changes until it is used")
        (click-shown! "#buffer-test-use")
        (ui/wait-for! #(= 60 (lead)))
        (ui/assert-text! "#buffer-now" "This computer keeps 60 ms of light queued for each laser with a buffer.")
        (ui/click! (ui/robot) "#projectors-tab")
        (ui/assert-text! "#projector-lead-field" "40")
        (click-shown! "#projector-lead-use-computer")
        (ui/wait-for! #(not (contains? (get-in (state/get-raw-state) [:projectors :own]) :lead-ms)))
        (ui/assert-text! "#projector-lead-field" "60")
        (ui/click! (ui/robot) "#settings-tab")
        (click-shown! "#buffer-use-default")
        (ui/wait-for! #(nil? (lead))))
      (finally
        (dry-run/stop!)
        (driver/unregister! :test/fifo)))))
