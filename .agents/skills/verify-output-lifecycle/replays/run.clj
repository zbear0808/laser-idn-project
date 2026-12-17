(ns replays.run
  "Runs the named replays of verify-output-lifecycle's findings against the
   real engine and the recording driver, printing each step and the
   recorder's verdict: the command is in the skill's SKILL.md."
  (:require [clojure.string :as str]
            [replays.fv1 :as fv1]
            [replays.fv10 :as fv10]
            [replays.fv11 :as fv11]
            [replays.fv12 :as fv12]
            [replays.fv2 :as fv2]
            [replays.fv3 :as fv3]
            [replays.fv4 :as fv4]
            [replays.fv5 :as fv5]
            [replays.fv6 :as fv6]
            [replays.fv7 :as fv7]
            [replays.fv8 :as fv8]
            [replays.fv9 :as fv9]
            [replays.h1 :as h1]))

(def replays
  (array-map "fv1" fv1/replay
             "fv2" fv2/replay
             "fv3" fv3/replay
             "fv4" fv4/replay
             "fv5" fv5/replay
             "fv6" fv6/replay
             "fv6-send" fv6/replay-send
             "fv7" fv7/replay
             "fv7-late" fv7/replay-late
             "fv8" fv8/replay
             "fv9" fv9/replay
             "fv10" fv10/replay
             "fv11" fv11/replay
             "fv12" fv12/replay
             "h1" h1/replay))

(defn -main [& names]
  (let [unknown (remove replays names)]
    (if (seq unknown)
      (do (println "No replay" (str/join ", " unknown) "- one of:" (str/join " " (keys replays)))
          (shutdown-agents)
          (System/exit 2))
      (do (doseq [n (if (seq names) names (keys replays))]
            ((replays n)))
          (shutdown-agents)
          (System/exit 0)))))
