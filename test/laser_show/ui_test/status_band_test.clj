(ns laser-show.ui-test.status-band-test
  "The status band on every tab: what state the show is in, why, and where a click on
   the why goes; a waiting learn and the show lock beside it."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.root :as root])
  (:import [javafx.scene.paint Color]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private lost {:state :error :error "java.net.UnknownHostException: balcony-laser.invalid"})
(def ^:private sends {:state :streaming :fps 60.0})

(defn- rig!
  [statuses]
  (let [ids [:left :center :right :balcony]
        names {:left "Stage Left" :center "Truss Center" :right "Stage Right" :balcony "Balcony"}]
    (events/write-state!
     #(-> %
          (assoc :projectors (into {} (for [id ids]
                                        [id {:name (names id) :host (if (= :balcony id) "balcony-laser.invalid" "10.0.0.5")
                                             :port 7255 :enabled? true}])))
          (assoc-in [:rig :order] ids)
          (assoc-in [:backend :streaming :running?] (some? statuses))
          (assoc-in [:backend :streaming :status]
                    (when statuses {:engines 4 :wanted 4 :pending? false :projectors (zipmap ids statuses)}))))))

(defn- band-says!
  [word text]
  (ui/assert-text! "#status-band-word" word)
  (ui/wait-for! #(= [(some? text) (str text)] [(ui/visible? "#status-band-text") (ui/node-text "#status-band-text")])))

(deftest band-is-on-every-tab-test
  (rig! [sends sends sends sends])
  (doseq [{:keys [id]} root/main-tabs]
    (events/dispatch! {:event/type :ui/set-active-tab :tab-id id})
    (ui/wait-for! #(= id (get-in (state/get-raw-state) [:ui :active-tab])))
    (ui/wait-for! #(= (= :perform id) (ui/has-style-class? "#status-band" "status-band-large")))
    (testing id
      (band-says! "LIVE" nil)
      (ui/assert-text! "#streaming-status-label" "Streaming to 4 of 4"))))

(deftest band-names-the-failing-laser-and-opens-its-card-test
  (rig! [sends sends sends lost])
  (band-says! "DEGRADED" "Balcony: can't find balcony-laser.invalid on the network")
  (ui/assert-text! "#streaming-status-label" "Streaming to 3 of 4 · 1 error")
  (is (= (str "Balcony: can't find balcony-laser.invalid on the network. Check its host name. "
              "(java.net.UnknownHostException: balcony-laser.invalid)")
         (ui/tooltip-text "#status-band-text")))
  (ui/click! (ui/robot) "#status-band-text")
  (ui/wait-for! #(= :projectors (get-in (state/get-raw-state) [:ui :active-tab])))
  (ui/assert-text! "#projector-config-title" "Balcony"))

(deftest band-says-no-output-when-every-laser-fails-test
  (rig! [lost lost lost lost])
  (ui/assert-text! "#status-band-word" "NO OUTPUT")
  (ui/wait-for! #(ui/has-style-class? "#status-band" "status-band-fault"))
  (ui/assert-text! "#streaming-status-label" "0 of 4 streaming · 4 errors"))

(deftest band-is-grey-when-off-test
  (rig! nil)
  (band-says! "LASERS OFF" "Stream is off")
  (is (ui/has-style-class? "#status-band" "status-band-off"))
  (ui/wait-for! #(= (Color/web (css/text-muted)) (ui/background-fill (ui/query "#streaming-indicator")))))

(deftest band-follows-stop-blackout-and-estop-test
  (rig! [sends sends sends sends])
  (events/write-state! tg/with-cue [0 0]
                       {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []}]})
  (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
  (band-says! "LIVE" nil)
  (events/dispatch! {:event/type :transport/stop})
  (band-says! "STOPPED" "1 cue held")
  (events/dispatch! {:event/type :transport/play})
  (band-says! "LIVE" nil)
  (ui/mouse-click! (ui/robot) "#blackout-btn")
  (band-says! "BLACKOUT" "1 cue held · Space brings them back")
  (ui/mouse-click! (ui/robot) "#estop-btn")
  (band-says! "E-STOP" "hold E-STOP 1 s to clear it")
  (is (ui/has-style-class? "#status-band" "status-band-dark")))

(deftest band-shows-show-lock-and-a-waiting-learn-test
  (let [robot (ui/robot)
        waiting #(get-in (state/get-raw-state) [:ui :input-learn :active])]
    (rig! [sends sends sends sends])
    (events/write-state! assoc-in [:ui :show-lock?] true)
    (band-says! "SHOW LOCK" "Edits are refused; playing isn't. Unlock it on Perform")
    (is (not (ui/visible? "#status-band-lock")) "the word says it")
    (rig! [sends sends sends lost])
    (ui/assert-text! "#status-band-word" "DEGRADED")
    (ui/assert-visible! "#status-band-lock")
    (events/write-state! assoc-in [:ui :show-lock?] false)
    (events/dispatch! {:event/type :input/start-learn :capture :press :owner :binding
                       :target-action {:type :vibe :role :hit}
                       :document-id (get-in (state/get-raw-state) [:project :document-id])})
    (ui/wait-for! waiting)
    (ui/assert-text! "#status-band-learn" "LEARNING · HIT · press a key or pad")
    (ui/click! robot "#status-band-learn-cancel")
    (ui/wait-for! #(nil? (waiting)))
    (ui/wait-for! #(not (ui/visible? "#status-band-learn-chip")))))

(deftest ^:os-specific band-fits-at-1280x800-test
  (rig! [sends lost lost lost])
  (events/write-state! #(-> % (assoc-in [:ui :show-lock?] true)
                            (assoc-in [:ui :input-learn :active]
                                      {:learn-id 1 :owner :binding :capture :press
                                       :document-id (get-in % [:project :document-id])
                                       :target-action {:type :vibe :role :accent}})))
  (doseq [[w h] [[1280 800] [1200 800]]
          tab [:grid :perform]]
    (ui/set-size! (ui/main-window) w h)
    (events/dispatch! {:event/type :ui/set-active-tab :tab-id tab})
    (ui/assert-visible! "#status-band-learn-chip")
    (doseq [selector ["#status-band-word" "#streaming-status-label" "#status-band-learn" "#status-band-lock" "#problems-chip"]]
      (ui/wait-for! #(some? (ui/shown-text (ui/query selector))))
      (is (= (ui/node-text selector) (ui/shown-text (ui/query selector))) (str selector " at " w " on " tab)))
    (let [[_ _ right _] (ui/scene-bounds (ui/query "#problems-chip"))]
      (is (<= right w) "the problems list's button is in the window"))))
