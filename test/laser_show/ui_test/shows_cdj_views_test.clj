(ns laser-show.ui-test.shows-cdj-views-test
  "Shows that follow the CDJs, as the views show them
   (plans/2026-11-25-rekordbox-cdj-sync R5): the Shows table's Sync column
   (Off · TC · CDJ, its ⚠ and the deck that plays a show), the timeline
   inspector's CDJ follow and Alignment row, and the now-playing bar for a
   CDJ show with its nudges. The decks are written to [:backend :djlink] as
   the :djlink/decks handler stores them; no clock runs."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.set-sync :as set-sync]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control ContextMenu Control MenuItem TableView]
           [javafx.stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app set-sync/with-set-sync)

(def ^:private off-id #uuid "00000000-0000-0000-0000-0000000007a1")
(def ^:private tc-id #uuid "00000000-0000-0000-0000-0000000007a2")
(def ^:private cdj-id #uuid "00000000-0000-0000-0000-0000000007a3")
(def ^:private bare-id #uuid "00000000-0000-0000-0000-0000000007a4")

(def ^:private strobe-track
  {:title "Strobe (Original Mix)" :artist "deadmau5" :duration-ms 637000})

(defn- a-show
  "Show title: 120 BPM locked, one 64-beat clip."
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
  {off-id (a-show "Off show")
   tc-id (a-show "TC show" :timeline/chase :mtc)
   cdj-id (a-show "Strobe" :timeline/chase :djlink :show/track strobe-track :show/anchor-ms 1000.0)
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

(defn- seg [kind id] (str "#shows-sync-" kind "-" id))

(defn- tooltip-text [selector]
  (ui/on-fx-thread #(some-> ^Control (ui/query selector) .getTooltip .getText)))

(defn- drive!
  "Deck player plays show-id's track and drives."
  [player show-id]
  (events/write-state! update-in [:backend :djlink] merge
                       {:state :online
                        :decks {player {:player player :loaded? true :track strobe-track :show-id show-id
                                        :playing? true :master? true :on-air? true
                                        :caps {:precise? true :metadata? true :beats? true}}}
                        :driving player}))

(defn- menu-item!
  "Fire the showing context menu's item with text."
  [text]
  (ui/wait-for! #(ui/on-fx-thread (fn [] (some (fn [w] (and (instance? ContextMenu w) (.isShowing ^Window w)))
                                               (Window/getWindows)))))
  (ui/on-fx-thread
   (fn []
     (let [menu (some #(when (and (instance? ContextMenu %) (.isShowing ^Window %)) %) (Window/getWindows))
           item (some #(when (= text (.getText ^MenuItem %)) %) (.getItems ^ContextMenu menu))]
       (.hide ^ContextMenu menu)
       (.fire ^MenuItem item))))
  (ui/sync-fx!))

(defn- recording
  "pipeline, recording each :shows/set-sync event into sent."
  [pipeline sent]
  (fn [event]
    (when (= :shows/set-sync (:event/type event))
      (swap! sent conj (select-keys event [:event/type :show-ids :from-row :sync])))
    (pipeline event)))


;; The Sync column

(deftest sync-column-shows-each-source
  (let [robot (ui/robot)]
    (open-shows! robot library)
    (testing "each show's own segment is selected, and only it"
      (doseq [[id kind] [[off-id "off"] [tc-id "tc"] [cdj-id "cdj"] [bare-id "cdj"]]]
        (ui/wait-for! #(ui/selected? (seg kind id)))
        (is (= #{kind} (set (filter #(ui/selected? (seg % id)) ["off" "tc" "cdj"])))
            (str "the " kind " segment of " id))))
    (testing "a CDJ show without a track: ⚠ Needs a track"
      (ui/wait-for! #(ui/visible? (str "#shows-cdj-problem-" bare-id)))
      (is (= "⚠" (ui/node-text (str "#shows-cdj-problem-" bare-id))))
      (is (str/starts-with? (tooltip-text (str "#shows-cdj-problem-" bare-id)) "Needs a track"))
      (is (empty? (ui/query-all (str "#shows-tc-problem-" bare-id))) "no timecode reason for a CDJ show"))
    (testing "a CDJ show with a track and a BPM has no ⚠"
      (is (empty? (ui/query-all (str "#shows-cdj-problem-" cdj-id))))
      (is (empty? (ui/query-all (str "#shows-tc-problem-" cdj-id)))))
    (testing "while deck 2 plays its track: CDJ 2"
      (is (empty? (ui/query-all (str "#shows-status-" cdj-id))))
      (drive! 2 cdj-id)
      (ui/assert-text! (str "#shows-status-" cdj-id) "CDJ 2")
      (is (ui/has-style-class? (str "#shows-status-" cdj-id) "shows-tc-running")))
    (testing "another deck drives another show: the chip goes"
      (drive! 3 off-id)
      (ui/wait-for! #(empty? (ui/query-all (str "#shows-status-" cdj-id))))
      (is (empty? (ui/query-all (str "#shows-status-" off-id))) "an Off show isn't the CDJs'"))))

(deftest sync-column-dispatches-set-sync
  (let [robot (ui/robot)
        sent (atom [])
        pipeline events/ordered-pipeline
        ready (a-show "Ready" :show/track strobe-track)]
    (open-shows! robot (assoc library off-id ready))
    (with-redefs [events/ordered-pipeline (recording pipeline sent)]
      (testing "CDJ on a show with a track: :shows/set-sync for its row, and it applies"
        (ui/click! robot (seg "cdj" off-id))
        (ui/wait-for! #(some #{{:event/type :shows/set-sync :show-ids #{off-id} :sync :djlink}} @sent))
        (ui/wait-for! #(= :djlink (chase-of off-id)))
        (ui/wait-for! #(and (ui/selected? (seg "cdj" off-id)) (not (ui/selected? (seg "off" off-id))))))
      (testing "CDJ refused (no track): Off selected again"
        (events/write-state! update-in [:chains :shows tc-id] dissoc :timeline/chase)
        (ui/wait-for! #(ui/selected? (seg "off" tc-id)))
        (ui/click! robot (seg "cdj" tc-id))
        (ui/wait-for! #(some #{{:event/type :shows/set-sync :show-ids #{tc-id} :sync :djlink}} @sent))
        (Thread/sleep 400)
        (ui/wait-for! #(not (ui/selected? (seg "cdj" tc-id))))
        (is (ui/selected? (seg "off" tc-id)))
        (is (nil? (chase-of tc-id))))
      (testing "the row menu's Sync: CDJ sends :from-row"
        (ui/right-click-node! robot (ui/query (str "#shows-cell-title-" cdj-id)))
        (menu-item! "Sync: Off")
        (ui/wait-for! #(some #{{:event/type :shows/set-sync :from-row cdj-id :sync nil}} @sent))
        (ui/wait-for! #(nil? (chase-of cdj-id)))
        (ui/right-click-node! robot (ui/query (str "#shows-cell-title-" cdj-id)))
        (menu-item! "Sync: CDJ")
        (ui/wait-for! #(some #{{:event/type :shows/set-sync :from-row cdj-id :sync :djlink}} @sent))
        (ui/wait-for! #(= :djlink (chase-of cdj-id)))
        (ui/wait-for! #(ui/selected? (seg "cdj" cdj-id)))))))


;; The inspector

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
    (testing "each nudge moves beat 0, one undo step each (120 BPM: a beat is 500 ms)"
      (doseq [[button expected text] [["#timeline-nudge-ms-fwd" 1010.0 "Beat 0 at 0:01.010"]
                                      ["#timeline-nudge-beat-back" 510.0 "Beat 0 at 0:00.510"]
                                      ["#timeline-nudge-beat-fwd" 1010.0 "Beat 0 at 0:01.010"]
                                      ["#timeline-nudge-ms-back" 1000.0 "Beat 0 at 0:01.000"]]]
        (let [before (count (get-in (st) [:history :undo-stack]))]
          (click-in-inspector! robot button)
          (ui/wait-for! #(== expected (anchor cdj-id)))
          (ui/assert-text! "#timeline-alignment-anchor" text)
          (is (= (inc before) (count (get-in (st) [:history :undo-stack]))) button))))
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


;; The now-playing bar

(defn- open-now-playing! [robot]
  (open-shows! robot library)
  (ui/assert-visible! "#now-playing"))

(deftest now-playing-shows-cdj-deck
  (let [robot (ui/robot)]
    (open-now-playing! robot)
    (ui/assert-text! "#now-playing-empty" "Nothing playing")
    (drive! 2 cdj-id)
    (ui/assert-text! "#now-playing-cdj-chip" "CDJ 2")
    (ui/assert-text! "#now-playing-title" "Strobe")
    (is (ui/visible? "#now-playing-cdj-chip"))
    (is (not (ui/visible? "#now-playing-tc-chip")))
    (is (not (ui/visible? "#now-playing-toggle")) "the CDJ chip stands in for ⏯")
    (doseq [id ["#now-playing-seek" "#now-playing-prev" "#now-playing-next" "#now-playing-stop"]]
      (is (not (ui/enabled? id)) (str id " is disabled")))
    (is (= "Follows the CDJs" (tooltip-text "#now-playing-prev")))
    (is (= "Follows the CDJs" (tooltip-text "#now-playing-next")))
    (ui/assert-visible! "#now-playing-nudges")
    (ui/assert-enabled! "#now-playing-edit")
    (testing "the deck stops driving: back to nothing"
      (events/write-state! assoc-in [:backend :djlink :driving] nil)
      (ui/assert-text! "#now-playing-empty" "Nothing playing"))
    (testing "a timecode show keeps the TC chip and has no nudges"
      (events/write-state! update :playback assoc
                           :active-cues {(shows/play-key tc-id) {:chasing? true :timeline? true}}
                           :playing? true)
      (ui/assert-text! "#now-playing-title" "TC show")
      (ui/assert-visible! "#now-playing-tc-chip")
      (is (not (ui/visible? "#now-playing-cdj-chip")))
      (is (not (ui/visible? "#now-playing-nudges"))))))

(deftest nudge-buttons-move-alignment
  (let [robot (ui/robot)]
    (open-now-playing! robot)
    (drive! 1 cdj-id)
    (ui/assert-text! "#now-playing-cdj-chip" "CDJ 1")
    (doseq [[button expected] [["#now-playing-nudge-ms-fwd" 1010.0]
                               ["#now-playing-nudge-ms-fwd" 1020.0]
                               ["#now-playing-nudge-beat-back" 520.0]
                               ["#now-playing-nudge-ms-back" 510.0]
                               ["#now-playing-nudge-beat-fwd" 1010.0]]]
      (ui/click! robot button)
      (ui/wait-for! #(== expected (anchor cdj-id)))
      (is (== expected (anchor cdj-id)) button))
    (is (= "Nudge Alignment" (:description (peek (get-in (st) [:history :undo-stack])))))
    (testing "one undo takes the last nudge back"
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(== 510.0 (anchor cdj-id))))))
