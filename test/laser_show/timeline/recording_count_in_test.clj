(ns laser-show.timeline.recording-count-in-test
  "Whether a recording session counts in (recording/counting-in?), the
   rule the ●, the Perform tab's ● REC and the editor's readout share: the
   show clock's tick decides once it names the session, the session's
   count-in beat until then."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.recording :as recording]))

(def ^:private ci-sid #uuid "00000000-0000-4000-8000-0000000000c1")

(def ^:private ci-other #uuid "00000000-0000-4000-8000-0000000000c2")

(defn- ci-tick [session state] {:recording {:session session :state state :count-in-at 68.0}})

(deftest counting-in-test
  (testing "no tick names the session: its count-in beat decides (Record just pressed, or no clock)"
    (is (true? (recording/counting-in? nil ci-sid 68.0)) "no tick at all")
    (is (true? (recording/counting-in? {} ci-sid 68.0)) "a tick with no recording")
    (is (true? (recording/counting-in? (ci-tick ci-other :recording) ci-sid 68.0)) "another session's tick")
    (is (false? (recording/counting-in? (ci-tick ci-other :count-in) ci-sid nil))
        "another session's count-in, this one with no count-in beat")
    (is (false? (recording/counting-in? nil ci-sid nil)) "no count-in beat: Record from a playing show"))
  (testing "the tick names the session: its :state decides, whatever the beat"
    (is (true? (recording/counting-in? (ci-tick ci-sid :count-in) ci-sid 68.0)))
    (is (false? (recording/counting-in? (ci-tick ci-sid :waiting) ci-sid 68.0)) "waiting for the show to reach where it records")
    (is (false? (recording/counting-in? (ci-tick ci-sid :recording) ci-sid 68.0)) "recording, though the session keeps its count-in beat"))
  (testing "no session: a tick that names none isn't its"
    (is (false? (recording/counting-in? (ci-tick nil :count-in) nil nil)))))
