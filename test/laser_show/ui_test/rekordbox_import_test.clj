(ns laser-show.ui-test.rekordbox-import-test
  "File → Import from rekordbox…: read the XML fixture (the chooser stubbed by its answer, the read
   real), pick a playlist and a show per track, apply, and the Shows tab
   lists the shows; with one hour per track, MIDI timecode plays them; a
   source that can't be read says why."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.input.mtc :as mtc]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control TableView]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private xml-path "test-resources/rekordbox/collection.xml")

(defn- st [] (state/get-raw-state))

(defn- dialog [] (get-in (st) [:ui :dialogs :rekordbox-import]))

(defn- open-from-menu! []
  (is (some? (ui/fire-menu-item! "#file-menu" {:text "Import from rekordbox…"})) "File has the item")
  (ui/wait-for! #(:open? (dialog)))
  (ui/wait-for! #(some? (ui/query "#rekordbox-import-dialog"))))

(defn- choose!
  [kind path]
  (events/dispatch! {:event/type :rekordbox-import/source-chosen :kind kind :file-path path})
  (events/flush!)
  (ui/wait-for! #(and (some? (:source (dialog))) (not (:reading? (dialog))))))

(defn- playlist-id [title]
  (let [walk (fn walk [ps] (some #(if (= title (:name %)) (:id %) (walk (:children %))) ps))]
    (walk (:playlists (:library (dialog))))))

(defn- pick-playlist! [robot title]
  (let [selector (str "#rekordbox-playlist-" (playlist-id title))]
    (ui/wait-for! #(some? (ui/query selector)))
    (ui/click! robot selector)
    (ui/wait-for! #(seq (:rows (dialog))))))

(defn- show-titles
  []
  (ui/on-fx-thread #(mapv :title (.getItems ^TableView (ui/query "#shows-table")))))

(deftest import-xml-fixture-creates-shows
  (let [robot (ui/robot)]
    (open-from-menu!)
    (is (= "Choose a USB stick (its top folder) or a rekordbox XML export." (ui/node-text "#rekordbox-import-source")))
    (choose! :xml xml-path)
    (ui/wait-for! #(str/ends-with? (ui/node-text "#rekordbox-import-source") "collection.xml"))
    (testing "the playlist tree: folders, then their playlists"
      (ui/assert-visible! (str "#rekordbox-folder-" (playlist-id "Gigs")))
      (ui/assert-visible! (str "#rekordbox-playlist-" (playlist-id "Warm up"))))
    (pick-playlist! robot "Friday")
    (ui/wait-for! #(= "Strobe (Original Mix)" (ui/node-text "#rekordbox-row-0-title")))
    (is (= ["Strobe (Original Mix)" "Innerbloom (What So Not Remix)" "Brightest Lights (feat. POLIÇA)"]
           (mapv #(ui/node-text (str "#rekordbox-row-" % "-title")) (range 3))))
    (is (= "New" (ui/node-text "#rekordbox-row-0-status")) "an empty library: every track is new")
    (is (= "128.00" (ui/node-text "#rekordbox-row-0-bpm")))
    (is (= "10:37" (ui/node-text "#rekordbox-row-0-length")))
    (is (= "01:00:00:03" (ui/node-text "#rekordbox-row-0-sync")) "the preview: hour 1 plus the first downbeat")
    (testing "back to back, with a gap: the preview follows"
      (ui/click! robot "#rekordbox-sync-back-to-back")
      (ui/wait-for! #(= :back-to-back (get-in (dialog) [:timecode :scheme])))
      (ui/select! robot "#rekordbox-sync-gap" "5")
      (ui/wait-for! #(= 5 (get-in (dialog) [:timecode :gap-s])))
      (ui/wait-for! #(= "01:11:00:06" (ui/node-text "#rekordbox-row-1-sync")))
      (ui/click! robot "#rekordbox-sync-hour-per-track")
      (ui/wait-for! #(= "02:00:00:06" (ui/node-text "#rekordbox-row-1-sync")))
      (ui/assert-no-node! "#rekordbox-sync-gap"))
    (testing "a row set to Skip"
      (is (= "New show" (ui/combo-text "#rekordbox-row-1-show")))
      (ui/select! robot "#rekordbox-row-1-show" "Skip")
      (ui/wait-for! #(= :skip (get-in (dialog) [:rows 1 :choice])))
      (ui/wait-for! #(= "0 matched · 2 new · 1 skipped" (ui/node-text "#rekordbox-import-summary")))
      (is (ui/wait-for! #(= "Skip" (ui/combo-text "#rekordbox-row-1-show")))))
    (ui/click! robot "#rekordbox-import-apply")
    (ui/wait-for! #(not (:open? (dialog))))
    (ui/wait-for! #(= :shows (get-in (st) [:ui :active-tab])))
    (ui/wait-for! #(= 2 (count (show-titles))))
    (is (= #{"Strobe (Original Mix)" "Brightest Lights (feat. POLIÇA)"} (set (show-titles))))
    (is (= "Matched 0, created 2, skipped 1." (get-in (st) [:ui :notice :text])))
    (is (= "Import Set List" (history/undo-label (:history (st)))))
    (testing "the table's cells: artist and BPM from rekordbox"
      (let [[id] (keep (fn [[id s]] (when (= "Brightest Lights (feat. POLIÇA)" (:name s)) id)) (get-in (st) [:chains :shows]))]
        (ui/wait-for! #(= "Lane 8" (ui/node-text (str "#shows-cell-artist-" id))))
        (is (= "Lane 8" (ui/node-text (str "#shows-cell-artist-" id))))))
    (testing "importing again matches the shows the first import made"
      (open-from-menu!)
      (choose! :xml xml-path)
      (pick-playlist! robot "Friday")
      (ui/wait-for! #(= "Matched by library ID" (ui/node-text "#rekordbox-row-0-status")))
      (is (= "New" (ui/node-text "#rekordbox-row-1-status")) "the skipped track has no show")
      (testing ": a row's show and its choices change together"
        (is (ui/wait-for! #(= "Strobe (Original Mix)" (ui/combo-text "#rekordbox-row-0-show"))))
        (let [other (some (fn [[id s]] (when (= "Brightest Lights (feat. POLIÇA)" (:name s)) id)) (get-in (st) [:chains :shows]))]
          (events/write-state! update-in [:ui :dialogs :rekordbox-import :rows]
                               #(-> % (assoc-in [2 :choice] :new) (assoc-in [1 :choice] {:show-id other})))
          (is (ui/wait-for! #(= "Brightest Lights (feat. POLIÇA)" (ui/combo-text "#rekordbox-row-1-show"))))))
      (ui/click! robot "#rekordbox-import-cancel")
      (ui/wait-for! #(not (:open? (dialog)))))
    (testing "one undo removes the import"
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(empty? (get-in (st) [:chains :shows])))
      (ui/wait-for! #(empty? (show-titles))))))

(defn- position
  [k]
  (get (show-time/positions @show-time/!runtime) k))

(deftest import-assigns-timecode-and-show-follows-mtc
  (let [robot (ui/robot)
        tick! #(show-clock/tick! (System/nanoTime))]
    (mtc/reset-decoder!)
    (try
      (open-from-menu!)
      (choose! :xml xml-path)
      (pick-playlist! robot "Friday")
      (ui/assert-selected! "#rekordbox-sync-hour-per-track")
      (ui/wait-for! #(= "02:00:00:06" (ui/node-text "#rekordbox-row-1-sync")))
      (ui/assert-enabled! "#rekordbox-copy-offsets")
      (ui/click! robot "#rekordbox-import-apply")
      (ui/wait-for! #(= 3 (count (get-in (st) [:chains :shows]))))
      (let [library (get-in (st) [:chains :shows])
            [id strobe] (first (filter #(= "Strobe (Original Mix)" (:name (val %))) library))
            k (shows/play-key id)]
        (is (< (Math/abs (- 3600.12 (:timeline/tc-start strobe))) 1e-9) "01:00:00:00 plus the 120 ms downbeat")
        (is (= :mtc (:timeline/chase strobe)))
        (is (= [] (shows/invariant-violations library)))
        (testing "timecode at 01:00:00:03 (30 fps) plays Strobe from beat ≈ 0"
          (tick!)
          (doseq [b [0x03 0x10 0x20 0x30 0x40 0x50 0x61 0x76]]
            (mtc/on-quarter-frame! b))
          (tick!)
          (ui/wait-for! #(some? (get-in (st) [:playback :active-cues k])))
          (ui/wait-for! #(some? (position k)))
          (is (< -0.01 (position k) 1.0) (str "beat " (position k)))
          (is (nil? (get-in (st) [:playback :active-cues (shows/play-key (ffirst (dissoc library id)))]))
              "only the show whose hour it is")))
      (finally
        (mtc/reset-decoder!)))))

(deftest unreadable-source-shows-the-reason
  (open-from-menu!)
  (choose! :usb "/no/such/stick")
  (ui/wait-for! #(ui/visible? "#rekordbox-import-error"))
  (is (str/starts-with? (ui/node-text "#rekordbox-import-error") "There is no rekordbox library on /no/such/stick."))
  (ui/assert-disabled! "#rekordbox-import-apply")
  (testing "a source that reads clears it"
    (choose! :xml xml-path)
    (ui/wait-for! #(nil? (ui/query "#rekordbox-import-error")))
    (is (nil? (:error (dialog))))))
