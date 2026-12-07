(ns laser-show.test-support.strict-events
  "Strict events (events/core.clj strict-events?): while the JVM property
   laser-show.strict-events is true, a handler's or an effect's throw goes
   on to whoever runs the event, after its log, instead of the status bar's
   notice the app shows. The test runner turns it on before it loads a test
   (test-runner/-main): a test that runs the event itself (event-handler,
   ordered-pipeline, dispatch! without an app) gets the throw; with an app
   mounted it reaches the agent's error handler, which logs it. A test of
   the notice itself turns it off for its body (with-strict-events).")

(def property
  "The JVM property strict events read."
  "laser-show.strict-events")

(defn with-strict-events
  "(f) with strict events on? (the JVM property laser-show.strict-events),
   then the property as it was."
  [on? f]
  (let [old (System/getProperty property)]
    (System/setProperty property (str (boolean on?)))
    (try
      (f)
      (finally
        (if old
          (System/setProperty property old)
          (System/clearProperty property))))))
