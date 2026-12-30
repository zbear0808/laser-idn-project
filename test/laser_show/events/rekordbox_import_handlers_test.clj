(ns laser-show.events.rekordbox-import-handlers-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [cljfx.api :as fx]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.rekordbox-import :as rekordbox-import-handlers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.rekordbox.read :as rekordbox-read]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.subs.rekordbox :as rekordbox-subs]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]
            [laser-show.test-support.pipeline :as pipeline]))

(def xml-path "test-resources/rekordbox/collection.xml")

(def library (delay (rekordbox-read/read-source {:kind :xml :path xml-path})))

(defn- playlist-id
  [title]
  (let [walk (fn walk [ps] (some #(if (= title (:name %)) (:id %) (walk (:children %))) ps))]
    (walk (:playlists @library))))

(def u #uuid "00000000-0000-0000-0000-0000000000a1")

(def strobe-show
  "A show matched to the fixture's Strobe by name and length."
  {:name "Strobe" :editor-type :timeline :items [] :tracks []
   :timeline/length 1300.0
   :show/track {:title "Strobe" :artist "deadmau5" :duration-ms 637000}})

(defn- base []
  (assoc-in (domains/build-initial-state) [:chains :shows] {}))

(defn- handle [state event]
  (handlers/handle-event (assoc event :state state)))

(defn- step
  [state event]
  (or (:state (handle state event)) state))

(def pipeline events/handle-event-pipeline)

(defn- dialog [state] (get-in state rekordbox-import-handlers/dialog-path))

(defn- opened-on-xml
  [state title]
  (let [s (step state {:event/type :rekordbox-import/open})
        r (handle s {:event/type :rekordbox-import/source-chosen :kind :xml :file-path xml-path})
        id (get-in r [:rekordbox/read :request-id])
        s (step (:state r) {:event/type :rekordbox-import/read-result :request-id id :library @library})]
    (step s {:event/type :rekordbox-import/select-playlist :playlist-id (playlist-id title)})))

(deftest default-is-closed-test
  (is (false? (:open? rekordbox-import-handlers/closed))))

(deftest choose-gives-the-chooser-test
  (let [s (step (base) {:event/type :rekordbox-import/open})]
    (is (= :directory (get-in (handle s {:event/type :rekordbox-import/choose-usb}) [:fx/show-file-chooser :mode])))
    (let [fc (:fx/show-file-chooser (handle s {:event/type :rekordbox-import/choose-xml}))]
      (is (= :open (:mode fc)))
      (is (= [{:description "rekordbox XML" :extensions ["*.xml"]}] (:extension-filters fc)))
      (is (= {:event/type :rekordbox-import/source-chosen :kind :xml} (:on-result fc))))
    (testing "the answer reads it, under a new request id"
      (let [r (handle s {:event/type :rekordbox-import/source-chosen :kind :usb :file-path "/Volumes/DJ"})]
        (is (= {:kind :usb :path "/Volumes/DJ"} (get-in r [:rekordbox/read :source])))
        (is (uuid? (get-in r [:rekordbox/read :request-id])))
        (is (= (get-in r [:rekordbox/read :request-id]) (:request-id (dialog (:state r)))))
        (is (true? (:reading? (dialog (:state r)))))))
    (testing "cancelled: nothing"
      (is (= {:state s} (handle s {:event/type :rekordbox-import/source-chosen :kind :usb :file-path nil}))))))

(deftest stale-read-result-ignored-test
  (let [s (step (base) {:event/type :rekordbox-import/open})
        first-read (handle s {:event/type :rekordbox-import/source-chosen :kind :xml :file-path "a.xml"})
        old-id (get-in first-read [:rekordbox/read :request-id])
        second-read (handle (:state first-read) {:event/type :rekordbox-import/source-chosen :kind :xml :file-path xml-path})
        new-id (get-in second-read [:rekordbox/read :request-id])
        s2 (:state second-read)]
    (is (not= old-id new-id))
    (testing "the earlier read's result changes nothing"
      (is (= s2 (step s2 {:event/type :rekordbox-import/read-result :request-id old-id :error "Gone."})))
      (is (= s2 (step s2 {:event/type :rekordbox-import/read-result :request-id old-id :library {:tracks {}}}))))
    (testing "the current one is taken"
      (let [s3 (step s2 {:event/type :rekordbox-import/read-result :request-id new-id :library @library})]
        (is (= @library (:library (dialog s3))))
        (is (false? (:reading? (dialog s3))))
        (testing "and only once"
          (is (= s3 (step s3 {:event/type :rekordbox-import/read-result :request-id new-id :error "Late."}))))))
    (testing "after Cancel, nothing"
      (let [closed (step s2 {:event/type :rekordbox-import/close})]
        (is (= closed (step closed {:event/type :rekordbox-import/read-result :request-id new-id :library @library})))))
    (testing "an error is the dialog's line"
      (let [s3 (step s2 {:event/type :rekordbox-import/read-result :request-id new-id :error "There is no rekordbox library on /x."})]
        (is (= "There is no rekordbox library on /x." (:error (dialog s3))))))))

(deftest select-playlist-test
  (let [s (opened-on-xml (assoc-in (base) [:chains :shows] {u strobe-show}) "Friday")
        rows (:rows (dialog s))]
    (is (= ["Strobe (Original Mix)" "Innerbloom (What So Not Remix)" "Brightest Lights (feat. POLIÇA)"]
           (mapv (comp :title :track) rows)))
    (is (= [{:show-id u} :new :new] (mapv :choice rows)))
    (testing "on a stick, the playlist's analysis is read first"
      (let [usb (assoc-in s (into rekordbox-import-handlers/dialog-path [:source]) {:kind :usb :path "/Volumes/DJ"})
            r (handle usb {:event/type :rekordbox-import/select-playlist :playlist-id (playlist-id "Saturday")})]
        (is (= (playlist-id "Saturday") (get-in r [:rekordbox/read :playlist-id])))
        (is (= @library (get-in r [:rekordbox/read :library])) "the library already read, not read again")
        (is (= [] (:rows (dialog (:state r)))))
        (let [id (get-in r [:rekordbox/read :request-id])
              s2 (step (:state r) {:event/type :rekordbox-import/read-result :request-id id
                                   :playlist-id (playlist-id "Saturday") :library @library})]
          (is (= 2 (count (:rows (dialog s2))))))))
    (testing "a folder gives no rows"
      (is (= s (step s {:event/type :rekordbox-import/select-playlist :playlist-id (playlist-id "Gigs")}))))))

(deftest set-row-test
  (let [s (opened-on-xml (assoc-in (base) [:chains :shows] {u strobe-show}) "Friday")]
    (is (= :skip (get-in (dialog (step s {:event/type :rekordbox-import/set-row :index 0 :choice :skip})) [:rows 0 :choice])))
    (is (= :skip (get-in (dialog (step s {:event/type :rekordbox-import/set-row :index 0 :fx/event {:choice :skip}}))
                         [:rows 0 :choice]))
        "a combo item's :choice")
    (testing "a show another row has is refused, with a notice"
      (let [r (handle s {:event/type :rekordbox-import/set-row :index 1 :choice {:show-id u}})]
        (is (= :new (get-in (dialog (:state r)) [:rows 1 :choice])))
        (is (str/starts-with? (get-in r [:state :ui :notice :text]) "Track 1 already has 'Strobe'"))))
    (testing "a show not in the library is refused"
      (is (= s (step s {:event/type :rekordbox-import/set-row :index 1 :choice {:show-id (random-uuid)}}))))))

(deftest apply-is-one-undo-step-test
  (let [s0 (opened-on-xml (assoc-in (base) [:chains :shows] {u strobe-show}) "Friday")
        effects (pipeline {:event/type :rekordbox-import/apply :state s0})
        s1 (:state effects)
        library (get-in s1 [:chains :shows])
        created (dissoc library u)]
    (is (= 3 (count library)))
    (is (every? uuid? (keys library)))
    (is (= #{"Innerbloom (What So Not Remix)" "Brightest Lights (feat. POLIÇA)"} (set (map :name (vals created)))))
    (testing "new shows carry the Shows table's fields"
      (let [row (some #(when (= "Brightest Lights (feat. POLIÇA)" (:title %)) %) (shows/rows library))]
        (is (= ["Lane 8" "Brightest Lights" "Am" "Melodic House" 122.0]
               ((juxt :artist :album :key :genre :bpm) row)))))
    (testing "the matched show keeps its name, gets the track"
      (is (= "Strobe" (get-in library [u :name])))
      (is (= 128.0 (get-in library [u :timeline/tempo-bpm])))
      (is (= 120.0 (get-in library [u :show/anchor-ms]))))
    (testing "hour per track (the default): each show's TC start is its hour plus beat 0"
      (is (< (Math/abs (- 3600.12 (get-in library [u :timeline/tc-start]))) 1e-9))
      (is (= :mtc (get-in library [u :timeline/chase])))
      (is (= [] (shows/invariant-violations library))))
    (is (= 1 (pipeline/undo-depth s1)))
    (is (= "Import Set List" (history/undo-label (:history s1))))
    (is (true? (get-in s1 [:project :dirty?])))
    (is (= "Matched 1, created 2, skipped 0." (get-in s1 [:ui :notice :text])))
    (is (= :shows (get-in s1 [:ui :active-tab])))
    (is (= (set (keys library)) (get-in s1 [:ui :shows :selected])))
    (is (false? (:open? (dialog s1))) "the dialog closes")
    (is (nil? (:library (dialog s1))))
    (testing "one undo removes it all"
      (let [undone (pipeline/run-event s1 {:event/type :edit/undo})]
        (is (= {u strobe-show} (get-in undone [:chains :shows])))))
    (testing "no rows: nothing"
      (let [s (step (base) {:event/type :rekordbox-import/open})]
        (is (= s (:state (handle s {:event/type :rekordbox-import/apply}))))))))

(deftest apply-blocked-by-show-lock-test
  (is (contains? show-lock/blocked-events :rekordbox-import/apply))
  (let [s0 (assoc-in (opened-on-xml (base) "Friday") [:ui :show-lock?] true)
        s1 (pipeline/run-event s0 {:event/type :rekordbox-import/apply})]
    (is (= {} (get-in s1 [:chains :shows])))
    (is (= 0 (pipeline/undo-depth s1)))
    (is (true? (:open? (dialog s1))) "the dialog stays, to apply once unlocked")
    (is (= "Show lock is on: Import Set List refused. Unlock it on the Perform tab"
           (get-in s1 [:ui :notice :text])))
    (testing "the rest of the dialog works while locked"
      (is (= :skip (get-in (dialog (pipeline/run-event s0 {:event/type :rekordbox-import/set-row :index 0 :choice :skip}))
                           [:rows 0 :choice]))))))

(def ^:private long-show
  {:name "Long Set" :editor-type :timeline :items [] :tracks []
   :timeline/tempo-bpm 120.0 :timeline/length (* 2.0 3900) :timeline/chase :mtc :timeline/tc-start 7200.0})

(deftest apply-refuses-overlap-test
  (let [w #uuid "00000000-0000-0000-0000-0000000000a9"
        s0 (opened-on-xml (assoc-in (base) [:chains :shows] {w long-show}) "Friday")
        s1 (pipeline/run-event s0 {:event/type :rekordbox-import/apply})
        library (get-in s1 [:chains :shows])
        by-name (into {} (map (fn [[id s]] [(:name s) [id s]])) library)
        [_ innerbloom] (by-name "Innerbloom (What So Not Remix)")]
    (testing "track 2's hour is inside Long Set: refused, and named in the notice"
      (is (nil? (:timeline/chase innerbloom)))
      (is (nil? (:timeline/tc-start innerbloom)))
      (is (str/includes? (get-in s1 [:ui :notice :text])
                         "No timecode for track 2 'Innerbloom (What So Not Remix)' (Overlaps 'Long Set' (02:00:00:00–03:05:00:00))"))
      (is (= :warning (get-in s1 [:ui :notice :level]))))
    (is (= :mtc (get-in (by-name "Strobe (Original Mix)") [1 :timeline/chase])) "the others get theirs")
    (is (= long-show (get library w)) "the show outside the import keeps its place")
    (is (= [] (shows/invariant-violations library)) "no two timecode shows overlap after the import"))
  (testing "Long Set is track 1 of the import: the dialog and the offset list give the starts Apply writes"
    (let [w #uuid "00000000-0000-0000-0000-0000000000a9"
          s0 (-> (opened-on-xml (assoc-in (base) [:chains :shows] {w long-show}) "Friday")
                 (step {:event/type :rekordbox-import/set-row :index 0 :choice {:show-id w}}))
          shown (mapv (comp :text :sync) (fx/sub-ctx (fx/create-context s0) rekordbox-subs/rekordbox-import-rows))
          copied (:clipboard/write (handle s0 {:event/type :rekordbox-import/copy-offset-list}))
          s1 (pipeline/run-event s0 {:event/type :rekordbox-import/apply})
          library (get-in s1 [:chains :shows])
          written (into {} (map (juxt :name #(some-> (:timeline/tc-start %) (tc/seconds->tc 30) tc/format-tc))) (vals library))]
      (is (= ["01:00:00:00" "Overlaps track 1 (01:00:00:00–02:05:00:00)" "03:00:01:01"] shown))
      (is (= ["01:00:00:00" "03:00:01:01"] (mapv #(first (str/split % #" ")) (str/split-lines copied))))
      (is (= {"Long Set" "01:00:00:00"
              "Innerbloom (What So Not Remix)" nil
              "Brightest Lights (feat. POLIÇA)" "03:00:01:01"}
             written))
      (is (str/includes? (get-in s1 [:ui :notice :text])
                         "No timecode for track 2 'Innerbloom (What So Not Remix)' (Overlaps track 1 (01:00:00:00–02:05:00:00))."))
      (is (= [] (shows/invariant-violations library))))))

(deftest djlink-sync-requires-track-and-bpm-test
  (let [s0 (-> (opened-on-xml (base) "Warm up")
               (step {:event/type :rekordbox-import/set-timecode :scheme :djlink}))
        rows (:rows (dialog s0))]
    (is (= ["Intro Tool"] (mapv (comp :title :track) rows)) "the fixture's track with no BPM")
    (let [s1 (pipeline/run-event s0 {:event/type :rekordbox-import/apply})
          [show] (vals (get-in s1 [:chains :shows]))]
      (is (nil? (:timeline/chase show)) "no BPM: it can't follow the CDJs")
      (is (some? (:show/track show)))
      (is (= "Matched 0, created 1, skipped 0. Not following the CDJs for track 1 'Intro Tool' (Needs a BPM)."
             (get-in s1 [:ui :notice :text])))))
  (testing "with a BPM and a track, it follows"
    (let [s1 (-> (opened-on-xml (base) "Saturday")
                 (step {:event/type :rekordbox-import/set-timecode :scheme :djlink})
                 (pipeline/run-event {:event/type :rekordbox-import/apply}))
          library (vals (get-in s1 [:chains :shows]))]
      (is (= [:djlink :djlink] (mapv :timeline/chase library)))
      (is (every? :show/track library))
      (is (not-any? :timeline/tc-start library) "no timecode written")
      (is (= "Matched 0, created 2, skipped 0." (get-in s1 [:ui :notice :text]))))))

(deftest set-timecode-test
  (let [s (step (base) {:event/type :rekordbox-import/open})]
    (is (= {:scheme :back-to-back :gap-s 5 :fps 25}
           (:timecode (dialog (step s {:event/type :rekordbox-import/set-timecode :scheme :back-to-back :gap-s 5 :fps 25})))))
    (is (= 29.97 (get-in (dialog (step s {:event/type :rekordbox-import/set-timecode :key :fps :fx/event 29.97}))
                         [:timecode :fps])))
    (is (= (:timecode rekordbox-import-handlers/closed)
           (:timecode (dialog (step s {:event/type :rekordbox-import/set-timecode :scheme :wat :fps 31 :gap-s -1}))))
        "nothing invalid is taken")
    (testing "the choice stays for the next import"
      (let [s2 (-> s
                   (step {:event/type :rekordbox-import/set-timecode :scheme :none})
                   (step {:event/type :rekordbox-import/close})
                   (step {:event/type :rekordbox-import/open}))]
        (is (= :none (get-in (dialog s2) [:timecode :scheme])))))))

(deftest copy-offset-list-test
  (let [s (opened-on-xml (base) "Friday")
        r (handle s {:event/type :rekordbox-import/copy-offset-list})]
    (is (= (str "01:00:00:03  Strobe (Original Mix) — deadmau5\n"
                "02:00:00:06  Innerbloom (What So Not Remix) — RÜFÜS DU SOL\n"
                "03:00:01:01  Brightest Lights (feat. POLIÇA) — Lane 8")
           (:clipboard/write r)))
    (is (= "Offset list copied: 3 tracks." (get-in r [:state :ui :notice :text])))
    (testing "the copy matches the TC starts apply writes"
      (let [library (get-in (pipeline/run-event s {:event/type :rekordbox-import/apply}) [:chains :shows])
            starts (sort (map :timeline/tc-start (vals library)))]
        (is (= (str/split-lines (:clipboard/write r))
               (mapv (fn [start {:keys [name] {:keys [artist]} :show/info}]
                       (str (tc/format-tc (tc/seconds->tc start 30))
                            "  " name " — " artist))
                     starts
                     (sort-by :timeline/tc-start (vals library)))))))))

(deftest new-shows-are-normalized-test
  (let [library (get-in (pipeline/run-event (opened-on-xml (base) "Friday") {:event/type :rekordbox-import/apply}) [:chains :shows])]
    (doseq [show (vals library)]
      (is (identical? show (model/normalize-timeline-cue show)))
      (is (not (contains? show :id))))))

(deftest every-timecode-problem-has-words-test
  (doseq [reason [:no-bpm :bad-start :empty]]
    (is (string? (#'rekordbox-import-handlers/problem-text {} {:reason reason})) (str reason)))
  (is (= "Its timecode start can't be read." (#'rekordbox-import-handlers/problem-text {} {:reason :bad-start}))))
