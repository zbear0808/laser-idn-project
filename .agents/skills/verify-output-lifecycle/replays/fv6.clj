(ns replays.fv6
  "FV6 (NoCallAfterReopen, P2d): :status after a {:reopen? true} throw, before
   drop-session! (F1's C-8 half), from the loop's :ready? or its :send-frame!.
   The throw now takes :session at once, so this ordering shows nothing; a
   :status that read the session before the throw still can (accepted)."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn- status-before-drop [title opts arm-label]
  (println title)
  (let [h-drop (r/hold)
        armed (atom false)
        reopen (fn [_] (when (compare-and-set! armed true false) {:reopen? true}))
        rec (rd/recording-driver (merge {:status (fn [_] {:level :ok})} (opts reopen)))
        e (r/engine rec (constantly r/lit-frame) 5)
        drop-session! @#'se/drop-session!
        t0 (System/nanoTime)]
    (with-redefs-fn {#'se/drop-session! (fn [& args] (r/hold! h-drop) (apply drop-session! args))}
      (fn []
        (se/start! e)
        (r/streaming! rec 2)
        (r/log t0 "1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning")
        (reset! armed true)
        (r/entered! h-drop)
        (r/log t0 arm-label)
        (let [status (r/named-thread "output-status" #(se/poll-driver-status! e))]
          (.join status 2000)
          (r/log t0 "StatusReadsSession, StatusSeesRunning, StatusCall")
          (r/release! h-drop)
          (r/pause! 100)
          (se/stop-all! [e])
          (r/report t0 rec e))))))

(defn replay []
  (status-before-drop "\n== FV6, NoCallAfterReopen (9 steps): a device-paced :ready? throws {:reopen? true}, then :status before drop-session!"
                      (fn [reopen] {:ready (constantly true) :fail-ready? reopen})
                      "5-6. LoopReady, LoopReadyThrows {:reopen? true}: the loop ended; held before drop-session!"))

(defn replay-send []
  (status-before-drop "\n== FV6 by :send-frame! (10 steps): a send throws {:reopen? true}, then :status before drop-session!"
                      (fn [reopen] {:fail-send? reopen})
                      "5-7. SendSeesRunning, SendLit, SendThrowsReopen: the loop ended; held before drop-session!"))
