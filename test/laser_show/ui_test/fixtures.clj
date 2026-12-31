(ns laser-show.ui-test.fixtures
  "The fixtures every UI test namespace uses: (use-fixtures :once fixtures/with-toolkit)
   and (use-fixtures :each fixtures/with-app). with-app mounts a fresh app per test
   inside the headless screen, a failure saves test-results/<ns>/<test>.png, and
   anything uncaught from mount to unmount is that test's error."
  (:require [beat-carabiner.core :as bc]
            [clojure.string :as str]
            [clojure.test :as test]
            [clojure.tools.logging :as log]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.input.mapper :as input-mapper]
            [laser-show.idn.hello :as hello]
            [laser-show.output.driver :as driver]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.isolation :as isolation]
            [laser-show.test-support.pipeline :as pipeline]
            [laser-show.test-support.starter :as starter]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.list :as list-view])
  (:import [javafx.scene Scene]
           [javafx.scene.input Clipboard ClipboardContent DataFormat]
           [org.testfx.util WaitForAsyncUtils]))

(defn- take-uncaught!
  []
  (loop [errors []]
    (let [error (try (WaitForAsyncUtils/async ^Runnable (fn []))
                     nil
                     (catch Throwable e e))]
      (cond
        (nil? error) errors
        (< (count errors) 9) (recur (conj errors error))
        :else (do (WaitForAsyncUtils/clearExceptions)
                  (conj errors error))))))

(defn- drain-uncaught!
  []
  (ui/sync-fx!)
  (take-uncaught!))

(defn- log-uncaught!
  [errors when]
  (doseq [^Throwable e errors]
    (log/error e "Uncaught on the FX thread or another thread" when "(no test's, so logged instead)")))

(defn- os-clipboard
  []
  (ui/on-fx-thread
   #(let [clipboard (Clipboard/getSystemClipboard)]
      (into {} (for [^DataFormat format (.getContentTypes clipboard)
                     :let [content (.getContent clipboard format)]
                     :when (some? content)]
                 [format content])))))

(defn- restore-os-clipboard!
  [contents]
  (ui/on-fx-thread
   #(let [clipboard (Clipboard/getSystemClipboard)]
      (if (seq contents)
        (.setContent clipboard (doto (ClipboardContent.) (.putAll ^java.util.Map contents)))
        (.clear clipboard)))))

(defn- keeping-os-clipboard
  [f]
  (if (ui/headless?)
    (f)
    (let [before (try (os-clipboard)
                      (catch Throwable e
                        (log/warn e "Could not read the OS clipboard, so it won't be put back")
                        ::unread))]
      (try
        (f)
        (finally
          (when-not (= ::unread before)
            (try (restore-os-clipboard! before)
                 (catch Throwable e
                   (log/warn e "Could not put back the OS clipboard")))))))))

(defn with-toolkit
  "Once fixture: registers TestFX's primary stage and closes the stages after; what is
   uncaught outside the tests is logged, not thrown, and a visible run puts the OS
   clipboard back."
  [tests]
  (log-uncaught! (take-uncaught!) "before the namespace's first test")
  (ui/init-toolkit!)
  (try
    (keeping-os-clipboard tests)
    (finally
      (try
        (log-uncaught! (drain-uncaught!) "after the namespace's last test")
        (finally
          (ui/cleanup-toolkit!))))))

(defn- screenshot-path []
  (when-let [v (first test/*testing-vars*)]
    (let [{:keys [ns name]} (meta v)]
      (str "test-results/" (str/replace (str (ns-name ns)) "." "/")
           "/" name ".png"))))

(defn- screenshot-on-failure
  [report taken?]
  (fn [m]
    (when (and (#{:fail :error} (:type m)) (not @taken?))
      (reset! taken? true)
      (when-let [path (screenshot-path)]
        (try
          (ui/screenshot! nil path)
          (println "UI screenshot:" path)
          (catch Throwable e
            (log/warn e "Could not capture failure screenshot")))))
    (report m)))

(defn- uncaught-report
  [e when]
  {:type :error :message (str "Uncaught on the FX thread or another thread " when) :expected nil :actual e})

(defn- uncaught-fails-the-test
  [report tested]
  (fn [m]
    (case (:type m)
      :begin-test-var (reset! tested (:var m))
      :end-test-var (try
                      (doseq [e (drain-uncaught!)]
                        (report (uncaught-report e "while its app was mounted")))
                      (catch Throwable e
                        (report (uncaught-report e "or while waiting for it"))))
      nil)
    (report m)))

(defn- report-unmount-errors!
  [report v]
  (try
    (when-let [errors (seq (drain-uncaught!))]
      (binding [test/*testing-vars* (cond-> test/*testing-vars* v (conj v))]
        (doseq [e errors]
          (report (uncaught-report e "while its app was unmounted")))))
    (catch Throwable e
      (log/error e "Could not check for uncaught exceptions after unmounting the app"))))

(def headless-window
  "The main window's size in every UI test, inside the headless platform's 1000 × 1000
   screen: the app's 1200 × 800 opens past its left edge, and a fullscreen blit there
   throws (a test going fullscreen moves to (0, 0) first)."
  {:width 1000 :height 800})

(defn- fitted
  [state]
  (update-in state [:config :window] merge headless-window))

(defn- no-real-carabiner
  []
  (log/error "A UI test asked for a real Carabiner connection: refused (stand one in with input.fixtures/with-carabiner)")
  false)

(defn- loopback-checks-only
  [check-unit]
  (fn [host port timeout-ms]
    (if (or (= "localhost" host) (str/starts-with? (str host) "127."))
      (check-unit host port timeout-ms)
      {:state :silent :address host})))

(defn- skip-unmounted
  [tests report error]
  (let [skip (Object.)
        [v thrown] (try
                     (binding [test/report (fn [m]
                                             (if (= :begin-test-var (:type m))
                                               (throw (ex-info "skipped: its app didn't mount" {::skip skip :var (:var m)}))
                                               (report m)))]
                       (tests))
                     [nil nil]
                     (catch Throwable e
                       (if (identical? skip (::skip (ex-data e)))
                         [(:var (ex-data e)) nil]
                         [nil e])))]
    (binding [test/*testing-vars* (cond-> test/*testing-vars* v (conj v))]
      (report {:type :error :message "Its app didn't mount, so the test didn't run" :expected nil :actual error})
      (when thrown
        (report {:type :error :message "A fixture after with-app threw, with no app mounted" :expected nil :actual thrown})))
    v))

(defn with-app
  "Each fixture: mounts the app with start-test! on the test starter (no hardware or
   network, a temp app folder) and unmounts it; anything uncaught meanwhile
   fails the test, and a mount that throws is its error, never thrown out of the fixture."
  [tests]
  (let [starter starter/starter-state
        report test/report
        tested (atom nil)]
    (isolation/isolated
     #(with-redefs [bc/connect no-real-carabiner
                    hello/check-unit (loopback-checks-only hello/check-unit)
                    app/starter-state (fn [] (fitted (starter)))]
        (log-uncaught! (take-uncaught!) "between tests")
        (try
          (if-let [error (try
                           (app/start-test!)
                           (ui/sync-fx!)
                           nil
                           (catch Throwable e e))]
            (reset! tested (skip-unmounted tests report error))
            (binding [test/report (uncaught-fails-the-test (screenshot-on-failure report (atom false)) tested)]
              (tests)))
          (finally
            (app/stop!)
            (report-unmount-errors! report @tested)))))))

(defn list-selector
  "The selector of the list address names, or of what selector finds in it."
  ([address] (str "#" (list-view/list-id address)))
  ([address selector] (str (list-selector address) " " selector)))

(defn drop-before!
  "Dispatch the drop of item id before item target-id in the list address names."
  [address id target-id]
  (events/dispatch! {:event/type :list/perform-drop :list address
                     :dragging-ids #{id} :target-id target-id :drop-position :before}))

(defn drivers-loaded!
  "Dispatch the add-on load's end with every registered driver and no
   add-on, and wait until the state lists those drivers."
  []
  (events/dispatch! {:event/type :addons/loaded :addons [] :drivers (driver/descriptors)})
  (ui/wait-for! #(= (set (keys (driver/descriptors)))
                    (set (keys (get-in (state/get-raw-state) [:backend :output :drivers]))))))

(defn circle-cue
  "A cue that draws one circle of n points; item-keys go on its item."
  [n & {:as item-keys}]
  {:items [(merge {:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []
                   :params {:num-points (dec n)}}
                  item-keys)]})

(defn play!
  "Put cue in the grid cell [col row], trigger it, and wait until it plays."
  [[col row :as cell] cue]
  (events/write-state! tg/with-cue cell cue)
  (events/dispatch! {:event/type :grid/trigger-cell :col col :row row})
  (ui/wait-for! #(some? (get-in (state/get-raw-state) [:playback :active-cues (tg/key-at (state/get-raw-state) cell)]))))

(defn undo-depth
  "How many steps the undo stack holds."
  []
  (pipeline/undo-depth (state/get-raw-state)))

(defn select-keyframe!
  "Selects keyframe idx of effect effect-id, a click on it in the effect chain
   editor's keyframe timeline, for the effects cell [0 0]."
  [effect-id idx]
  (events/dispatch! {:event/type :keyframe/select :domain :effect-chains :entity-key (tg/fid 0 0)
                     :effect-path [0] :effect-instance-id effect-id :keyframe-idx idx}))

(defn undo-labels
  "The undo stack's step labels, oldest first."
  []
  (pipeline/undo-labels (state/get-raw-state)))

(defn record-dispatches!
  "(f) with each event it dispatches through events/dispatch! also conj'd
   onto the atom sent."
  [sent f]
  (let [dispatch events/dispatch!]
    (with-redefs [events/dispatch! (fn [e] (swap! sent conj e) (dispatch e))]
      (f))))

(defn note
  "A MIDI note event on channel 1 with no :device (an input's events name
   it: input.midi/create-midi-handler): type is :note-on (velocity 1.0) or
   :note-off."
  [type n]
  {:type type :source :midi :channel 0 :note n :velocity (if (= :note-on type) 1.0 0.0)
   :timestamp (System/currentTimeMillis)})

(defn open-perform!
  "Switch to the Perform tab through its event, and wait for its pads."
  []
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :perform})
  (ui/wait-for! #(ui/visible? "#vibe-pad-row")))

(defn open-vibes!
  "Click the Vibes tab, and wait for its editor."
  [robot]
  (ui/click! robot "#vibes-tab")
  (ui/wait-for! #(= :vibes (get-in (state/get-raw-state) [:ui :active-tab])))
  (ui/assert-visible! "#vibe-editor"))

(defn open-cue-editor!
  "Open the cue chain editor on cell [col row], and wait for its Target chip."
  [col row]
  (events/dispatch! {:event/type :cue-chain/open-editor :col col :row row})
  (ui/wait-for! #(some? (ui/query "#target-chip-cue"))))

(defn drag-kept?
  "Whether scene still keeps a drag that began on it (drag-drop-cell's
   ::dd/active-drag)."
  [^Scene scene]
  (ui/on-fx-thread #(.containsKey (.getProperties scene) ::dd/active-drag)))

(defn with-input-mapper
  "Each fixture (after with-app), or a wrapper: runs tests with the input
   mapper started, dispatching to events/dispatch!, and stops it after."
  [tests]
  (input-mapper/set-dispatch-fn! events/dispatch!)
  (input-mapper/start-mapper!)
  (try
    (tests)
    (finally
      (input-mapper/stop-mapper!)
      (input-mapper/set-dispatch-fn! nil))))

(defn with-clock
  "(f at-ms) while a thread ticks the show clock every 16 ms at t0 + @at-ms (else wall
   time), since cells draw and engines send only ticks newer than STALE_MS."
  ([f] (with-clock nil f))
  ([t0 f]
   (let [at-ms (atom 0)
         running (atom true)
         ticker (future (while @running
                          (show-clock/tick! (if t0 (+ t0 (* @at-ms 1000000)) (System/nanoTime)))
                          (Thread/sleep 16)))]
     (try
       (f at-ms)
       (finally
         (reset! running false)
         @ticker)))))
