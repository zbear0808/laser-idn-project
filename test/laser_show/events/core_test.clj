(ns laser-show.events.core-test
  "Tests for the event wiring in laser-show.events.core: which effects continue
   the current event inline, which call back through the dispatcher they are
   given, the no-app dispatch! fallback, and the dev-mode lost-update detector."
  (:require
   [laser-show.test-support.grid :as tg]
   [cljfx.api :as fx]
   [cljfx.event-handler :as event-handler]
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [clojure.tools.logging.test :as log-test]
   [laser-show.events.core :as events]
   [laser-show.events.effects.timers :as timers]
   [laser-show.events.handlers :as handlers]
   [laser-show.events.handlers.menu :as menu]
   [laser-show.events.handlers.timing :as timing]
   [laser-show.idn.hello :as hello]
   [laser-show.backend.output-runtime :as output-runtime]
   [laser-show.output.discovery :as discovery]
   [laser-show.output.driver :as driver]
   [laser-show.output.jar-builder :as jar]
   [laser-show.output.recording-driver :as rd]
   [laser-show.state.core :as state]
   [laser-show.state.domains :as domains]
   [laser-show.state.history :as history]
   [laser-show.state.persistent :as persistent]
   [laser-show.state.recent-file :as recent-file]
   [laser-show.state.rig-store :as rig-store]
   [laser-show.test-support.files :as test-files]
   [laser-show.test-support.isolation :as isolation]
   [laser-show.test-support.strict-events :as strict]
   [laser-show.test-support.wait :as wait])
  (:import [java.io File]
           [java.util.concurrent CountDownLatch TimeUnit]))

(use-fixtures :each (fn [f]
                      (state/init-state! (domains/build-initial-state))
                      (events/set-dispatch-fn! nil)
                      (events/set-exit-fn! nil)
                      (try (f) (finally (events/set-exit-fn! nil)))))

(deftest effects-and-co-effects-are-shared-maps-test
  (is (= #{:state :time} (set (keys events/co-effects))))
  (is (= #{:state :dispatch :dispatch-n :dispatch-later :history/gesture-alarm
           :link/connect :show-clock/read :input/sync-learn :example/load
           :input/midi-list :input/midi-connect :input/midi-disconnect :input/osc-start :input/osc-stop
           :input/ltc-list :input/ltc-open :input/ltc-close :ilda/write
           :cell-file/read :cell-file/write :browser/list
           :djlink/start :djlink/stop
           :multi-engine/start :multi-engine/stop :multi-engine/refresh :output/write-status :output/error :output/release-dark-latch
           :project/save :project/load :recent/remember :recent/read :settings/write :debug/save-state
           :rig/write :rig/flush :recovery/write :recovery/clear :recovery/set-aside :addons/install :fx/show-file-chooser :rekordbox/read :ilda/read
           :window/set-fullscreen :system/exit :system/open-url :system/open-folder
           :dev/reload :dev/deliver :dev/swap-state :clipboard/write :clipboard/read :projectors/scan :projectors/check}
         (set (keys events/effects))))
  (is (not-any? #(contains? events/effects %) [:clipboard/copy-effects :clipboard/paste-effects])
      "no effect copies or pastes behind the clipboard's handlers (keyboard plan Step 4a)")
  (is (not (contains? events/effects :clipboard/paste-projector-effects))
      "a projector chain pastes through the list editor's own clipboard (zones Z0)")
  (is (not (contains? events/effects :timing/calculate-bpm)) "a tap sets the BPM in its own handler's state"))

(deftest gesture-alarm-replacement-and-retirement-test
  (let [tasks (atom [])
        sent (atom [])
        alarm (get events/effects :history/gesture-alarm)
        g #uuid "00000000-0000-0000-0000-0000000016e1"
        h #uuid "00000000-0000-0000-0000-0000000016e2"
        k #uuid "00000000-0000-0000-0000-0000000016e3"
        state-before (state/get-raw-state)]
    (timers/dispose-gesture-alarm!)
    (with-redefs [timers/schedule! (fn [delay-ms task]
                                                  (let [cancelled (atom false)]
                                                    (swap! tasks conj {:delay delay-ms :task task :cancelled cancelled})
                                                    #(reset! cancelled true)))]
      (let [dispatch #(swap! sent conj %)]
        (alarm {:arm {:gesture-id g :delay-ms 60000}} dispatch)
        (alarm {:cancel-id g :arm {:gesture-id h :delay-ms 60000}} dispatch)
        (let [[tg th] @tasks]
          (is (= [60000 60000] (mapv :delay @tasks)))
          (is (true? @(:cancelled tg)) "G's wake-up was cancelled when H's took its place")
          (is (false? @(:cancelled th)))
          ((:task tg))
          (is (= [] @sent) "G's, delivered after all, sends nothing")
          (alarm {:cancel-id g} dispatch)
          (is (false? @(:cancelled th)) "a late cancel for G leaves H's alone")
          ((:task th))
          (is (= [{:event/type :history/gesture-timeout :history/gesture-id h}] @sent) "one live wake-up, H's")
          ((:task th))
          (is (= 1 (count @sent)) "and only once"))
        (testing "retired with its app, a wake-up sends nothing"
          (alarm {:arm {:gesture-id k :delay-ms 1000}} dispatch)
          (let [tk (last @tasks)]
            (timers/dispose-gesture-alarm!)
            (is (true? @(:cancelled tk)))
            ((:task tk))
            (is (= 1 (count @sent)))))))
    (is (identical? state-before (state/get-raw-state)) "it never writes app state")))

(deftest dispatch-continues-inline-test
  (testing "a :dispatch follow-up runs now, in the same call, not through the dispatcher"
    (let [exits (atom 0)
          later (atom [])]
      (events/set-exit-fn! #(swap! exits inc))
      (state/swap-state! assoc-in [:ui :dialogs :unsaved-confirm]
                         {:open? true :pending {:event/type :file/exit}})
      (events/event-handler {:event/type :file/confirm-discard} #(swap! later conj %))
      (is (= 1 @exits))
      (is (= [] @later))
      (is (false? (get-in (state/get-raw-state) [:ui :dialogs :unsaved-confirm :open?]))))))

(deftest dispatch-n-continues-with-each-event-in-order-test
  (let [later (atom [])
        handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (if (= :timing/probe (:event/type event))
                                    {:dispatch-n [{:event/type :timing/set-bpm :bpm 99.0}
                                                  {:event/type :timing/set-bpm :bpm 100.0}]}
                                    (handle event)))]
      (events/event-handler {:event/type :timing/probe} #(swap! later conj %)))
    (is (= 100.0 (get-in (state/get-raw-state) [:timing :bpm])) "both ran, the second after the first")
    (is (= [] @later) "now, in the same call, not through the dispatcher")))

(deftest tap-tempo-sets-bpm-in-one-state-test
  (let [later (atom [])]
    (doseq [t [1000 1400 1800]]
      (events/event-handler {:event/type :timing/tap-tempo :input-time t} #(swap! later conj %)))
    (is (= [] @later))
    (is (= 150.0 (get-in (state/get-raw-state) [:timing :bpm])) "taps 400 ms apart")
    (testing "the handler's state has the BPM, and nothing follows it"
      (let [result (timing/handle {:event/type :timing/tap-tempo :time 2200
                                   :state (assoc-in (state/get-raw-state) [:timing :bpm] 90.0)})]
        (is (= [:state] (keys result)))
        (is (= 150.0 (get-in result [:state :timing :bpm])))))))

(deftest state-runs-first-test
  (testing "an inline follow-up that the handler put before :state still lands (w3)"
    (let [handle timing/handle]
      (with-redefs [timing/handle (fn [{:keys [state] :as event}]
                                    (if (= :timing/probe (:event/type event))
                                      (array-map :dispatch {:event/type :timing/set-bpm :bpm 99.0}
                                                 :state (assoc-in state [:ui :probe] 1))
                                      (handle event)))]
        (events/event-handler {:event/type :timing/probe})))
    (is (= 99.0 (get-in (state/get-raw-state) [:timing :bpm])) "the follow-up ran after the write-back")
    (is (= 1 (get-in (state/get-raw-state) [:ui :probe]))))
  (testing "a path write that a middleware's assoc put before :state is kept"
    (let [status {:engines 1 :projectors {}}]
      (with-redefs [timing/handle (fn [{:keys [state]}]
                                    (assoc {:output/write-status status} :state state))]
        (events/event-handler {:event/type :timing/probe}))
      (is (= status (get-in (state/get-raw-state) output-runtime/status-path))))))

(deftest state-first-keeps-the-other-effects-in-order-test
  (let [others [:dispatch :dispatch-later :multi-engine/refresh :rig/write :output/write-status
                :project/save :fx/show-file-chooser :system/exit]
        nine (assoc (reduce #(assoc %1 %2 true) (array-map) others) :state 1)
        ordered (#'events/state-first (constantly nine))]
    (is (instance? clojure.lang.PersistentHashMap nine) "nine keys: a hash map, in hash order")
    (is (= (cons :state (keys (dissoc nine :state))) (map key (ordered {}))))
    (is (= (remove #{:state} (keys nine)) (rest (map key (ordered {})))) "the others in the map's own order")
    (is (= 1 (val (first (ordered {})))))
    (let [small (array-map :dispatch 1 :output/write-status 2 :state 3)]
      (is (= [[:state 3] [:dispatch 1] [:output/write-status 2]]
             (map (juxt key val) ((#'events/state-first (constantly small)) {})))))
    (testing "without :state, unchanged"
      (doseq [m [nil {} {:output/write-status {:engines 0}} (array-map :dispatch 1 :system/exit true)]]
        (is (identical? m ((#'events/state-first (constantly m)) {})) (pr-str m))))
    (testing "the handler gets the event"
      (is (= [[:state {:event/type ::e}]] (map (juxt key val) ((#'events/state-first (fn [e] {:state e})) {:event/type ::e})))))))

(deftest dispatch-later-calls-back-through-the-dispatcher-test
  (let [got (promise)]
    ((get events/effects :dispatch-later) {:event {:event/type ::later} :delay-ms 0}
                                          #(deliver got %))
    (is (= {:event/type ::later} (deref got 2000 ::timeout)))))

(def ^:dynamic *timer-probe* :unbound)

(deftest dispatch-later-keeps-the-callers-bindings-test
  (let [got (promise)]
    (binding [*timer-probe* :the-callers]
      ((get events/effects :dispatch-later) {:event {:event/type ::later} :delay-ms 0}
                                            (fn [_] (deliver got *timer-probe*))))
    (is (= :the-callers (deref got 2000 ::timeout)))))

(deftest dispatch-later-takes-a-vector-test
  (let [got (atom [])
        both (CountDownLatch. 2)
        dispatch (fn [e] (swap! got conj e) (.countDown both))]
    ((get events/effects :dispatch-later) [{:event {:event/type ::first} :delay-ms 20}
                                           {:event {:event/type ::second} :delay-ms 0}]
                                          dispatch)
    (is (.await both 2000 TimeUnit/MILLISECONDS) "both timers fire")
    (is (= #{{:event/type ::first} {:event/type ::second}} (set @got)))
    (is (= 2 (count @got)) "each once")))

(defn- timer-threads
  []
  (filterv #(= "laser-show-timers" (.getName ^Thread %)) (keys (Thread/getAllStackTraces))))

(deftest dispatch-later-runs-on-the-scheduler-test
  (let [later (get events/effects :dispatch-later)]
    (testing "with the scheduler replaced: one task per entry, with its delay; nothing sent until it runs, then once"
      (let [tasks (atom [])
            sent (atom [])]
        (with-redefs [timers/schedule! (fn [delay-ms f] (swap! tasks conj [delay-ms f]) (constantly nil))]
          (later [{:event {:event/type ::a} :delay-ms 3000} {:event {:event/type ::b} :delay-ms 6000}]
                 #(swap! sent conj %))
          (is (= [3000 6000] (mapv first @tasks)))
          (is (= [] @sent))
          ((second (first @tasks)))
          (is (= [{:event/type ::a}] @sent))
          ((second (second @tasks)))
          (is (= [{:event/type ::a} {:event/type ::b}] @sent))
          (reset! tasks [])
          (later [] #(swap! sent conj %))
          (is (= [] @tasks) "an empty vector sets no timer")
          (testing "an entry without a delay throws on the calling thread, and sets no timer"
            (is (thrown? Exception (later [{:event {:event/type ::fine} :delay-ms 0} {:event {:event/type ::no-delay}}]
                                          #(swap! sent conj %))))
            (is (= [] @tasks))))))
    (testing "the dispatch runs on laser-show-timers, a daemon thread"
      (let [got (promise)]
        (later {:event {:event/type ::later} :delay-ms 0}
               (fn [_] (let [t (Thread/currentThread)] (deliver got [(.getName t) (.isDaemon t)]))))
        (is (= ["laser-show-timers" true] (deref got 2000 ::timeout)))))
    (testing "50 timers leave one timer thread"
      (let [all (CountDownLatch. 50)]
        (later (vec (for [i (range 50)] {:event {:event/type ::many :i i} :delay-ms (mod i 5)}))
               (fn [_] (.countDown all)))
        (is (.await all 2000 TimeUnit/MILLISECONDS))
        (is (= 1 (count (timer-threads))))))
    (testing "in delay order, on the one thread"
      (let [got (atom [])
            both (CountDownLatch. 2)]
        (later [{:event {:event/type ::second} :delay-ms 40} {:event {:event/type ::first} :delay-ms 20}]
               (fn [e] (swap! got conj (:event/type e)) (.countDown both)))
        (is (.await both 2000 TimeUnit/MILLISECONDS))
        (is (= [::first ::second] @got))))
    (testing "a negative delay fires at once"
      (let [got (promise)]
        (later {:event {:event/type ::now} :delay-ms -5} #(deliver got %))
        (is (= {:event/type ::now} (deref got 2000 ::timeout)))))))

(deftest a-timer-whose-dispatch-throws-is-logged-and-the-next-fires-test
  (log-test/with-log
    (let [got (promise)]
      ((get events/effects :dispatch-later) [{:event {:event/type ::throws} :delay-ms 0}
                                             {:event {:event/type ::next} :delay-ms 20}]
                                            (fn [e]
                                              (if (= ::throws (:event/type e))
                                                (throw (IllegalStateException. "the dispatcher is gone"))
                                                (deliver got e))))
      (is (= {:event/type ::next} (deref got 2000 ::timeout)))
      (is (log-test/logged? 'laser-show.events.effects.timers :error [IllegalStateException #"the dispatcher is gone"]
                            #"timer")))))

(deftest rig-flush-dispatches-then-even-when-the-wait-fails-test
  (let [flush! (fn [wait value timeout-ms]
                 (let [got (promise)]
                   (with-redefs [rig-store/flush! wait]
                     ((get events/effects :rig/flush) value #(deliver got %))
                     (deref got timeout-ms ::timeout))))
        then {:event/type ::after-the-rig}]
    (is (= then (flush! (constantly true) {:then then} 2000)))
    (log-test/with-log
      (is (= then (flush! (fn [_] (throw (IllegalStateException. "the writer is gone"))) {:then then} 2000))
          "a wait that throws still lets Exit go on")
      (is (log-test/logged? 'laser-show.events.effects.async :warn [IllegalStateException #"the writer is gone"]
                            #"the rig file")))
    (testing "with no :then, nothing is dispatched"
      (let [waited (promise)]
        (is (= ::timeout (flush! (fn [_] (deliver waited true) true) {} 200)))
        (is (realized? waited))))))

(deftest set-fullscreen-reports-back-without-a-main-window-test
  (testing "no main window (no toolkit, or none showing): it reports not fullscreen, so the flag can't stick on"
    (let [got (promise)]
      ((get events/effects :window/set-fullscreen) true #(deliver got %))
      (is (= {:event/type :view/fullscreen-changed :fullscreen? false} (deref got 5000 ::timeout))))))

(deftest directory-mode-makes-a-directory-chooser-test
  (let [dir (System/getProperty "java.io.tmpdir")
        c (#'events/make-chooser {:mode :directory :title "Choose the USB stick" :initial-directory dir
                                  :extension-filters [{:description "x" :extensions ["*.x"]}]})]
    (is (instance? javafx.stage.DirectoryChooser c))
    (is (= "Choose the USB stick" (.getTitle ^javafx.stage.DirectoryChooser c)))
    (is (= (.getCanonicalPath (File. dir)) (.getCanonicalPath (.getInitialDirectory ^javafx.stage.DirectoryChooser c)))))
  (testing ":open and :save still make a FileChooser, with its filters"
    (let [c (#'events/make-chooser {:mode :open :extension-filters [{:description "rekordbox XML" :extensions ["*.xml"]}]})]
      (is (instance? javafx.stage.FileChooser c))
      (is (= ["*.xml"] (vec (.getExtensions ^javafx.stage.FileChooser$ExtensionFilter
                                            (first (.getExtensionFilters ^javafx.stage.FileChooser c))))))))
  (testing "a missing initial directory is left out"
    (is (nil? (.getInitialDirectory ^javafx.stage.DirectoryChooser
                                    (#'events/make-chooser {:mode :directory :initial-directory "/no/such/dir"}))))))

(deftest rekordbox-read-calls-back-with-the-library-test
  (let [read! (fn [args]
                (let [got (promise)]
                  ((get events/effects :rekordbox/read) args #(deliver got %))
                  (deref got 10000 ::timeout)))
        on-result {:event/type :rekordbox-import/read-result}]
    (testing "an XML export: the library, with the request id"
      (let [r (read! {:source {:kind :xml :path "test-resources/rekordbox/collection.xml"} :request-id 7 :on-result on-result})]
        (is (= :rekordbox-import/read-result (:event/type r)))
        (is (= 7 (:request-id r)))
        (is (= 5 (count (get-in r [:library :tracks]))))
        (is (not (contains? r :error)))))
    (testing "a stick: with a :playlist-id, that playlist's analysis too"
      (let [r (read! {:source {:kind :usb :path "test-resources/rekordbox/usb-pdb"} :request-id 8 :on-result on-result})
            p (first (remove :folder? (tree-seq :folder? :children {:folder? true :children (get-in r [:library :playlists])})))
            r2 (read! {:source {:kind :usb :path "test-resources/rekordbox/usb-pdb"} :library (:library r)
                       :playlist-id (:id p) :request-id 9 :on-result on-result})]
        (is (= (:id p) (:playlist-id r2)))
        (is (some #(get-in r2 [:library :tracks % :first-beat-ms]) (:tracks p)) "a first downbeat was read")
        (is (not-any? #(get-in r [:library :tracks % :first-beat-ms]) (:tracks p)) "not without the playlist")))
    (testing "nothing there: the reader's sentence"
      (let [r (read! {:source {:kind :usb :path "/no/such/stick"} :request-id 10 :on-result on-result})]
        (is (= 10 (:request-id r)))
        (is (str/starts-with? (:error r) "There is no rekordbox library on /no/such/stick."))
        (is (not (contains? r :library)))))
    (testing "an unreadable file: a sentence naming it"
      (let [r (read! {:source {:kind :xml :path "/no/such/file.xml"} :request-id 11 :on-result on-result})]
        (is (string? (:error r)))
        (is (str/includes? (:error r) "/no/such/file.xml"))))))

(deftest clipboard-write-takes-plain-text-test
  (is (= "01:00:00:00  Strobe" (#'events/clipboard-text "01:00:00:00  Strobe")))
  (is (str/starts-with? (#'events/clipboard-text {:type :cue-chain :data {}}) "{")))

(deftest fallback-runs-every-effect-test
  (testing "without an app, dispatch! runs effects such as :system/exit"
    (let [exits (atom 0)]
      (events/set-exit-fn! #(swap! exits inc))
      (events/dispatch! {:event/type :file/exit})
      (is (= 1 @exits)))))

(defn- on-event-thread
  [f]
  (try
    (.get (.submit events/event-executor ^Callable f) 5 TimeUnit/SECONDS)
    (catch java.util.concurrent.TimeoutException _ ::timeout)))

(deftest flush-test
  (testing "without an app: true at once (the synchronous fallback)"
    (is (true? (events/flush!)))
    (is (true? (events/flush! 0))))
  (testing "on the event thread: false at once, as the event in flight is this one"
    (let [[result ms on-thread?] (on-event-thread #(let [t0 (System/currentTimeMillis)
                                                         result (events/flush!)]
                                                     [result (- (System/currentTimeMillis) t0)
                                                      (events/on-event-thread?)]))]
      (is on-thread?)
      (is (false? result))
      (is (< ms 1000) (str ms " ms"))))
  (is (not (events/on-event-thread?)) "the test thread isn't the event thread"))

(deftest flush-on-an-interrupted-thread-returns-false-and-keeps-the-flag-test
  (is (= [false true]
         (deref (future
                  (.interrupt (Thread/currentThread))
                  [(events/flush! 1000) (Thread/interrupted)])
                5000 :timeout))))

(deftest write-state-test
  (let [path [:chains :cue-chains (tg/cid 0 0) :name]
        before (state/get-raw-state)
        submitted (atom [])]
    (with-redefs [output-runtime/submit-sync! (fn [& args] (swap! submitted conj [:sync args]))
                  output-runtime/submit-stop! (fn [& args] (swap! submitted conj [:stop args]))
                  rig-store/submit! (fn [& args] (swap! submitted conj [:rig args]))]
      (is (nil? (events/write-state! assoc-in path "Written")))
      (is (= "Written" (get-in (state/get-raw-state) path)) "without an app, written at once")
      (testing "a write the output sync and the rig autosave would act on, through :state"
        (events/write-state! assoc-in [:backend :streaming :running?] true)
        (events/write-state! update :projectors assoc :p1 {:name "Out 1" :host "10.0.0.5" :service-id 1
                                                           :enabled? true})
        (is (= "Out 1" (get-in (state/get-raw-state) [:projectors :p1 :name])))))
    (is (= (:history before) (:history (state/get-raw-state))) "no undo step")
    (is (false? (get-in (state/get-raw-state) [:project :dirty?])) "the unsaved flag untouched")
    (is (= [] @submitted) "nothing reaches the output runtime or the rig writer")))

(deftest a-write-state-whose-fn-throws-throws-test
  (strict/with-strict-events false
    (fn []
      (log-test/with-log
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"a broken write"
                              (events/write-state! (fn [_] (throw (ex-info "a broken write" {}))))))
        (is (nil? (get-in (state/get-raw-state) [:ui :notice])) "no notice")))))

(defn- dispatcher-of
  [instance]
  (-> (events/instance-handler instance)
      (fx/wrap-co-effects events/co-effects)
      (fx/wrap-effects events/effects)
      (event-handler/wrap-async {:fx/executor events/event-executor})))

(defn- handled?
  [dispatch]
  (let [p (promise)]
    (dispatch {:event/type :dev/flush :promise p})
    (deref p 5000 false)))

(defn- with-instance
  [f]
  (try
    (f (dispatcher-of (events/new-instance!)))
    (finally (events/retire!))))

(defn- held-probe
  [effects f]
  (let [entered (promise)
        gate (promise)
        handle timing/handle]
    (with-redefs [timing/handle (fn [{:keys [state] :as event}]
                                  (if (= :timing/probe (:event/type event))
                                    (do (deliver entered true)
                                        (deref gate 5000 nil)
                                        (effects state))
                                    (handle event)))]
      (try (f entered gate) (finally (deliver gate true))))))

(defn- bpm [] (get-in (state/get-raw-state) [:timing :bpm]))

(deftest a-retired-instance-does-nothing-test
  (log-test/with-log
    (with-instance
      (fn [dispatch]
        (let [exits (atom 0)]
          (events/set-exit-fn! #(swap! exits inc))
          (dispatch {:event/type :timing/set-bpm :bpm 99.0})
          (is (handled? dispatch))
          (is (= 99.0 (bpm)) "while it is live, as any app's")
          (events/retire!)
          (dispatch {:event/type :timing/set-bpm :bpm 100.0})
          (dispatch {:event/type :file/exit})
          (is (handled? dispatch) "once retired, its queue still says when it is through")
          (is (= 99.0 (bpm)) "but what it is sent changes nothing")
          (is (zero? @exits) "and does nothing")
          (is (log-test/logged? 'laser-show.events.core :info #"dropped :timing/set-bpm"))
          (testing "a new instance retires the one before"
            (let [first-one (dispatcher-of (events/new-instance!))
                  second-one (dispatcher-of (events/new-instance!))]
              (first-one {:event/type :timing/set-bpm :bpm 101.0})
              (second-one {:event/type :timing/set-bpm :bpm 102.0})
              (is (handled? first-one))
              (is (handled? second-one))
              (is (= 102.0 (bpm))))))))))

(deftest an-event-running-as-its-instance-retires-does-nothing-test
  (with-instance
    (fn [dispatch]
      (let [exits (atom 0)]
        (events/set-exit-fn! #(swap! exits inc))
        (held-probe (fn [state] {:state (assoc-in state [:ui :probe] 1)
                                 :dispatch {:event/type :timing/set-bpm :bpm 99.0}
                                 :system/exit true})
                    (fn [entered gate]
                      (dispatch {:event/type :timing/probe})
                      (is (deref entered 2000 false))
                      (events/retire!)
                      (deliver gate true)
                      (is (handled? dispatch))))
        (is (nil? (get-in (state/get-raw-state) [:ui :probe])) "not its write")
        (is (not= 99.0 (bpm)) "nor the event it continues with")
        (is (zero? @exits) "nor any other of its effects")))))

(deftest what-a-retired-instance-continues-inline-does-nothing-test
  (with-instance
    (fn [dispatch]
      (let [exits (atom 0)
            writing (promise)
            gate (promise)
            handle timing/handle]
        (events/set-exit-fn! #(swap! exits inc))
        (with-redefs [persistent/write-project! (fn [& _] (deliver writing true) (deref gate 5000 nil) {:saved? true})
                      timing/handle (fn [event]
                                      (if (= :timing/probe (:event/type event))
                                        {:project/save {:file-path "/nowhere/show.zip" :files {}
                                                        :on-saved {:event/type :file/exit :force? true}}}
                                        (handle event)))]
          (dispatch {:event/type :timing/probe})
          (is (deref writing 2000 false))
          (events/retire!)
          (deliver gate true)
          (is (handled? dispatch)))
        (is (nil? (get-in (state/get-raw-state) [:project :current-file])) "the save's follow-up wrote nothing")
        (is (zero? @exits) "and the Exit after it didn't run")))))

(deftest a-retired-app-s-try-again-never-quits-the-next-app-test
  (let [dir (test-files/temp-dir! "core-rig-then")
        path (str (io/file dir "rig.edn"))
        exits (atom 0)
        entered (promise)
        gate (promise)
        write! rig-store/write!]
    (events/set-exit-fn! #(swap! exits inc))
    (state/swap-state! assoc-in [:rig-file :path] path)
    (with-redefs [rig-store/write! (fn [p doc] (deliver entered true) (deref gate 5000 nil) (write! p doc))]
      (try
        (with-instance
          (fn [first-app]
            (first-app {:event/type :rig/retry-write})
            (is (deref entered 2000 false) "the writer is stuck in a write")
            (first-app {:event/type :rig/retry-write :then {:event/type :file/exit :force? true :rig-force? true}})
            (is (handled? first-app))
            (let [next-app (dispatcher-of (events/new-instance!))]
              (next-app {:event/type :rig/set-middle :middle :both})
              (is (handled? next-app))
              (deliver gate true)
              (is (true? (rig-store/flush! 5000)))
              (is (handled? next-app) "the write's result has come back to the next app")
              (is (= :saved (get-in (state/get-raw-state) [:rig-file :status])))
              (is (= :both (get-in (rig-store/read! path) [:doc :rig :middle])))
              (is (zero? @exits) "the retired app's Exit doesn't quit the next one"))))
        (finally
          (deliver gate true)
          (rig-store/flush! 2000)
          (test-files/delete-tree! dir))))))

(deftest a-retired-app-s-queued-exit-never-quits-the-next-app-test
  (let [exits (atom 0)
        show (-> (domains/build-initial-state)
                 (assoc-in [:project :document-id] (random-uuid))
                 (history/mark-clean))
        back {:event/type :file/exit :force? true :rig-waited? true
              :authorized {:document-id (get-in show [:project :document-id]) :dirty? false}}
        dialog #(get-in (state/get-raw-state) [:ui :dialogs :unsaved-confirm])
        asking? (fn [pending] (= {:open? true :pending pending} (select-keys (dialog) [:open? :pending])))
        exit-waits-behind-new! (fn [app]
                                 (app {:event/type :cue-chain/set-name :col 2 :row 0 :name "Edited while Exit waited"})
                                 (app {:event/type :file/new-project})
                                 (app back)
                                 (is (handled? app))
                                 (is (asking? {:event/type :file/new-project}))
                                 (is (= [:file/exit] (mapv :event/type (:queued (dialog)))) "the Exit waits behind New's question"))]
    (events/set-exit-fn! #(swap! exits inc))
    (testing "in its own app, the Exit asks once the question is answered"
      (state/swap-state! (constantly show))
      (with-instance
        (fn [app]
          (exit-waits-behind-new! app)
          (app {:event/type :file/confirm-cancel})
          (is (handled? app))
          (is (asking? {:event/type :file/exit})))))
    (testing "an app stopped while it answered"
      (state/swap-state! (constantly show))
      (let [entered (promise)
            gate (promise)
            handle menu/handle]
        (with-redefs [menu/handle (fn [event]
                                    (when (= :file/confirm-cancel (:event/type event))
                                      (deliver entered true)
                                      (deref gate 5000 nil))
                                    (handle event))]
          (try
            (with-instance
              (fn [first-app]
                (exit-waits-behind-new! first-app)
                (first-app {:event/type :file/confirm-cancel})
                (is (deref entered 2000 false) "Cancel is being answered")
                (events/retire!)
                (state/init-state! (assoc show :marker :next))
                (let [next-app (dispatcher-of (events/new-instance!))]
                  (deliver gate true)
                  (is (handled? first-app))
                  (testing "; and its next Exit back, late"
                    (first-app back)
                    (is (handled? first-app)))
                  (is (handled? next-app))
                  (let [s (state/get-raw-state)]
                    (is (= :next (:marker s)) "the next app's context")
                    (is (= (get-in show [:ui :dialogs]) (get-in s [:ui :dialogs])) "no question, nothing waits"))
                  (is (zero? @exits) "and it doesn't quit"))))
            (finally
              (deliver gate true))))))))

(deftest an-instance-writes-only-into-its-own-context-test
  (log-test/with-log
    (with-instance
      (fn [dispatch]
        (held-probe (fn [state] {:state (assoc-in state [:ui :probe] 1)
                                 :output/write-status {:engines 3}})
                    (fn [entered gate]
                      (dispatch {:event/type :timing/probe})
                      (is (deref entered 2000 false))
                      (state/init-state! (assoc (domains/build-initial-state) :marker :new))
                      (deliver gate true)
                      (is (handled? dispatch))))
        (let [s (state/get-raw-state)]
          (is (= :new (:marker s)) "the new context is untouched")
          (is (nil? (get-in s [:ui :probe])) "by the write computed from the one before")
          (is (nil? (get-in s output-runtime/status-path)) "and by a path write of that event"))
        (is (log-test/logged? 'laser-show.events.core :info #"not written"))))))

(deftest dev-events-are-routed-test
  (log-test/with-log
    (let [p (promise)]
      (is (= {:dev/deliver p} (handlers/handle-event {:event/type :dev/flush :promise p :state {}})))
      (is (= {:dev/swap-state {:f assoc-in :args [[:ui :probe] 1]}}
             (handlers/handle-event {:event/type :dev/write-state :f assoc-in :args [[:ui :probe] 1]
                                     :state {}})))
      (is (= {:state {:styles {:reload-trigger 1}}}
             (handlers/handle-event {:event/type :dev/reloaded :kind :styles :state {}})))
      (is (= {:state {:ui {:last-reload-timestamp 7}}}
             (handlers/handle-event {:event/type :dev/reloaded :kind :app :state {} :time 7})))
      (testing "through the whole pipeline: no :state, so no middleware adds anything"
        (is (= {:dev/deliver p} (events/handle-event-pipeline {:event/type :dev/flush :promise p
                                                               :state (state/get-raw-state) :time 0}))))
      (testing "and their effects"
        (events/event-handler {:event/type :dev/flush :promise p})
        (is (true? (deref p 0 ::not-delivered)))
        (events/event-handler {:event/type :dev/write-state :f assoc-in :args [[:ui :probe] 1]})
        (is (= 1 (get-in (state/get-raw-state) [:ui :probe])))))
    (is (not-any? #(str/includes? (str (:message %)) "Unknown event domain") (log-test/the-log)))
    (is (not-any? #(= :error (:level %)) (log-test/the-log)))))

(defn- a-probing
  [probes f]
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [event]
                                  (if-let [probe (get probes (:event/type event))]
                                    (probe event)
                                    (handle event)))]
      (f))))

(defn- a-notice [] (select-keys (get-in (state/get-raw-state) [:ui :notice]) [:text :level]))

(def ^:private a-failed-probe {:text "Something went wrong with Probe. Help › Open Log Folder has the details" :level :error})

(deftest a-throwing-handler-shows-a-notice-test
  (strict/with-strict-events false
    (fn []
      (let [throwing {:timing/probe (fn [_] (throw (ex-info "the probe's handler failed" {})))}]
        (log-test/with-log
          (testing "a press whose handler throws says so on the status bar, and the log has the event (improvement review 2026-12-03, 02 #8)"
            (a-probing throwing #(events/event-handler {:event/type :timing/probe}))
            (is (= a-failed-probe (a-notice)))
            (is (log-test/logged? 'laser-show.events.core :error Throwable #":timing/probe")))
          (testing "in the app too, on its event thread"
            (state/swap-state! assoc-in [:ui :notice] nil)
            (with-instance
              (fn [dispatch]
                (a-probing throwing #(do (dispatch {:event/type :timing/probe})
                                         (is (handled? dispatch))))
                (is (= a-failed-probe (a-notice)))
                (dispatch {:event/type :timing/set-bpm :bpm 99.0})
                (is (handled? dispatch))
                (is (= 99.0 (bpm)) "and the next event runs as ever")))))
        (testing "one notice per event type while it shows: no second notice, no second timer"
          (let [s (state/get-raw-state)]
            (is (= {} (a-probing throwing #(events/ordered-pipeline {:event/type :timing/probe :state s}))))
            (testing "; gone, the next failure shows again"
              (is (= (:text a-failed-probe)
                     (get-in (into {} (a-probing throwing #(events/ordered-pipeline {:event/type :timing/probe
                                                                                      :state (assoc-in s [:ui :notice] nil)})))
                             [:state :ui :notice :text]))))))
        (testing "the event changes nothing else"
          (let [s (assoc-in (state/get-raw-state) [:ui :notice] nil)
                effects (into {} (a-probing {:timing/probe (fn [{:keys [state]}]
                                                              (when (map? state) (throw (ex-info "after its edit" {}))))}
                                            #(events/ordered-pipeline {:event/type :timing/probe :state s})))]
            (is (= #{:state :dispatch-later} (set (keys effects))) "only the notice and its timer")
            (is (= (assoc-in s [:ui :notice] (get-in effects [:state :ui :notice])) (:state effects)))))))))

(deftest a-throwing-effect-shows-a-notice-and-the-rest-run-test
  (strict/with-strict-events false
    (fn []
      (log-test/with-log
        (with-redefs [persistent/write-project! (fn [& _] (throw (java.io.IOException. "No space left on device")))]
          (let [saving {:timing/probe (fn [{:keys [state]}]
                                        (array-map :state (assoc-in state [:ui :probe] 1)
                                                   :project/save {:file-path "/nowhere/show.zip" :files {}}
                                                   :dispatch {:event/type :timing/set-bpm :bpm 99.0}))}]
            (testing "probe a2: an effect that throws stops none of the event's effects after it"
              (a-probing saving #(events/event-handler {:event/type :timing/probe}))
              (is (= 1 (get-in (state/get-raw-state) [:ui :probe])) "its write")
              (is (= 99.0 (bpm)) "the follow-up after the save")
              (is (= a-failed-probe (a-notice)) "and the status bar names the event")
              (is (log-test/logged? 'laser-show.events.core :error java.io.IOException #":project/save")))
            (testing "while its notice shows, the same failure adds none"
              (let [id (get-in (state/get-raw-state) [:ui :notice :id])]
                (a-probing saving #(events/event-handler {:event/type :timing/probe}))
                (is (= id (get-in (state/get-raw-state) [:ui :notice :id])))))
            (testing "an effect of an inline follow-up names the follow-up; the event's own, after it, the event"
              (state/swap-state! assoc-in [:ui :notice] nil)
              (a-probing {:timing/probe (fn [{:keys [state]}]
                                          (array-map :state state
                                                     :dispatch {:event/type :timing/probe-2}
                                                     :project/save {:file-path "/nowhere/show.zip" :files {}}))
                          :timing/probe-2 (fn [{:keys [state]}]
                                            {:state state :project/save {:file-path "/nowhere/again.zip" :files {}}})}
                         #(events/event-handler {:event/type :timing/probe}))
              (is (= a-failed-probe (a-notice)))
              (is (log-test/logged? 'laser-show.events.core :error java.io.IOException #":timing/probe-2")))))))))

(deftest strict-events-rethrow-a-handlers-throw-test
  (strict/with-strict-events true
    (fn []
      (log-test/with-log
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"the probe's handler failed"
                              (a-probing {:timing/probe (fn [_] (throw (ex-info "the probe's handler failed" {})))}
                                         #(events/event-handler {:event/type :timing/probe}))))
        (is (nil? (get-in (state/get-raw-state) [:ui :notice])) "no notice")
        (is (log-test/logged? 'laser-show.events.core :error Throwable #":timing/probe") "and the log as ever")))))

(deftest strict-events-rethrow-an-effects-throw-test
  (strict/with-strict-events true
    (fn []
      (log-test/with-log
        (with-redefs [persistent/write-project! (fn [& _] (throw (java.io.IOException. "No space left on device")))]
          (is (thrown? java.io.IOException
                       (a-probing {:timing/probe (fn [{:keys [state]}]
                                                   (array-map :state (assoc-in state [:ui :probe] 1)
                                                              :project/save {:file-path "/nowhere/show.zip" :files {}}
                                                              :dispatch {:event/type :timing/set-bpm :bpm 99.0}))}
                                  #(events/event-handler {:event/type :timing/probe})))))
        (is (= 1 (get-in (state/get-raw-state) [:ui :probe])) "the effects before it ran")
        (is (not= 99.0 (bpm)) "and none after it")
        (is (nil? (get-in (state/get-raw-state) [:ui :notice])) "no notice")
        (is (log-test/logged? 'laser-show.events.core :error java.io.IOException #":project/save") "and the log as ever")))))

(defn- detector-entries []
  (filterv #(and (= "laser-show.events.core" (str (:logger-ns %)))
                 (str/includes? (str (:message %)) "lost update"))
           (log-test/the-log)))

(defn- set-bpm-with-a-write-in-between!
  [write!]
  (let [handle timing/handle]
    (with-redefs [timing/handle (fn [event] (write!) (handle event))]
      (events/event-handler {:event/type :timing/set-bpm :bpm 128.0}))))

(deftest lost-update-detector-test
  (isolation/with-system-properties {"laser-show.dev" "true"}
    (fn []
      (testing "a write by another writer between snapshot and reset logs a WARN"
        (log-test/with-log
          (set-bpm-with-a-write-in-between!
           #(state/swap-state! assoc-in [:projectors :elsewhere] {:name "written meanwhile"}))
          (let [entries (detector-entries)]
            (is (= 1 (count entries)))
            (is (= :warn (:level (first entries))))
            (is (str/includes? (:message (first entries)) ":timing/set-bpm"))
            (is (str/includes? (:message (first entries)) ":projectors")))
          (is (= 128.0 (get-in (state/get-raw-state) [:timing :bpm])))))
      (testing "the cues and transport are the event flow's alone now: a write to them in between is a WARN"
        (log-test/with-log
          (set-bpm-with-a-write-in-between!
           #(state/swap-state! assoc-in [:playback :active-cues (tg/ck 0 0)] {:run (random-uuid)}))
          (is (= 1 (count (filter #(= :warn (:level %)) (detector-entries)))))))
      (testing "nothing in between logs nothing"
        (log-test/with-log
          (events/event-handler {:event/type :timing/set-bpm :bpm 100.0})
          (is (empty? (detector-entries)))))
      (testing "the snapshot does not end up in app state"
        (is (empty? (meta (state/get-raw-state))))))))

(deftest lost-update-check-has-no-exemptions-test
  (testing "the show clock writes app state only through events now, so a write to what
            its mirror wrote is a lost update like any other (show clock 03 §7, invariant 3)"
    (isolation/with-system-properties {"laser-show.dev" "true"}
      (fn []
        (doseq [[path value] [[[:backend :streaming :cue-warnings] {[0 0] {:points 3000}}]
                              [[:backend :timecode] {:state :running :fps 25 :text "00:00:01:00"}]
                              [[:timing :global-clock] {:accumulated-beats 4.0}]
                              [[:playback :positions] {[0 0] 2.5}]
                              [[:backend :streaming :current-frame] {:points []}]]]
          (log-test/with-log
            (set-bpm-with-a-write-in-between! #(state/swap-state! assoc-in path value))
            (is (= 1 (count (filter #(= :warn (:level %)) (detector-entries)))) (str path))))))))

(deftest lost-update-detector-is-off-outside-dev-mode-test
  (isolation/with-system-properties {"laser-show.dev" nil}
    (fn []
      (log-test/with-log
        (set-bpm-with-a-write-in-between!
         #(state/swap-state! assoc-in [:projectors :elsewhere] {:name "written meanwhile"}))
        (is (empty? (detector-entries)))))))

(defn- seen-by-handler
  [event]
  ((#'events/with-fx-event identity) event))

(deftest fx-event-placeholder-test
  (testing "what the handler sees (UX plan 00 §3, Phase 0)"
    (is (= {:name "Balcony"}
           (:updates (seen-by-handler {:event/type :ui/update-dialog-data :dialog-id :zone-group-editor
                                       :updates {:name :fx/event} :fx/event "Balcony"}))))
    (is (false? (:enabled? (seen-by-handler {:event/type :projectors/set-enabled :projector-id :projector-10-0-0-5-1
                                             :enabled? :fx/event :fx/event false}))))
    (is (= 0.4 (:brightness (seen-by-handler {:event/type :projectors/set-calibration-brightness
                                              :brightness :fx/event :fx/event 0.4}))))
    (doseq [unchanged [{:event/type :timing/set-bpm :bpm 128.0}
                       {:event/type :x :updates {:label ":fx/event"}}
                       {:event/type :x :updates {:name {:nested :fx/event}} :fx/event "deeper"}]]
      (is (identical? unchanged (seen-by-handler unchanged)) (pr-str unchanged)))
    (testing ":state is never looked at"
      (let [state {:placeholder :fx/event}
            event (seen-by-handler {:event/type :x :state state :name :fx/event :fx/event "x"})]
        (is (identical? state (:state event)))
        (is (= "x" (:name event))))))
  (let [state (assoc-in (domains/build-initial-state) [:projectors :projector-10-0-0-5-1]
                        {:name "Out 1" :host "10.0.0.5" :service-id 1 :enabled? true})
        after (fn [event] (:state (events/handle-event-pipeline (assoc event :state state))))]
    (testing "through the pipeline, the handlers of the views' placeholders store the value"
      (is (= "Balcony" (get-in (after {:event/type :ui/update-dialog-data :dialog-id :zone-group-editor
                                       :updates {:name :fx/event} :fx/event "Balcony"})
                               [:ui :dialogs :zone-group-editor :name])))
      (is (false? (get-in (after {:event/type :projectors/set-enabled :projector-id :projector-10-0-0-5-1
                                  :enabled? :fx/event :fx/event false})
                          [:projectors :projector-10-0-0-5-1 :enabled?])))
      (is (= 0.4 (get-in (after {:event/type :projectors/set-calibration-brightness
                                 :brightness :fx/event :fx/event 0.4})
                         [:projector-ui :calibration-brightness]))))
    (testing "a placeholder without :fx/event (dispatched by hand) is left, with a warning"
      (log-test/with-log
        (is (= :fx/event (get-in (after {:event/type :ui/update-dialog-data :dialog-id :zone-group-editor
                                         :updates {:name :fx/event}})
                                 [:ui :dialogs :zone-group-editor :name])))
        (is (some #(and (= :warn (:level %))
                        (= "laser-show.events.core" (str (:logger-ns %)))
                        (str/includes? (str (:message %)) ":ui/update-dialog-data"))
                  (log-test/the-log)))))))

(defn- install-through-the-pipeline
  [src addons-dir]
  (state/swap-state! assoc-in [:backend :output :dir] (.getAbsolutePath ^File addons-dir))
  (let [got (promise)]
    (events/event-handler {:event/type :addons/install-picked :file-path (.getAbsolutePath ^File src)}
                          #(deliver got %))
    (let [event (deref got 5000 ::timeout)]
      (when (map? event)
        (events/event-handler event (fn [_])))
      event)))

(deftest install-effect-dispatches-installed-test
  (test-files/with-temp-dir "laser-show-core-test"
    (fn [dir]
      (let [{:keys [file]} (jar/build! (io/file dir "downloads") "sample")
            addons-dir (io/file dir "Zoë Smith" "addons")
            event (install-through-the-pipeline file addons-dir)
            pending (io/file addons-dir "sample.jar.new")]
        (is (= {:event/type :addons/installed
                :file (.getAbsolutePath pending)
                :replaced? false
                :descriptor {:id :test/sample :name "Sample add-on" :version "1.0.0"}}
               event)
            "from the effect's own thread, through dispatch")
        (is (.isFile pending) "the folder made, the jar in it as .jar.new")
        (is (= "Installed Sample add-on 1.0.0. Restart Laser Show to load it."
               (get-in (state/get-raw-state) [:ui :notice :text])))
        (is (= [(.getAbsolutePath pending)]
               (mapv :file (get-in (state/get-raw-state) [:backend :output :pending-installs]))))
        (testing "again, with a jar of that name already loaded from the folder: Replaced"
          (jar/build! addons-dir "sample")
          (is (true? (:replaced? (install-through-the-pipeline file addons-dir))))
          (is (= "Replaced Sample add-on 1.0.0. Restart Laser Show to load it."
                 (get-in (state/get-raw-state) [:ui :notice :text]))))))))

(deftest install-effect-dispatches-failed-for-a-bad-jar-test
  (test-files/with-temp-dir "laser-show-core-test"
    (fn [dir]
      (let [{:keys [file]} (jar/build! (io/file dir "downloads") "bundles-clojure")
            addons-dir (io/file dir "addons")
            event (install-through-the-pipeline file addons-dir)]
        (is (= {:event/type :addons/install-failed
                :file-path (.getAbsolutePath ^File file)
                :error "bundles-clojure.jar bundles Clojure; build it with Clojure as a provided dependency"}
               event))
        (is (empty? (.listFiles addons-dir)) "nothing written")
        (is (= {:text (str "Could not install bundles-clojure.jar: bundles-clojure.jar bundles Clojure; "
                           "build it with Clojure as a provided dependency")
                 :level :error}
               (select-keys (get-in (state/get-raw-state) [:ui :notice]) [:text :level])))
        (is (= [] (get-in (state/get-raw-state) [:backend :output :pending-installs])))
        (testing "a file that isn't a jar"
          (let [txt (doto (io/file dir "notes.txt") (spit "hi"))]
            (is (= "notes.txt is not a .jar file" (:error (install-through-the-pipeline txt addons-dir))))))))))

(defn- open-folder
  [path opener]
  (let [calls (atom [])
        dispatched (atom [])
        record (fn [step result]
                 (fn [^File dir]
                   (swap! calls conj [step (.getAbsolutePath dir)])
                   (if (instance? Throwable result) (throw result) result)))]
    (state/swap-state! assoc-in [:backend :output :dir] path)
    (events/set-folder-opener! {:desktop-open (record :desktop (:desktop opener))
                                :xdg-open (record :xdg-open (:xdg-open opener))
                                :os (constantly (:os opener))})
    (try
      (let [effect (:system/open-folder (handlers/handle-event {:event/type :addons/open-folder
                                                                :state (state/get-raw-state)}))]
        (deref ((get events/effects :system/open-folder) effect #(swap! dispatched conj %)) 5000 nil)
        {:dispatched @dispatched :calls @calls})
      (finally
        (events/set-folder-opener! nil)))))

(deftest open-folder-falls-back-to-xdg-open-test
  (test-files/with-temp-dir "laser-show-core-test"
    (fn [dir]
      (let [path (.getAbsolutePath (io/file dir "LaserShowProjects" "addons"))]
        (testing "Desktop can open it: only that"
          (let [{:keys [calls dispatched]} (open-folder path {:desktop true :os :linux})]
            (is (= [[:desktop path]] calls))
            (is (= [] dispatched))
            (is (.isDirectory (io/file path)) "made first, so there is something to open")))
        (testing "on Linux, Desktop can't (no OPEN, or it throws): xdg-open"
          (doseq [desktop [false (RuntimeException. "no desktop")]]
            (let [{:keys [calls dispatched]} (open-folder path {:desktop desktop :xdg-open true :os :linux})]
              (is (= [[:desktop path] [:xdg-open path]] calls))
              (is (= [] dispatched) "opened: no notice"))))
        (testing "not on Linux: no xdg-open"
          (is (= [[:desktop path]] (:calls (open-folder path {:desktop false :xdg-open true :os :macos})))))))))

(deftest open-folder-falls-back-to-a-notice-test
  (test-files/with-temp-dir "laser-show-core-test"
    (fn [dir]
      (let [path (.getAbsolutePath (io/file dir "Zoë Smith" "addons"))
            notice (str "Couldn't open the add-ons folder. It is at " path)]
        (doseq [opener [{:desktop false :os :macos}
                        {:desktop false :xdg-open false :os :linux}
                        {:desktop (RuntimeException. "no") :xdg-open (java.io.IOException. "no xdg-open") :os :linux}]]
          (testing (pr-str opener)
            (let [{:keys [dispatched]} (open-folder path opener)]
              (is (= [{:event/type :addons/open-folder-failed :path path}] dispatched))
              (events/event-handler (first dispatched) (fn [_]))
              (is (= {:text notice :level :info}
                     (select-keys (get-in (state/get-raw-state) [:ui :notice]) [:text :level]))))))
        (testing "a folder that can't be made: the notice too, and nothing is asked to open it"
          (let [file (doto (io/file dir "a-file") (spit "x"))
                path (.getAbsolutePath (io/file file "addons"))
                {:keys [dispatched calls]} (open-folder path {:desktop true :os :macos})]
            (is (= [] calls))
            (is (= [{:event/type :addons/open-folder-failed :path path}] dispatched))))))))

(def ^:private fake-interfaces
  [{:name "lo0" :up? true :loopback? true :broadcasts ["127.255.255.255"]}
   {:name "en0" :up? true :loopback? false :broadcasts ["192.168.1.255"]}
   {:name "en1" :up? true :loopback? false :broadcasts ["10.0.0.255"]}])

(def ^:private idn-raw
  {:address "10.0.0.5" :host-name "" :unit-id "0A 1B" :port 7255 :status {:ok true}
   :protocol-version {:major 1 :minor 0} :services [{:service-id 1 :name "Out 1"}] :relays nil :extra 1})

(def ^:private idn-found
  {:address "10.0.0.5" :host-name "10.0.0.5" :unit-id "0A 1B" :port 7255 :status {:ok true}
   :protocol-version {:major 1 :minor 0} :services [{:service-id 1 :name "Out 1"}] :relays [] :driver :idn})

(def ^:private nova-device
  {:device-key "NV-00123" :name "Nova 00123"
   :outputs [{:output-id 0 :name "Output A" :driver-config {:serial "NV-00123" :output 0}}]})

(def ^:private zeta-device
  {:device-key "0x1A2B" :name "Zeta 1A2B"
   :outputs [{:output-id 0 :name "Left" :driver-config {:host "10.0.0.9" :port 7300}}
             {:output-id 1 :name "Right" :driver-config {:host "10.0.0.9" :port 7301}}]})

(defn- discoverer
  [id n discover]
  (assoc (:driver (rd/recording-driver {:id id})) :name n :short-name "Test" :discover discover))

(defn- scan-with-networks!
  [{:keys [idn drivers timeout-ms interfaces broadcast-address scan-id]
    :or {idn (fn [& _] []) interfaces (constantly fake-interfaces)
         broadcast-address (get-in (domains/build-initial-state) [:projector-ui :broadcast-address])}}]
  (assert (not-any? :discover (driver/registered)) "no real :discover is registered")
  (let [got (promise)]
    (with-redefs [hello/discover-devices-with-services idn
                  discovery/interfaces interfaces]
      (run! driver/register! drivers)
      (try
        ((get events/effects :projectors/scan) (cond-> {:broadcast-address broadcast-address}
                                                 timeout-ms (assoc :timeout-ms timeout-ms)
                                                 scan-id (assoc :scan-id scan-id))
                                               #(deliver got %))
        (deref got 10000 ::timeout)
        (finally
          (run! #(driver/unregister! (:id %)) drivers))))))

(defn- scan!
  [opts]
  (let [event (scan-with-networks! opts)]
    (cond-> event (map? event) (dissoc :networks :timeout-ms :os))))

(deftest scan-result-carries-the-os-test
  (is (contains? #{:macos :windows :linux :other} (:os (scan-with-networks! {}))))
  (is (contains? #{:macos :windows :linux :other}
                 (:os (scan-with-networks! {:idn (fn [& _] (throw (java.net.SocketException. "No route to host")))})))
      "a failed scan too, so its words can name the OS's reason"))

(deftest scan-result-carries-the-networks-test
  (is (= {:networks fake-interfaces :timeout-ms 3000}
         (select-keys (scan-with-networks! {}) [:networks :timeout-ms]))
      "the interfaces the scan read, for the header's sentence")
  (is (= {:networks fake-interfaces :timeout-ms 3000}
         (select-keys (scan-with-networks! {:idn (fn [& _] (throw (java.net.SocketException. "Network is unreachable")))})
                      [:networks :timeout-ms]))
      "a failed scan too"))

(deftest scan-runs-every-discoverer-test
  (let [^CountDownLatch started (CountDownLatch. 3)
        seen (atom {})
        loader (clojure.lang.DynamicClassLoader. (.getContextClassLoader (Thread/currentThread)))
        meet! (fn [k opts]
                (.countDown started)
                (swap! seen assoc k {:opts opts
                                     :loader (.getContextClassLoader (Thread/currentThread))
                                     :together? (.await started 2 TimeUnit/SECONDS)}))
        nova (assoc (discoverer :acme/nova "Acme Nova"
                                (fn [opts]
                                  (meet! :nova opts)
                                  [(update nova-device :outputs
                                           (fn [os] (map (fn [o]
                                                           (when-not (identical? loader (.getContextClassLoader (Thread/currentThread)))
                                                             (throw (ex-info "outputs read outside the driver's loader" {})))
                                                           o) os)))]))
                    ::driver/loader loader)
        zeta (discoverer :zeta/beam "Zeta" (fn [opts] (meet! :zeta opts) [zeta-device]))
        event (scan! {:idn (fn [& args] (meet! :idn (vec args)) [idn-raw]) :drivers [zeta nova]})]
    (is (= {:event/type :projectors/scan-complete
            :devices [idn-found (assoc nova-device :driver :acme/nova) (assoc zeta-device :driver :zeta/beam)]
            :warnings []}
           event)
        "IDN first, then the drivers by id, each device tagged with its :driver")
    (is (= #{:idn :nova :zeta} (set (keys @seen))))
    (is (every? :together? (vals @seen)) "all three ran at once")
    (is (= [["255.255.255.255" "192.168.1.255" "10.0.0.255"] 3000 1000] (:opts (:idn @seen)))
        "IDN's own scan: the limited broadcast and each interface's")
    (is (= {:timeout-ms 3000 :broadcast-address "255.255.255.255" :broadcast-addresses ["192.168.1.255" "10.0.0.255"]}
           (:opts (:nova @seen))
           (:opts (:zeta @seen)))
        "each discoverer gets the timeout, the scan's broadcast address and one per interface (G10)")
    (is (identical? loader (:loader (:nova @seen))) "with the add-on's classloader")
    (is (not (identical? loader (:loader (:zeta @seen)))))))

(deftest discoverers-get-broadcast-addresses-test
  (doseq [[networks expected] [[fake-interfaces ["192.168.1.255" "10.0.0.255"]]
                               [[{:up? true :loopback? false :broadcasts ["10.0.255.255"]}] ["10.0.255.255"]]
                               [[] []]]]
    (let [reads (atom 0)
          seen (atom [])
          discover (fn [opts] (swap! seen conj opts) [])
          opts {:timeout-ms 3000 :broadcast-address "192.0.2.255" :broadcast-addresses expected}]
      (scan! {:interfaces #(do (swap! reads inc) networks) :broadcast-address "192.0.2.255"
              :drivers [(discoverer :acme/nova "Nova" discover) (discoverer :zeta/beam "Zeta" discover)]})
      (is (= 1 @reads) "one interface snapshot for the entire scan")
      (is (= [opts opts] @seen) "the scan's selected broadcast is independent of the interface list"))))

(deftest invalid-driver-device-is-dropped-test
  (let [nova (discoverer :acme/nova "Acme Nova"
                         (fn [_] [nova-device
                                  {:name "no key" :outputs (:outputs nova-device)}
                                  {:device-key "NV-2" :name "Nova 2"}
                                  {:device-key "NV-3" :outputs [{:output-id 0 :driver-config {:f inc}}]}
                                  {:device-key "NV-4" :outputs [{:name "A" :driver-config {}}]}
                                  {:device-key "NV-5" :outputs [{:output-id 0 :driver-config {}} {:output-id 0 :driver-config {}}]}
                                  {:device-key "NV-6" :name 6 :outputs [{:output-id 0 :driver-config {}}]}
                                  "junk"
                                  (assoc nova-device :name "Nova again")
                                  {:device-key 7 :outputs [{:output-id "a" :driver-config {:n 1.5}}]}]))
        {:keys [devices warnings]} (scan! {:drivers [nova]})]
    (is (= [(assoc nova-device :driver :acme/nova)
            {:driver :acme/nova :device-key 7 :outputs [{:output-id "a" :driver-config {:n 1.5}}]}]
           devices)
        "only the devices with a usable shape: a key, outputs with ids and plain-data configs")
    (is (= ["Acme Nova: left out a device without a :device-key"
            "Acme Nova: left out device NV-2: it has no :outputs"
            "Acme Nova: left out device NV-3: an output's :driver-config isn't a map of plain data"
            "Acme Nova: left out device NV-4: an output has no :output-id"
            "Acme Nova: left out device NV-5: two outputs have :output-id 0"
            "Acme Nova: left out device NV-6: its :name isn't text"
            "Acme Nova: left out a device that isn't a map"
            "Acme Nova: left out a second device NV-00123"]
           warnings))))

(deftest failing-discoverer-gives-warning-test
  (let [zeta (discoverer :zeta/beam "Zeta" (fn [_] [zeta-device]))]
    (testing "one throws: its message, the others' devices"
      (is (= {:event/type :projectors/scan-complete
              :devices [idn-found (assoc zeta-device :driver :zeta/beam)]
              :warnings ["Acme Nova: libnova not found"]}
             (scan! {:idn (fn [& _] [idn-raw])
                     :drivers [zeta (discoverer :acme/nova "Acme Nova" (fn [_] (throw (ex-info "libnova not found" {}))))]}))))
    (testing "an Error (a native library missing), one with no message, a result that isn't a list"
      (is (= ["Acme Nova: no nova in java.library.path"]
             (:warnings (scan! {:drivers [(discoverer :acme/nova "Acme Nova"
                                                      (fn [_] (throw (UnsatisfiedLinkError. "no nova in java.library.path"))))]}))))
      (is (= ["Acme Nova: IllegalStateException"]
             (:warnings (scan! {:drivers [(discoverer :acme/nova "Acme Nova" (fn [_] (throw (IllegalStateException.))))]}))))
      (is (= ["Acme Nova: :discover returned something other than a list of devices"]
             (:warnings (scan! {:drivers [(discoverer :acme/nova "Acme Nova" (fn [_] nova-device))]}))))
      (is (= {:event/type :projectors/scan-complete :devices [] :warnings []}
             (scan! {:drivers [(discoverer :acme/nova "Acme Nova" (fn [_] nil))]}))
          "nil is no devices"))
    (testing "IDN fails, a driver answers: its devices, and IDN's error as a warning"
      (is (= {:event/type :projectors/scan-complete
              :devices [(assoc zeta-device :driver :zeta/beam)]
              :warnings ["IDN: Network is unreachable"]}
             (scan! {:idn (fn [& _] (throw (java.net.SocketException. "Network is unreachable")))
                     :drivers [zeta]}))))))

(deftest slow-discoverer-times-out-test
  (let [stuck (promise)]
    (try
      (is (= {:event/type :projectors/scan-complete :devices [idn-found]
              :warnings ["Acme Nova: no answer within 0.2 s" "Zeta: no answer within 0.2 s"]}
             (scan! {:timeout-ms 200 :idn (fn [& _] [idn-raw])
                     :drivers [(discoverer :acme/nova "Acme Nova" (fn [_] @stuck []))
                               (discoverer :zeta/beam "Zeta" (fn [{:keys [timeout-ms]}]
                                                              (Thread/sleep (+ timeout-ms 300)) [zeta-device]))]}))
          "a stalled driver and a driver that answers late both miss the same deadline")
      (testing "IDN can time out too; an empty successful discovery still counts"
        (is (= {:event/type :projectors/scan-complete :devices [] :warnings ["IDN: no answer within 0.2 s"]}
               (scan! {:timeout-ms 200 :idn (fn [& _] (deref stuck 1000 nil) [])
                       :drivers [(discoverer :acme/nova "Acme Nova" (constantly []))]}))))
      (finally (deliver stuck true)))))

(deftest all-discoverers-fail-gives-scan-failed-test
  (let [unreachable (fn [& _] (throw (java.net.SocketException. "Network is unreachable")))
        called (promise)]
    (testing "IDN and every driver fail: IDN's error, as before"
      (is (= {:event/type :projectors/scan-failed :error "Network is unreachable"}
             (scan! {:idn unreachable
                     :drivers [(discoverer :acme/nova "Acme Nova"
                                           (fn [_] (deliver called true) (throw (ex-info "libnova not found" {}))))]})))
      (is (realized? called) "a failure in IDN cannot bypass the other discoverers"))
    (testing "one fails, one times out"
      (let [stuck (promise)]
        (try
          (is (= {:event/type :projectors/scan-failed :error "Network is unreachable"}
                 (scan! {:idn unreachable :timeout-ms 100
                         :drivers [(discoverer :acme/nova "Acme Nova" (fn [_] @stuck []))]})))
          (finally (deliver stuck true)))))
    (testing "IDN alone, as before"
      (is (= {:event/type :projectors/scan-failed :error "Network is unreachable"} (scan! {:idn unreachable}))))))

(deftest idn-only-scan-unchanged-test
  (let [calls (atom [])
        idn (fn [& args] (swap! calls conj (vec args)) [idn-raw (assoc idn-raw :address "10.0.0.6" :host-name "Stage DAC" :port 7300)])]
    (is (not-any? :discover (driver/registered)) "the built-in drivers have no :discover")
    (is (= {:event/type :projectors/scan-complete
            :devices [idn-found (assoc idn-found :address "10.0.0.6" :host-name "Stage DAC" :port 7300)]
            :warnings []}
           (scan! {:idn idn})))
    (is (= [[["255.255.255.255" "192.168.1.255" "10.0.0.255"] 3000 1000]] @calls)
        "IDN's discovery is asked once, for every interface")
    (is (= {:event/type :projectors/scan-complete :devices [] :warnings []} (scan! {})) "nothing found")))

(deftest scan-sends-its-id-back-test
  (let [id (random-uuid)
        seen (atom [])]
    (is (= {:event/type :projectors/scan-complete :devices [idn-found] :warnings [] :scan-id id}
           (scan! {:idn (fn [& _] [idn-raw]) :scan-id id
                   :drivers [(discoverer :acme/nova "Acme Nova" (fn [opts] (swap! seen conj opts) []))]}))
        "the completion says which Scan it answers")
    (is (not-any? :scan-id @seen) "a discoverer isn't given it")
    (is (= {:event/type :projectors/scan-failed :error "Network is unreachable" :scan-id id}
           (scan! {:idn (fn [& _] (throw (java.net.SocketException. "Network is unreachable"))) :scan-id id}))
        "and so does a failure")))

(deftest a-scan-that-throws-an-error-still-ends-test
  (let [id (random-uuid)
        got (promise)]
    (log-test/with-log
      (with-redefs [discovery/scan (fn [_] (throw (StackOverflowError. "deep")))]
        ((get events/effects :projectors/scan) {:broadcast-address "255.255.255.255" :scan-id id} #(deliver got %))
        (is (= {:event/type :projectors/scan-failed :error "deep" :scan-id id} (dissoc (deref got 3000 ::timeout) :os))
            "an Error still ends the scan, so Scan isn't left stuck"))
      (is (log-test/logged? 'laser-show.events.effects.async :error [StackOverflowError #"deep"] #"Device scan failed")))))

(deftest a-recent-read-that-throws-an-error-is-logged-test
  (let [read (promise)]
    (log-test/with-log
      (with-redefs [recent-file/shows (fn [_] (deliver read true) (throw (StackOverflowError. "too deep")))]
        ((get events/effects :recent/read) {:path "/tmp/recent.edn" :on-result {:event/type :file/recent-loaded}}
                                           (fn [_] (throw (AssertionError. "nothing is dispatched"))))
        (is (true? (deref read 2000 false)))
        (is (wait/until #(log-test/logged? 'laser-show.events.effects.async :warn [StackOverflowError #"too deep"]
                                           #"recent shows")
                        {:timeout-ms 2000})
            "the read's Error is logged, with the throwable")))))

(deftest inner-pipeline-is-the-pipelines-core-test
  (testing "the live edits' pipeline is the full pipeline's core: the same handler result for an edit, before
            the outer wrappers (history, dirty, output sync, autosave) add theirs"
    (let [s (-> (domains/build-initial-state)
                (tg/with-fx [0 0] {:active? true :items [{:id #uuid "00000000-0000-0000-0000-0000000000c1" :effect-id :rotation
                                                  :enabled? true :params {:angle 0.0}}]}))
          event {:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                 :effect-instance-id #uuid "00000000-0000-0000-0000-0000000000c1" :param-key :angle :value 30.0
                 :state s :time 1000}
          inner (:state (events/inner-pipeline event))
          full (:state (events/handle-event-pipeline event))]
      (is (= 30.0 (get-in inner (tg/fx-path inner [0 0] :items 0 :params :angle))))
      (is (= (:chains inner) (:chains full)))
      (is (= (:history s) (:history inner)) "no history of its own: the outer wrappers add it"))))

(deftest check-effect-dispatches-each-result-test
  (let [got (atom [])
        done (java.util.concurrent.CountDownLatch. 2)]
    (with-redefs [hello/check-unit (fn [host port timeout-ms]
                                     (if (= "x.invalid" host)
                                       (throw (java.net.UnknownHostException. "x.invalid"))
                                       {:state :silent :address host :port port :timeout timeout-ms}))
                  discovery/interfaces (constantly fake-interfaces)]
      ((get events/effects :projectors/check) [{:projector-id :a :check-id :ca :host "10.0.0.5" :port 7300}
                                              {:projector-id :b :check-id :cb :host "x.invalid" :port 7255}]
                                             (fn [e] (swap! got conj e) (.countDown done)))
      (is (.await done 5 java.util.concurrent.TimeUnit/SECONDS)))
    (let [by-id (into {} (map (juxt :projector-id identity)) @got)]
      (is (= {:event/type :projectors/check-result :projector-id :a :check-id :ca
              :reach {:state :silent :address "10.0.0.5" :port 7300 :timeout 1000}
              :networks fake-interfaces}
             (dissoc (:a by-id) :os))
          "one result per check, with its id, waiting 1 s for each answer")
      (is (contains? #{:macos :windows :linux :other} (:os (:a by-id))) "the OS, read in the effect")
      (is (= {:state :failed :error "x.invalid" :class "java.net.UnknownHostException"} (:reach (:b by-id)))
          "a throw is a :failed result"))))
