(ns laser-show.app-logs-test
  "app's catches at start and stop log what they caught, its stack trace
   with it, not only its message; -main's failed start is logged, stopped,
   shown and exits 1. No app is mounted and no JVM exits."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.app :as app]
            [laser-show.common.log-file :as log-file]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.link :as link]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.isolation :as isolation])
  (:import [java.io File]
           [javafx.application Platform]))

(defn- thrower [e]
  (fn [& _] (throw e)))

(deftest a-show-that-cant-reopen-logs-why-test
  (test-files/with-temp-dir "app-logs-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            show (str (io/file dir "show.zip"))
            e (ex-info "bad show" {})]
        (spit show "")
        (recent-file/write! recent [show])
        (log-test/with-log
          (with-redefs [persistent/open-project (constantly {:files {}})
                        menu/prepare-open (thrower e)]
            (is (false? (:reopened? (app/startup-show (domains/build-initial-state) recent)))))
          (is (log-test/logged? 'laser-show.app :error e #"Can't reopen .*show\.zip")))))))

(deftest a-failed-stop-logs-what-it-caught-test
  (testing "each step's failure is caught, so the stop goes on to the next"
    (doseq [[step! throws message] [[#'app/stop-streaming! #'output-runtime/drain! #"Error stopping streaming engines"]
                                    [#'app/finish-events! #'events/flush! #"Error finishing the queued events"]
                                    [#'app/stop-rig-file! #'rig-store/flush! #"Error writing the rig file"]]
            :let [e (RuntimeException. "stop")]]
      (log-test/with-log
        (with-redefs-fn {#'rig-store/unlock! (constantly nil) throws (thrower e)} step!)
        (is (log-test/logged? 'laser-show.app :warn e message)))))
  (testing "the MIDI inputs and OSC server, Carabiner and the CDJ network"
    (let [midi (RuntimeException. "midi")
          carabiner (RuntimeException. "carabiner")
          cdj (RuntimeException. "cdj")]
      (log-test/with-log
        (with-redefs [devices/release! (thrower midi)
                      link/release! (thrower carabiner)
                      djlink/release! (thrower cdj)]
          (#'app/release-devices!))
        (is (log-test/logged? 'laser-show.app :warn midi #"MIDI inputs and the OSC server"))
        (is (log-test/logged? 'laser-show.app :warn carabiner #"Carabiner"))
        (is (log-test/logged? 'laser-show.app :warn cdj #"CDJ network"))))))

(deftest a-failed-start-is-logged-stopped-shown-and-exits-1-test
  (let [e (ex-info "The output runtime couldn't open: Address already in use" {})
        calls (atom [])
        implicit-exit? (Platform/isImplicitExit)]
    (try
      (isolation/with-system-properties {"laser-show.app-dir" "/app-logs-test"}
        (fn []
          (log-test/with-log
            (with-redefs [log-file/attach! (fn [{:keys [dir file-name]}] (str dir "/" file-name))
                          log-file/route-timbre! #(swap! calls conj [:timbre])
                          log-file/log-uncaught! #(swap! calls conj [:uncaught])
                          app/start! (thrower e)
                          app/stop! #(swap! calls conj [:stop])
                          app/show-start-failure! (fn [text detail] (swap! calls conj [:shown text (str/includes? detail "Address already in use")]))
                          app/exit-jvm! #(swap! calls conj [:exit %])]
              (app/-main))
            (is (= [[:timbre] [:uncaught] [:stop]
                    [:shown "The output runtime couldn't open: Address already in use\n\nThe log is in /app-logs-test/logs (laser-show.log)." true]
                    [:exit 1]]
                   @calls)
                "stopped before the dialog, and exit 1 after it")
            (is (log-test/logged? 'laser-show.app :error e #"Laser Show couldn't start"))
            (is (log-test/logged? 'laser-show.app :info #"^Laser Show dev · .* · log /app-logs-test/logs/laser-show\.log$")
                "the run's first line"))))
      (finally (Platform/setImplicitExit implicit-exit?)))))

(deftest a-start-that-returns-shows-nothing-test
  (let [calls (atom [])]
    (with-redefs [log-file/attach! (constantly "/app-logs-test/logs/laser-show.log")
                  log-file/route-timbre! (constantly nil)
                  log-file/log-uncaught! (constantly nil)
                  app/start! (constantly :app)
                  app/show-start-failure! (fn [& _] (swap! calls conj :shown))
                  app/exit-jvm! (fn [_] (swap! calls conj :exit))]
      (app/-main))
    (is (= [] @calls))))

(deftest start-failure-text-test
  (is (= "NullPointerException\n\nThe log is in /u/logs (laser-show.log)."
         (#'app/start-failure-text (NullPointerException.) "/u/logs"))))
