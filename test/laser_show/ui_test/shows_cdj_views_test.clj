(ns laser-show.ui-test.shows-cdj-views-test
  "Shows that follow the CDJs in the views: the inspector's CDJ follow
   and Alignment row, and the now-playing bar's nudges; decks are written as
   :djlink/decks stores them, no clock runs."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control TableView]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private cdj-id #uuid "00000000-0000-0000-0000-0000000007a3")
(def ^:private bare-id #uuid "00000000-0000-0000-0000-0000000007a4")

(def ^:private strobe-track
  {:title "Strobe (Original Mix)" :artist "deadmau5" :duration-ms 637000})

(defn- a-show
  [title & {:as more}]
  (let [track (random-uuid)]
    (merge {:name title
            :editor-type :timeline
            :timeline/tempo-bpm 120.0
            :tracks [{:id track :type :track :name "Track 1" :collapsed? false}]
            :items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []
                     :track-id track :timeline/start 0.0 :timeline/duration 64.0}]}
           more)))

(def ^:private library
  {cdj-id (a-show "Strobe" :timeline/chase :djlink :show/track strobe-track :show/anchor-ms 1000.0)
   bare-id (a-show "No track" :timeline/chase :djlink)})

(defn- st [] (state/get-raw-state))

(defn- anchor [id] (get-in (st) [:chains :shows id :show/anchor-ms]))

(defn- chase-of [id] (get-in (st) [:chains :shows id :timeline/chase]))

(defn- table ^TableView [] (ui/query "#shows-table"))

(defn- item-ids [] (ui/on-fx-thread #(mapv :id (.getItems (table)))))

(defn- open-shows! [robot lib]
  (events/write-state! assoc-in [:chains :shows] lib)
  (ui/click! robot "#shows-tab")
  (ui/wait-for! #(= :shows (get-in (st) [:ui :active-tab])))
  (ui/wait-for! #(= (count lib) (count (item-ids)))))

(defn- drive!
  [player show-id]
  (events/write-state! update-in [:backend :djlink] merge
                       {:state :online
                        :decks {player {:player player :loaded? true :track strobe-track :show-id show-id
                                        :playing? true :master? true :on-air? true
                                        :caps {:precise? true :metadata? true :beats? true}}}
                        :driving player}))

(defn- click-in-inspector! [robot selector]
  (ui/scroll-into-view! selector)
  (ui/click! robot selector))

(deftest inspector-alignment-nudges
  (let [robot (ui/robot)]
    (show-editor/open-show! cdj-id (get library cdj-id))
    (ui/assert-visible! "#timeline-inspector")
    (testing "the anchor and the track"
      (ui/assert-text! "#timeline-alignment-anchor" "Beat 0 at 0:01.000")
      (ui/assert-text! "#timeline-alignment-track" "Strobe (Original Mix) — deadmau5")
      (is (not (ui/visible? "#timeline-alignment-hint")))
      (is (ui/selected? "#timeline-chase-djlink"))
      (is (not (ui/selected? "#timeline-chase-off"))))
    (testing "a nudge moves beat 0, one undo step (120 BPM: a beat is 500 ms)"
      (let [before (count (get-in (st) [:history :undo-stack]))]
        (click-in-inspector! robot "#timeline-nudge-beat-back")
        (ui/wait-for! #(== 500.0 (anchor cdj-id)))
        (ui/assert-text! "#timeline-alignment-anchor" "Beat 0 at 0:00.500")
        (is (= (inc before) (count (get-in (st) [:history :undo-stack]))))))
    (testing "Off, then CDJ again, from the Follow segments"
      (click-in-inspector! robot "#timeline-chase-off")
      (ui/wait-for! #(nil? (chase-of cdj-id)))
      (click-in-inspector! robot "#timeline-chase-djlink")
      (ui/wait-for! #(= :djlink (chase-of cdj-id)))
      (ui/wait-for! #(and (ui/selected? "#timeline-chase-djlink") (not (ui/selected? "#timeline-chase-off")))))))

(deftest inspector-alignment-without-track-or-tempo
  (let [robot (ui/robot)]
    (show-editor/open-show! bare-id (dissoc (get library bare-id) :timeline/tempo-bpm :timeline/chase))
    (ui/assert-text! "#timeline-alignment-anchor" "Beat 0 at 0:00.000")
    (ui/assert-text! "#timeline-alignment-track" "No track")
    (ui/assert-visible! "#timeline-alignment-hint")
    (is (= "Import from rekordbox (File menu) to bind one" (ui/node-text "#timeline-alignment-hint")))
    (testing "no tempo: the beat nudges are disabled and say why; the ms ones work"
      (ui/assert-disabled! "#timeline-nudge-beat-back")
      (ui/assert-disabled! "#timeline-nudge-beat-fwd")
      (ui/assert-visible! "#timeline-nudge-beat-hint")
      (click-in-inspector! robot "#timeline-nudge-ms-fwd")
      (ui/wait-for! #(== 10.0 (anchor bare-id))))
    (testing "CDJ refused (no track, no tempo): Off selected again"
      (click-in-inspector! robot "#timeline-chase-djlink")
      (Thread/sleep 400)
      (ui/wait-for! #(not (ui/selected? "#timeline-chase-djlink")))
      (is (ui/selected? "#timeline-chase-off"))
      (is (nil? (chase-of bare-id))))))

(defn- open-now-playing! [robot]
  (open-shows! robot library)
  (ui/assert-visible! "#now-playing"))

(deftest nudge-buttons-move-alignment
  (let [robot (ui/robot)]
    (open-now-playing! robot)
    (drive! 1 cdj-id)
    (ui/assert-text! "#now-playing-cdj-chip" "CDJ 1")
    (ui/click! robot "#now-playing-nudge-beat-fwd")
    (ui/wait-for! #(== 1500.0 (anchor cdj-id)))
    (is (= "Nudge Alignment" (:description (peek (get-in (st) [:history :undo-stack])))))
    (testing "Undo takes it back"
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(== 1000.0 (anchor cdj-id))))))
