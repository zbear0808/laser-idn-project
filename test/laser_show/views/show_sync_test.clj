(ns laser-show.views.show-sync-test
  "The pure parts of views/components/show_sync.clj: the alignment text and
   the events the segments and the nudges send."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.show-sync :as show-sync]))

(deftest anchor-text-test
  (is (= "0:00.000" (show-sync/anchor-text nil)))
  (is (= "0:00.120" (show-sync/anchor-text 120)))
  (is (= "1:01.235" (show-sync/anchor-text 61234.5)) "to the nearest ms")
  (is (= "63:00.000" (show-sync/anchor-text 3780000.0)) "minutes past the hour"))

(deftest track-text-test
  (is (= "Strobe — deadmau5" (show-sync/track-text {:title "Strobe" :artist "deadmau5"})))
  (is (= "Strobe" (show-sync/track-text {:title "Strobe" :artist " "})))
  (is (= "deadmau5" (show-sync/track-text {:artist "deadmau5"})))
  (is (= "Untitled track" (show-sync/track-text {:isrc "X"}))))

(deftest nudge-events-test
  (is (= 468.75 (show-sync/beat-ms 128.0)))
  (is (nil? (show-sync/beat-ms nil)))
  (is (nil? (show-sync/beat-ms 0)))
  (is (nil? (show-sync/beat-ms ##Inf)) "review 04 A3: a locked bpm of ##Inf is no lock")
  (is (nil? (show-sync/beat-ms ##NaN)))
  (is (= {:event/type :timeline/apply-op :show-id :s :op {:op :nudge-alignment :ms -10.0}}
         (show-sync/nudge-event :s -10.0)))
  (is (= {:event/type :shows/set-sync :show-ids #{:s} :sync :djlink} (show-sync/set-sync-event :s :djlink))))

(deftest each-nudge-button-moves-its-own-way-test
  (let [buttons (show-sync/nudge-buttons {:id-prefix "n" :show-id :s :bpm 120.0})]
    (is (= [-500.0 -10.0 10.0 500.0]
           (map #(get-in (desc/by-id buttons (str "n-" %)) [:on-action :op :ms]) ["beat-back" "ms-back" "ms-fwd" "beat-fwd"])))))
