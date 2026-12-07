(ns laser-show.ui-test.fixtures
  "Fixtures shared by the TestFX UI test namespaces. Every UI test namespace
   uses both:

     (use-fixtures :once fixtures/with-toolkit)
     (use-fixtures :each fixtures/with-app)

   with-app mounts a fresh app for each test, so any test can run on its own,
   with its main window inside JavaFX's headless screen (headless-window).
   On the first failure or error in a test it saves a screenshot to
   test-results/<namespace>/<test>.png (CI uploads test-results/). What is
   uncaught on the FX thread or another thread from the mount to the unmount
   is an error of that test (drain-uncaught!)."
  (:require [beat-carabiner.core :as bc]
            [clojure.string :as str]
            [clojure.test :as t]
            [clojure.tools.logging :as log]
            [laser-show.app :as app]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.history :as history]
            [laser-show.test-support.isolation :as isolation]
            [laser-show.test-support.starter :as starter]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.input Clipboard ClipboardContent DataFormat]
           [org.testfx.util WaitForAsyncUtils]))

(defn- take-uncaught!
  "What TestFX caught uncaught, on the FX thread or another thread, and
   still holds, oldest first, which it then holds no more. Its handler is
   the JVM's default uncaught-exception handler, so it gets what kills any
   thread with no handler of its own (the show clock's, an engine's, an
   executor's), and its next async call (each robot action makes one)
   throws the oldest: in whichever test makes it, or, after a namespace's
   last test, in cleanupStages, outside any test, which ends the whole run.
   A no-op async call takes them one by one, as it throws before it runs
   anything. At most 10; the rest are cleared."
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
  "take-uncaught! once the FX thread has run what is queued (ui/sync-fx!,
   two rounds: WaitForAsyncUtils/checkException would wait five)."
  []
  (ui/sync-fx!)
  (take-uncaught!))

(defn- log-uncaught!
  "Log errors, uncaught on the FX thread or another thread when no test was
   running."
  [errors when]
  (doseq [^Throwable e errors]
    (log/error e "Uncaught on the FX thread or another thread" when "(no test's, so logged instead)")))

(defn- os-clipboard
  "Everything on the OS clipboard, each of its formats with its content."
  []
  (ui/on-fx-thread
   #(let [clipboard (Clipboard/getSystemClipboard)]
      (into {} (for [^DataFormat format (.getContentTypes clipboard)
                     :let [content (.getContent clipboard format)]
                     :when (some? content)]
                 [format content])))))

(defn- restore-os-clipboard!
  "Put back what os-clipboard took, or empty the clipboard if it was empty."
  [contents]
  (ui/on-fx-thread
   #(let [clipboard (Clipboard/getSystemClipboard)]
      (if (seq contents)
        (.setContent clipboard (doto (ClipboardContent.) (.putAll ^java.util.Map contents)))
        (.clear clipboard)))))

(defn- keeping-os-clipboard
  "(f), then the OS clipboard as it was before, images and files included,
   on a native platform only: there the copy tests write the user's real
   clipboard (a visible run). Headless, the clipboard is JavaFX's own, in
   memory. A clipboard that can't be read or put back is logged, not
   thrown: from the once fixture that would end the whole run."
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
  "Once fixture: registers TestFX's primary stage, closes the stages after.
   What was uncaught on the FX thread or another thread outside the
   namespace's tests is logged rather than thrown out of this fixture, which
   would end the whole run. In a visible run the OS clipboard is put back as
   it was before the namespace (keeping-os-clipboard)."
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
  (when-let [v (first t/*testing-vars*)]
    (let [{:keys [ns name]} (meta v)]
      (str "test-results/" (str/replace (str (ns-name ns)) "." "/")
           "/" name ".png"))))

(defn- screenshot-on-failure
  "Wrap clojure.test/report so the first :fail/:error in a test captures the
   UI while it is still mounted."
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
  "The clojure.test report of e, uncaught on the FX thread or another
   thread when."
  [e when]
  {:type :error :message (str "Uncaught on the FX thread or another thread " when) :expected nil :actual e})

(defn- uncaught-fails-the-test
  "Wrap report (screenshot-on-failure's) so that, as a test ends with its
   app still mounted, what was uncaught on the FX thread or another thread
   since the mount is reported as its errors. A report during :end-test-var
   comes after test-var's try, so nothing may be thrown from it. tested gets
   the test's var."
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
  "Report what was uncaught on the FX thread or another thread while the
   app was unmounted after the test v as errors of v, through report: after
   test-var, with v bound as the test, and no screenshot, which would show
   no app."
  [report v]
  (try
    (when-let [errors (seq (drain-uncaught!))]
      (binding [t/*testing-vars* (cond-> t/*testing-vars* v (conj v))]
        (doseq [e errors]
          (report (uncaught-report e "while its app was unmounted")))))
    (catch Throwable e
      (log/error e "Could not check for uncaught exceptions after unmounting the app"))))

(def headless-window
  "The main window's size in every UI test, inside the 1000 × 1000 screen of
   JavaFX's headless platform (HeadlessApplication). At the app's default,
   1200 × 800 (state.domains), it opens past the screen's left edge, and a
   frame drawn at the fullscreen size and blitted at the other throws in the
   headless window's blit (CI run 47019268154). JavaFX centres it: views/root
   sets no position, so it opens at (0, 67), where a fullscreen frame blitted
   still runs past the screen's last row. A test that goes fullscreen moves
   the window to (0, 0) first (menu-bar-test, CI run 47278644205)."
  {:width 1000 :height 800})

(defn- fitted
  "state with its main window at headless-window's size, in its saved
   baseline too: [:config :window] is a saved preference, so the show would
   otherwise be unsaved."
  [state]
  (let [fit #(update-in % [:config :window] merge headless-window)]
    (-> state fit (history/backfill-baseline fit))))

(defn- no-real-carabiner
  "bc/connect while a UI test runs, unless it stands Carabiner in
   (input.fixtures/with-carabiner): refused, loudly. A real one would reach
   the Carabiner daemon, or start beat-carabiner's embedded one, from a
   click on a Connect or Link button."
  []
  (log/error "A UI test asked for a real Carabiner connection: refused (stand one in with input.fixtures/with-carabiner)")
  false)

(defn- skip-unmounted
  "Report error, what mounting the app threw, as an :error of the test,
   through report, and stop the test before its body runs; return the
   test's var. tests (with-app's) still runs, so fixtures listed after
   with-app still set up and tear down around it, with no app mounted. What
   one of them throws is a second :error, not dropped; when that came
   before the test started, no test is named. test-var names its test to
   report at :begin-test-var, before it runs the test's body: a throw there
   stops it."
  [tests report error]
  (let [skip (Object.)
        [v thrown] (try
                     (binding [t/report (fn [m]
                                          (if (= :begin-test-var (:type m))
                                            (throw (ex-info "skipped: its app didn't mount" {::skip skip :var (:var m)}))
                                            (report m)))]
                       (tests))
                     [nil nil]
                     (catch Throwable e
                       (if (identical? skip (::skip (ex-data e)))
                         [(:var (ex-data e)) nil]
                         [nil e])))]
    (binding [t/*testing-vars* (cond-> t/*testing-vars* v (conj v))]
      (report {:type :error :message "Its app didn't mount, so the test didn't run" :expected nil :actual error})
      (when thrown
        (report {:type :error :message "A fixture after with-app threw, with no app mounted" :expected nil :actual thrown})))
    v))

(defn with-app
  "Each fixture: mounts the app with app/start-test! on the test starter
   (test-support.starter/starter-state, not the default show, so its content
   can change without moving the UI tests; no hardware or network services) and unmounts it after the test. The
   starter state, a test's own (app/start-test!) too, has its main window
   inside the headless screen (headless-window, fitted). No real Carabiner
   connection can be made meanwhile (no-real-carabiner), and the rig file
   and the add-ons folder are temp folders unless the JVM has its own
   (isolation/isolated: the test runner's, or a REPL's -J-D flags).

   What is uncaught on the FX thread or another thread from the mount to
   the unmount is an error of the test, with its screenshot while the app is
   mounted (uncaught-fails-the-test, report-unmount-errors!). What was
   uncaught before the mount is logged instead, and not left for the test's
   first robot action to throw. A mount that throws is an error of the test,
   which then doesn't run, though fixtures listed after with-app still set
   up and tear down around it (skip-unmounted): nothing is thrown out of
   this fixture, which would end the whole run."
  [tests]
  (let [starter starter/starter-state
        report t/report
        tested (atom nil)]
    (isolation/isolated
     #(with-redefs [bc/connect no-real-carabiner
                    app/starter-state (fn [] (fitted (starter)))]
        (log-uncaught! (take-uncaught!) "between tests")
        (try
          (if-let [error (try
                           (app/start-test!)
                           (ui/sync-fx!)
                           nil
                           (catch Throwable e e))]
            (reset! tested (skip-unmounted tests report error))
            (binding [t/report (uncaught-fails-the-test (screenshot-on-failure report (atom false)) tested)]
              (tests)))
          (finally
            (app/stop!)
            (report-unmount-errors! report @tested)))))))

(defn with-clock
  "Call (f at-ms) while a thread ticks the show clock every 16 ms, as the
   real clock does: at show time t0 + @at-ms (the test moves it), or, without
   t0, at the wall clock's time, so the clock's status (the beat, the cue
   warnings) keeps coming. app/start-test! runs no clock. A cell draws only
   a tick newer than STALE_MS, and an engine sends only one (else an empty
   frame, which is then what its card's thumbnail shows), so the clock has
   to keep ticking while a test reads them: on a loaded machine one read can
   take longer than that (the macOS CI runner)."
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
