(ns laser-show.events.menu-system-handlers-test
  "Tests for File > Exit and Help menu handlers that return non-:state effects,
   and the rig file's part of Exit and shutdown."
  (:require
   [clojure.java.io :as io]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [laser-show.app :as app]
   [laser-show.common.app-dirs :as app-dirs]
   [laser-show.dev-config :as dev-config]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.menu :as menu]
   [laser-show.routing.zone-effects :as ze]
   [laser-show.state.core :as state]
   [laser-show.state.domains :as domains]
   [laser-show.state.history :as history]
   [laser-show.state.rig-store :as rig-store]
   [laser-show.test-support.files :as test-files]
   [laser-show.test-support.isolation :as isolation]
   [laser-show.test-support.wait :as wait]))

(use-fixtures :each (fn [f]
                      (state/init-state! (domains/build-initial-state))
                      (events/set-exit-fn! nil)
                      (try (f) (finally (events/set-exit-fn! nil)))))

(deftest exit-handler-test
  (is (= {:system/exit true}
         (menu/handle {:event/type :file/exit :state (state/get-raw-state)}))))

(deftest exit-effect-is-registered-test
  (testing "the wired pipeline knows :system/exit; with no application running it is ignored"
    (is (nil? (events/event-handler {:event/type :file/exit})))
    (isolation/with-system-properties {"laser-show.dev" "true"}
      #(is (nil? (events/event-handler {:event/type :file/exit}))))))

(deftest exit-effect-calls-the-registered-exit-fn-test
  (let [exits (atom 0)]
    (events/set-exit-fn! #(swap! exits inc))
    (events/event-handler {:event/type :file/exit})
    (is (= 1 @exits))
    (testing "a dirty project asks first and does not exit"
      (state/swap-state! assoc-in [:project :dirty?] true)
      (events/event-handler {:event/type :file/exit})
      (is (= 1 @exits))
      (is (true? (get-in (state/get-raw-state) [:ui :dialogs :unsaved-confirm :open?]))))
    (testing "Don't Save then exits"
      (events/event-handler {:event/type :file/confirm-discard})
      (is (= 2 @exits)))))

(defn- rigged
  [path]
  (-> (domains/build-initial-state)
      (assoc :projectors {:p1 {:name "Laser L" :host "10.0.0.1" :port 7255 :enabled? true :zone-groups []
                               :stable-id [:host "10.0.0.1" 0]}})
      (assoc-in [:rig-file :path] path)
      (assoc-in [:project :document-id] (random-uuid))
      (history/mark-clean)))

(defn- confirm-dialog []
  (get-in (state/get-raw-state) [:ui :dialogs :unsaved-confirm]))

(defn- rename-cue!
  [text]
  (events/event-handler {:event/type :cue-chain/set-name :col 2 :row 0 :name text}))

(defn- lock-free?
  [path]
  (if-let [k (rig-store/try-lock path)]
    (do (rig-store/release! k) true)
    false))

(deftest retry-success-after-a-new-edit-asks-again-test
  (let [path "/tmp/never-written/rig.edn"
        failed (update (rigged path) :rig-file assoc :status :write-failed :error "No space left on device")
        asked (:state (menu/handle {:event/type :file/exit :state failed}))
        retried (menu/handle {:event/type :file/confirm-retry :state asked})
        exit-then (get-in retried [:dispatch :then])
        written {:event/type :rig/written :path path :seq 1 :at 5000 :then exit-then}
        exits (atom 0)]
    (events/set-exit-fn! #(swap! exits inc))
    (testing "Try again's Exit carries the permission it was given"
      (is (= :rig (get-in asked [:ui :dialogs :unsaved-confirm :reason])))
      (is (= {:event/type :file/exit :force? true :rig-force? true
              :authorized {:document-id (get-in failed [:project :document-id]) :dirty? false}}
             exit-then)))
    (testing "an edit lands while the rig is written: once it is, the show's question, and no exit"
      (state/swap-state! (constantly (:state retried)))
      (rename-cue! "While the rig was written")
      (events/event-handler written)
      (is (zero? @exits))
      (is (= :saved (get-in (state/get-raw-state) [:rig-file :status])))
      (is (= {:open? true :pending {:event/type :file/exit}} (select-keys (confirm-dialog) [:open? :pending])))
      (is (nil? (:reason (confirm-dialog))) "the show's question, not the rig's")
      (testing "; Don't Save then quits"
        (events/event-handler {:event/type :file/confirm-discard})
        (is (= 1 @exits))))
    (testing "nothing changed meanwhile: it quits, once"
      (reset! exits 0)
      (state/swap-state! (constantly (:state retried)))
      (events/event-handler written)
      (is (= 1 @exits))
      (is (not (:open? (confirm-dialog)))))))

(deftest try-again-superseded-by-an-autosave-still-quits-test
  (let [dir (test-files/temp-dir! "menu-system-rig")
        path (str (io/file dir "rig.edn"))
        exits (atom 0)
        entered (promise)
        gate (promise)]
    (events/set-exit-fn! #(swap! exits inc))
    (with-redefs [rig-store/write! (wait/gated rig-store/write! entered gate)
                  rig-store/write-delay-ms 50]
      (try
        (state/swap-state! (constantly (update (rigged path) :rig-file assoc :status :write-failed :error "No space left on device")))
        (events/event-handler {:event/type :rig/retry-write})
        (is (true? (deref entered 2000 false)) "the writer is busy with a write")
        (events/event-handler {:event/type :file/exit})
        (is (= :rig (:reason (confirm-dialog))) "the rig's question")
        (events/event-handler {:event/type :file/confirm-retry})
        (events/event-handler {:event/type :rig/set-middle :middle :both})
        (deliver gate true)
        (is (wait/until #(= 1 @exits)) "the newer rig is written, and Exit carries on")
        (is (= :both (get-in (rig-store/read! path) [:doc :rig :middle])) "with the edit in the file")
        (is (= :saved (get-in (state/get-raw-state) [:rig-file :status])))
        (is (wait/holds-for 200 #(= 1 @exits)) "once")
        (finally
          (deliver gate true)
          (rig-store/flush! 2000)
          (test-files/delete-tree! dir))))))

(deftest exit-waits-for-a-rig-write-in-flight-test
  (let [dir (test-files/temp-dir! "menu-system-rig")
        path (str (io/file dir "rig.edn"))
        exits (atom [])
        exit-while-writing! (fn [edit-text]
                              (let [entered (promise)
                                    gate (promise)]
                                (with-redefs [rig-store/write! (wait/gated rig-store/write! entered gate)]
                                  (try
                                    (state/swap-state! (constantly (rigged path)))
                                    (events/event-handler {:event/type :rig/retry-write})
                                    (is (true? (deref entered 2000 false)) "the writer has taken the rig")
                                    (events/event-handler {:event/type :file/exit})
                                    (is (empty? @exits) "Exit waits for the write's outcome")
                                    (is (false? (lock-free? path)) "the lock stays held while it runs")
                                    (when edit-text (rename-cue! edit-text))
                                    (deliver gate true)
                                    (is (wait/until #(= :saved (get-in (state/get-raw-state) [:rig-file :status]))))
                                    (finally
                                      (deliver gate true))))))]
    (events/set-exit-fn! #(do (swap! exits conj {:state (state/get-raw-state) :lock-free? (lock-free? path)})
                              (#'app/stop-rig-file!)))
    (try
      (is (true? (rig-store/lock! path)) "this window's lock, as start-up takes it")
      (testing "an edit made while the rig was written is asked about before quitting"
        (exit-while-writing! "While the rig was written")
        (is (wait/until #(:open? (confirm-dialog))))
        (is (= {:event/type :file/exit} (:pending (confirm-dialog))))
        (is (empty? @exits))
        (is (false? (lock-free? path)) "the lock is still this window's"))
      (testing "nothing changed: Exit quits once the write is done, and only then is the lock let go"
        (exit-while-writing! nil)
        (is (wait/until #(= 1 (count @exits))))
        (let [{at-exit :state :keys [lock-free?]} (first @exits)]
          (is (= :saved (get-in at-exit [:rig-file :status])) "the rig was written before the exit")
          (is (false? lock-free?) "held until shutdown"))
        (is (wait/until #(lock-free? path)) "let go by shutdown, after the write")
        (is (= 1 (count @exits))))
      (finally
        (rig-store/flush! 2000)
        (rig-store/unlock!)
        (test-files/delete-tree! dir)))))

(deftest shutdown-lets-go-of-the-rig-lock-after-the-write-test
  (let [dir (test-files/temp-dir! "menu-system-rig")
        path (str (io/file dir "rig.edn"))
        doc {:projectors {} :virtual-projectors {} :rig {:order []}
             :chains {:projector-effects {}} :zone-groups {}}
        gated! (fn [entered]
                 (is (true? (rig-store/lock! path)))
                 (rig-store/submit! path doc (fn [_]) 0)
                 (is (true? (deref entered 2000 false)) "the writer has taken the rig"))]
    (try
      (testing "the lock is held until the write running is done"
        (let [entered (promise)
              gate (promise)]
          (with-redefs [rig-store/write! (wait/gated rig-store/write! entered gate)]
            (try
              (gated! entered)
              (let [stopped (future (#'app/stop-rig-file!))]
                (is (wait/holds-for 100 #(not (realized? stopped))) "shutdown waits for the writer")
                (is (false? (lock-free? path)))
                (deliver gate true)
                (is (not= :timeout (deref stopped 5000 :timeout)))
                (is (.exists (io/file path)) "written")
                (is (lock-free? path) "then let go"))
              (finally
                (deliver gate true))))))
      (finally
        (rig-store/flush! 2000)
        (rig-store/unlock!)
        (test-files/delete-tree! dir)))))

(deftest shutdown-wait-for-the-rig-is-bounded-test
  (let [dir (test-files/temp-dir! "menu-system-rig")
        path (str (io/file dir "rig.edn"))
        entered (promise)
        gate (promise)]
    (with-redefs [rig-store/write! (wait/gated rig-store/write! entered gate)
                  rig-store/flush-ms 200]
      (try
        (is (true? (rig-store/lock! path)))
        (rig-store/submit! path {} (fn [_]) 0)
        (is (true? (deref entered 2000 false)) "the writer has taken the rig")
        (let [t0 (System/currentTimeMillis)]
          (#'app/stop-rig-file!)
          (is (<= 200 (- (System/currentTimeMillis) t0) 2000) "it waited, at most flush-ms"))
        (is (lock-free? path))
        (finally
          (deliver gate true)
          (rig-store/flush! 2000)
          (rig-store/unlock!)
          (test-files/delete-tree! dir))))))

(deftest exit-asks-about-a-rig-write-that-failed-while-it-waited-test
  (let [dir (test-files/temp-dir! "menu-system-rig")
        path (str (io/file dir "rig.edn"))
        entered (promise)
        gate (promise)
        exits (atom 0)]
    (events/set-exit-fn! #(swap! exits inc))
    (with-redefs [rig-store/write! (fn [_path _doc]
                                     (deliver entered true)
                                     @gate
                                     {:error "No space left on device"})]
      (try
        (state/swap-state! (constantly (rigged path)))
        (events/event-handler {:event/type :rig/retry-write})
        (is (true? (deref entered 2000 false)) "the writer has taken the rig")
        (events/event-handler {:event/type :file/exit})
        (deliver gate true)
        (is (wait/until #(= :rig (:reason (confirm-dialog)))) "the rig's question")
        (let [s (state/get-raw-state)]
          (is (= {:status :write-failed :error "No space left on device"}
                 (select-keys (:rig-file s) [:status :error])))
          (is (= "Rig not saved: No space left on device" (get-in s [:ui :notice :text])))
          (is (= "No space left on device" (:error (confirm-dialog)))))
        (is (zero? @exits))
        (testing "; Quit anyway quits"
          (events/event-handler {:event/type :file/confirm-discard})
          (is (= 1 @exits)))
        (finally
          (deliver gate true)
          (rig-store/flush! 2000)
          (test-files/delete-tree! dir))))))

(deftest debug-toggles-flip-their-switch-and-say-so-in-state-test
  (testing "IDN stream logging: the dev-config switch and [:debug :idn-stream-logging?]"
    (let [was (dev-config/idn-stream-logging?)]
      (try
        (dev-config/set-idn-stream-logging! false)
        (let [on (:state (menu/handle {:event/type :help/toggle-idn-stream-logging :state (state/get-raw-state)}))]
          (is (true? (dev-config/idn-stream-logging?)))
          (is (true? (get-in on [:debug :idn-stream-logging?])))
          (let [off (:state (menu/handle {:event/type :help/toggle-idn-stream-logging :state on}))]
            (is (false? (dev-config/idn-stream-logging?)))
            (is (false? (get-in off [:debug :idn-stream-logging?])))))
        (finally (dev-config/set-idn-stream-logging! was)))))
  (testing "zone routing debug: from state's flag, the routing's switch follows"
    (let [was (ze/routing-debug?)]
      (try
        (let [on (:state (menu/handle {:event/type :help/toggle-zone-routing-debug
                                       :state (assoc-in (state/get-raw-state) [:debug :zone-routing-debug?] false)}))]
          (is (true? (get-in on [:debug :zone-routing-debug?])))
          (is (true? (ze/routing-debug?)))
          (let [off (:state (menu/handle {:event/type :help/toggle-zone-routing-debug :state on}))]
            (is (false? (get-in off [:debug :zone-routing-debug?])))
            (is (false? (ze/routing-debug?)))))
        (finally (if was (ze/enable-routing-debug!) (ze/disable-routing-debug!)))))))

(deftest documentation-handler-test
  (let [result (menu/handle {:event/type :help/documentation :state (state/get-raw-state)})]
    (is (= {:system/open-url "https://github.com/zbear0808/laser-idn-project#a-tour-of-the-app"} result)
        "the README's tour, for users, not the developer docs in /tree/master/docs")))

(deftest open-log-folder-opens-the-log-dir-test
  (isolation/with-system-properties {"laser-show.app-dir" "/menu-system-test"}
    #(is (= {:system/open-folder {:path (app-dirs/logs-dir)
                                  :on-failed {:event/type :help/open-log-folder-failed}}}
            (menu/handle {:event/type :help/open-log-folder :state (state/get-raw-state)})))))

(deftest open-log-folder-failed-names-the-path-test
  (let [notice (get-in (menu/handle {:event/type :help/open-log-folder-failed :path "/menu-system-test/logs"
                                     :state (state/get-raw-state)})
                       [:state :ui :notice])]
    (is (= "Couldn't open the log folder. It is at /menu-system-test/logs" (:text notice)))
    (is (= :info (:level notice)))))

(deftest reload-handlers-return-effects-only-test
  (testing "no :state, so the reload can't be overwritten by a stale snapshot"
    (is (= {:dev/reload :styles}
           (menu/handle {:event/type :help/reload-styles :state (state/get-raw-state)})))
    (is (= {:dev/reload :app}
           (menu/handle {:event/type :help/reload-app :state (state/get-raw-state)})))))

(deftest reload-styles-pipeline-keeps-trigger-test
  (testing "the reload trigger bumped by the effect survives the event"
    (events/event-handler {:event/type :help/reload-styles})
    (if (try (requiring-resolve 'clojure.tools.namespace.find/find-namespaces-in-dir)
             (catch Throwable _ nil))
      (is (= 1 (get-in (state/get-raw-state) [:styles :reload-trigger])))
      (is (nil? (get-in (state/get-raw-state) [:styles :reload-trigger]))))))

(deftest dev-reloaded-test
  (let [s0 (state/get-raw-state)
        reloaded #(:state (events/handle-event-pipeline {:event/type :dev/reloaded :kind %1 :state %2 :time 1234}))
        unchanged-history-and-dirty (fn [s]
                                      (is (= (:history s0) (:history s)) "no undo entry")
                                      (is (= (get-in s0 [:project :dirty?]) (get-in s [:project :dirty?])) "not dirty")
                                      (is (not (get-in s [:project :dirty?]))))]
    (testing ":styles bumps the reload trigger"
      (let [s (reloaded :styles s0)]
        (is (= 1 (get-in s [:styles :reload-trigger])))
        (is (= 2 (get-in (reloaded :styles s) [:styles :reload-trigger])))
        (unchanged-history-and-dirty s)))
    (testing ":app sets the reload timestamp to the event's :time"
      (let [s (reloaded :app s0)]
        (is (= 1234 (get-in s [:ui :last-reload-timestamp])))
        (is (= (:styles s0) (:styles s)))
        (unchanged-history-and-dirty s)))
    (testing "through the wired pipeline: :time is the co-effect's"
      (let [t0 (System/currentTimeMillis)]
        (events/event-handler {:event/type :dev/reloaded :kind :app})
        (is (<= t0 (get-in (state/get-raw-state) [:ui :last-reload-timestamp]) (System/currentTimeMillis)))))))
