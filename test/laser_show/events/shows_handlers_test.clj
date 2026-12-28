(ns laser-show.events.shows-handlers-test
  (:require [clojure.edn]
            [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [clojure.walk :as cwalk]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as kf]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.shows :as shows-handlers]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.common.notice :as notice]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.starter :as starter]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.test-support.pipeline :as pipeline]))

(def u #uuid "00000000-0000-0000-0000-0000000000a1")
(def v #uuid "00000000-0000-0000-0000-0000000000a2")
(def t1 #uuid "00000000-0000-0000-0000-0000000000b1")
(def c1 #uuid "00000000-0000-0000-0000-0000000000c1")

(def a-show
  "A normalized show with one clip."
  {:name "One More Time"
   :editor-type :timeline
   :timeline/tempo-bpm 120.0
   :tracks [{:id t1 :type :track :name "Track 1" :collapsed? false}]
   :items [{:id c1 :type :preset :preset-id :circle :enabled? true :effects []
            :track-id t1 :timeline/start 0.0 :timeline/duration 8.0}]})

(def follower (assoc a-show :timeline/chase :mtc))

(defn- base []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (assoc-in [:timing :bpm] 120.0)))

(defn- with-shows [state m]
  (assoc-in state [:chains :shows] m))

(defn- handle [state event]
  (handlers/handle-event (assoc event :state state)))

(def pipeline events/handle-event-pipeline)

(defn- intent [state k] (get-in state [:playback :active-cues k]))

(defn- uuids [x]
  (let [found (volatile! #{})]
    (cwalk/postwalk #(do (when (uuid? %) (vswap! found conj %)) %) x)
    @found))

(deftest create-test
  (let [result (handle (base) {:event/type :shows/create :title "  One More Time "})
        library (get-in result [:state :chains :shows])
        [id show] (first library)]
    (is (= 1 (count library)))
    (is (uuid? id))
    (is (= "One More Time" (:name show)) "the title, trimmed")
    (is (= :timeline (:editor-type show)))
    (is (not (contains? show :id)) "a show's id is only its key")
    (is (not (contains? show :timeline/chase)) "timecode off")
    (is (seq (:tracks show)) "a track to add clips to")
    (is (empty? (:items show)))
    (is (identical? show (model/normalize-timeline-cue show)) "normalized")
    (is (= #{id} (get-in result [:state :ui :shows :selected])) "selected"))
  (testing "no title: Untitled"
    (is (= ["Untitled" "Untitled"]
           (map #(-> (handle (base) %) :state :chains :shows vals first :name)
                [{:event/type :shows/create} {:event/type :shows/create :title " "}]))))
  (testing "through the pipeline: one undo step, New Show, unsaved"
    (let [s0 (history/mark-clean (base))
          s1 (pipeline/run-event s0 {:event/type :shows/create})]
      (is (= 1 (pipeline/undo-depth s1)))
      (is (= "New Show" (history/undo-label (:history s1))))
      (is (true? (get-in s1 [:project :dirty?])))
      (is (= {} (get-in (pipeline/run-event s1 {:event/type :edit/undo}) [:chains :shows]))))))

(deftest open-editor-test
  (let [s (with-shows (base) {u a-show})
        result (handle s {:event/type :shows/open-editor :show-id u})]
    (testing "a normalized show: the document isn't touched"
      (is (identical? (get-in s [:chains :shows]) (get-in result [:state :chains :shows])))
      (is (not (contains? result :history/backfill)))
      (is (not (contains? result :history/description))))
    (testing "the dialog data names the show"
      (is (= {:event/type :ui/open-dialog
              :dialog-id :timeline-cue-editor
              :data {:show-id u :editing-name? false}}
             (:dispatch result)))
      (let [opened (pipeline/run-event s {:event/type :shows/open-editor :show-id u})]
        (is (= {:open? true :show-id u :editing-name? false}
               (select-keys (get-in opened [:ui :dialogs :timeline-cue-editor]) [:open? :show-id :editing-name?])))))
    (testing "a show with clips leaves the browser as it was"
      (is (nil? (get-in result [:state :config :window :panels])))))
  (testing "an empty show opens with the browser"
    (let [s (with-shows (base) {u (shows/new-show {:name "Empty"})})]
      (is (false? (get-in (handle s {:event/type :shows/open-editor :show-id u})
                          [:state :config :window :panels :timeline/browser :hidden?])))))
  (testing "the effect UI goes when it opens on another show, and stays for the same one"
    (let [ui {:items {:ui-modes {[0] :numeric}}}
          s (-> (with-shows (base) {u a-show v a-show})
                (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u :effect-ui ui}))]
      (is (= ui (get-in (pipeline/run-event s {:event/type :shows/open-editor :show-id u})
                        [:ui :dialogs :timeline-cue-editor :effect-ui])))
      (is (nil? (get-in (pipeline/run-event s {:event/type :shows/open-editor :show-id v})
                        [:ui :dialogs :timeline-cue-editor :effect-ui])))))
  (testing "a show that skipped normalization: normalized as a backfill, no undo step, not unsaved"
    (let [raw (update a-show :items (fn [items] (mapv #(dissoc % :track-id) items)))
          s0 (history/mark-clean (with-shows (base) {u raw}))
          result (handle s0 {:event/type :shows/open-editor :show-id u})
          s1 (pipeline/run-event s0 {:event/type :shows/open-editor :show-id u})]
      (is (fn? (:history/backfill result)))
      (is (= t1 (get-in s1 [:chains :shows u :items 0 :track-id])))
      (is (= 0 (pipeline/undo-depth s1)))
      (is (false? (get-in s1 [:project :dirty?])))))
  (testing "a missing show: nothing"
    (let [s (base)]
      (is (= {:state s} (handle s {:event/type :shows/open-editor :show-id u}))))))

(deftest new-from-cue-copies-and-keeps-cell-test
  (let [s0 (history/mark-clean (base))
        cell (get-in s0 (tg/cue-path s0 [0 0]))
        s1 (pipeline/run-event s0 {:event/type :shows/new-from-cue :col 0 :row 0})
        [id show] (first (get-in s1 [:chains :shows]))]
    (is (some? cell) "the starter cue at A1")
    (is (= 1 (count (get-in s1 [:chains :shows]))))
    (testing "the cell is untouched"
      (is (identical? (get-in s0 [:chains :cue-chains]) (get-in s1 [:chains :cue-chains]))))
    (testing "the show is a converted copy"
      (is (= :timeline (:editor-type show)))
      (is (not-any? #(contains? show %) [:id :trigger-mode :timeline/chase]))
      (is (= (count (:items cell)) (count (:items show))))
      (is (every? :track-id (:items show)))
      (is (identical? show (model/normalize-timeline-cue show)))
      (is (empty? (set/intersection (uuids cell) (uuids show))) "new ids throughout"))
    (testing "one undo step, New Show from Cue"
      (is (= 1 (pipeline/undo-depth s1)))
      (is (= "New Show from Cue" (history/undo-label (:history s1))))
      (is (true? (get-in s1 [:project :dirty?])))
      (let [undone (pipeline/run-event s1 {:event/type :edit/undo})]
        (is (= {} (get-in undone [:chains :shows])))
        (is (= cell (get-in undone (tg/cue-path undone [0 0]))))))
    (testing "the Shows tab, the show selected, its editor open"
      (is (= :shows (get-in s1 [:ui :active-tab])))
      (is (= #{id} (get-in s1 [:ui :shows :selected])))
      (is (= [true id] ((juxt :open? :show-id) (get-in s1 [:ui :dialogs :timeline-cue-editor])))))))

(defn- keyframed-cue
  [km]
  {:items [{:id c1 :type :preset :preset-id :circle
            :effects [{:id (random-uuid) :effect-id :scale :enabled? true :params {:x-scale 1.0}
                       :keyframe-modulator (merge kf/default-config
                                                  {:enabled? true
                                                   :keyframes [{:position 0.0 :params {:x-scale 1.0} :interpolation :linear}
                                                               {:position 1.0 :params {:x-scale 3.0} :interpolation :linear}]}
                                                  km)}]}]})

(deftest new-from-cue-converts-keyframes-test
  (let [show-from (fn [km]
                    (let [s0 (tg/with-cue (history/mark-clean (base)) [3 1] (keyframed-cue km))
                          s1 (pipeline/run-event s0 {:event/type :shows/new-from-cue :col 3 :row 1})]
                      {:before s0 :after s1 :fx (get-in (first (vals (get-in s1 [:chains :shows]))) [:items 0 :effects 0])}))]
    (testing "timed keyframes: a curve that fills the 16-beat clip, and no notice"
      (let [{:keys [before after fx]} (show-from {})]
        (is (= 8 (count (get-in fx [:automation :x-scale]))) "four cycles of two points")
        (is (not (contains? fx :keyframe-modulator)))
        (is (nil? (get-in after [:ui :notice])))
        (is (= 1 (pipeline/undo-depth after)))
        (is (some? (get-in after (tg/cue-path after [3 1] :items 0 :effects 0 :keyframe-modulator))) "the cue keeps its keyframes")
        (is (= (get-in before [:chains :cue-chains]) (get-in after [:chains :cue-chains])))))
    (testing "keyframes across the shape stay, and the notice says so"
      (let [{:keys [after fx]} (show-from {:driver :pos-x})]
        (is (= :pos-x (get-in fx [:keyframe-modulator :driver])))
        (is (nil? (:automation fx)))
        (is (= "Some keyframes stayed keyframes: they run across the shape, not over time." (get-in after [:ui :notice :text])))
        (is (true? (get-in after [:ui :dialogs :timeline-cue-editor :open?])) "the editor still opens")))))

(deftest new-from-cue-names-and-targets-test
  (let [s (-> (base)
              (tg/with-cue [3 1] {:items [{:id c1 :type :preset :preset-id :circle}]})
              (assoc-in [:grid :column-targets 3] :auto/left))
        show-of #(-> (handle %1 {:event/type :shows/new-from-cue :col %2 :row %3}) :state :chains :shows vals first)]
    (testing "a cue with no target takes its column's default, so it draws where it did"
      (is (= :auto/left (:target (show-of s 3 1)))))
    (testing "its own target stays"
      (is (= :auto/right (:target (show-of (tg/assoc-cue-in s [3 1] [:target] :auto/right) 3 1)))))
    (testing "a cue with steps keeps them, and takes no target beside them"
      (let [ts {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 1.0}
            show (show-of (tg/assoc-cue-in s [3 1] [:target-steps] ts) 3 1)]
        (is (= ts (:target-steps show)))
        (is (not (contains? show :target)))))
    (testing "no name: Untitled; a name: kept"
      (is (= "Untitled" (:name (show-of s 3 1))))
      (is (= "Bounce" (:name (show-of (tg/assoc-cue-in s [3 1] [:name] "Bounce") 3 1)))))
    (testing "a plain cue loops over its clips, as the conversion makes it"
      (is (= {:enabled? true :start 0.0 :duration 16.0} (:loop (show-of s 3 1)))))))

(defn- grid-state
  [cue]
  (-> (base)
      (assoc-in [:config :cue :trigger-mode] :default)
      (tg/with-cue [0 0] (assoc cue :trigger-mode :toggle))
      (with-shows {u cue})
      (assoc-in [:playback :active-cues] {})
      (assoc-in [:playback :playing?] false)))

(defn- outcome
  [state k]
  {:intent (some-> (intent state k) (update :run #(when (uuid? %) :run)))
   :chase-stopped (get-in state [:playback :chase-stopped k] ::none)
   :playing? (get-in state [:playback :playing?])
   :pulse (get-in state [:playback :pulses :cue])})

(defn- press [state] (:state (handle state {:event/type :grid/trigger-cell :col 0 :row 0})))
(defn- toggle [state] (:state (handle state {:event/type :shows/toggle-run :show-id u})))

(deftest toggle-run-mirrors-a-cell-press-test
  (let [k (shows/play-key u)
        same (fn [what setup cue]
               (testing what
                 (let [s (grid-state cue)
                       grid (setup s (tg/ck 0 0))
                       show (setup s k)]
                   (is (= (outcome (press grid) (tg/ck 0 0)) (outcome (toggle show) k))))))]
    (same "idle: starts at beat 0" (fn [s _] s) a-show)
    (same "playing: stops" (fn [s k] (assoc-in s [:playback :active-cues k] {:run (random-uuid) :timeline? true :start-beat 0.0})) a-show)
    (same "chased: stopped for the episode"
          (fn [s k] (-> (assoc-in s [:playback :active-cues k] {:chasing? true :timeline? true :chase-id [:d :ep 0 nil 1]})
                        (assoc-in [:playback :playing?] true)))
          follower)
    (same "stopped for an episode: follows again"
          (fn [s k] (assoc-in s [:playback :chase-stopped k] [:d :ep 0 nil 1]))
          follower)
    (same "a follower timecode doesn't drive: left alone" (fn [s _] s) follower))
  (testing "the outcomes themselves"
    (let [k (shows/play-key u)
          s (grid-state a-show)
          started (toggle s)
          stopped (toggle started)
          episode [:d k 0 nil 1]
          chased (-> (grid-state follower)
                     (assoc-in [:playback :active-cues k] {:chasing? true :timeline? true :chase-id episode}))
          held (toggle chased)
          again (toggle held)]
      (is (= {:intent {:run :run :timeline? true :start-beat 0.0} :chase-stopped ::none :playing? true :pulse {:id 1}}
             (outcome started k)))
      (is (nil? (intent stopped k)))
      (is (nil? (intent held k)))
      (is (= episode (get-in held [:playback :chase-stopped k])))
      (is (not (contains? (get-in again [:playback :chase-stopped]) k)))
      (is (nil? (intent again k)) "the clock takes it over at its next tick")
      (is (nil? (get-in started [:ui :shows :manual])) "a pad plays its own show: :manual is left alone")
      (is (nil? (intent started (tg/ck 0 0))) "the grid cell isn't touched")))
  (testing "a missing show or none: nothing"
    (let [s (base)]
      (is (= {:state s} (handle s {:event/type :shows/toggle-run :show-id v})))
      (is (= {:state s} (handle s {:event/type :shows/toggle-run}))))))

(defn- play-state []
  (-> (base)
      (with-shows {u a-show v a-show})
      (assoc-in [:playback :active-cues] {})
      (assoc-in [:playback :playing?] false)))

(defn- play [state id] (handle state {:event/type :shows/play :show-id id}))

(deftest play-rules-test
  (let [ku (shows/play-key u)
        kv (shows/play-key v)
        grid-intent {:run (random-uuid)}]
    (testing ":manual nil, grid [0 0] playing: both play, :manual u"
      (let [s (-> (play-state)
                  (assoc-in [:playback :active-cues (tg/ck 0 0)] grid-intent)
                  (assoc-in [:playback :playing?] true))
            s' (:state (play s u))]
        (is (= grid-intent (intent s' (tg/ck 0 0))))
        (is (= {:timeline? true :start-beat 0.0} (dissoc (intent s' ku) :run)))
        (is (= u (get-in s' [:ui :shows :manual])))))
    (testing ":manual u playing: play v stops u, starts v from beat 0, :manual v"
      (let [s (:state (play (play-state) u))
            s' (:state (play s v))]
        (is (nil? (intent s' ku)))
        (is (= {:timeline? true :start-beat 0.0} (dissoc (intent s' kv) :run)))
        (is (= v (get-in s' [:ui :shows :manual])))))
    (testing "the show playing, played again: a new run from beat 0"
      (let [s (:state (play (play-state) u))
            s' (:state (play s u))]
        (is (not= (:run (intent s ku)) (:run (intent s' ku))))
        (is (= 0.0 (:start-beat (intent s' ku))))))
    (testing "v enabled: refused with a notice, nothing else changes"
      (let [s (with-shows (play-state) {u a-show v follower})
            result (play s v)]
        (is (= "Follows timecode. Untick TC to play it by hand." (get-in result [:state :ui :notice :text])))
        (is (some? (:dispatch-later result)))
        (is (= (:playback s) (get-in result [:state :playback])))
        (is (= (get-in s [:ui :shows]) (get-in result [:state :ui :shows])))))
    (testing ":manual driven by timecode now: its chase is left alone"
      (let [marker {:chasing? true :timeline? true :chase-id [:d ku 0 nil 1]}
            s (-> (with-shows (play-state) {u follower v a-show})
                  (assoc-in [:ui :shows :manual] u)
                  (assoc-in [:playback :active-cues ku] marker)
                  (assoc-in [:playback :playing?] true))
            s' (:state (play s v))]
        (is (= marker (intent s' ku)))
        (is (some? (intent s' kv)))))
    (testing "after Stop the show plays alone, and the held cues are let go (dark-means-dark R3)"
      (let [s (-> (play-state)
                  (assoc-in [:playback :active-cues (tg/ck 0 0)] grid-intent)
                  (assoc-in [:playback :playing?] false))
            s' (:state (play s u))]
        (is (true? (get-in s' [:playback :playing?])))
        (is (= #{ku} (set (keys (get-in s' [:playback :active-cues])))))))
    (testing "a missing show: nothing"
      (let [s (play-state)]
        (is (= {:state s} (play s #uuid "00000000-0000-0000-0000-0000000000ff")))))))

(deftest stop-test
  (let [ku (shows/play-key u)]
    (testing "stops the show played by hand; :manual stays"
      (let [s (-> (play-state)
                  (assoc-in [:playback :active-cues (tg/ck 0 0)] {:run (random-uuid)})
                  (assoc-in [:playback :playing?] true)
                  (play u) :state)
            s' (:state (handle s {:event/type :shows/stop}))]
        (is (nil? (intent s' ku)))
        (is (some? (intent s' (tg/ck 0 0))) "grid cues play on")
        (is (= u (get-in s' [:ui :shows :manual])))))
    (testing ":manual driven by timecode: left alone"
      (let [s (-> (with-shows (play-state) {u follower})
                  (assoc-in [:ui :shows :manual] u)
                  (assoc-in [:playback :active-cues ku] {:chasing? true :timeline? true}))]
        (is (= {:state s} (handle s {:event/type :shows/stop})))))
    (testing "nothing played by hand: nothing"
      (let [s (play-state)]
        (is (= {:state s} (handle s {:event/type :shows/stop})))))))

(deftest bare-events-return-state-test
  (doseq [type [:shows/create :shows/open-editor :shows/new-from-cue :shows/toggle-run
                :shows/play :shows/stop]]
    (let [s (base)
          result (shows-handlers/handle {:event/type type :state s})]
      (is (contains? result :state) (str type))
      (is (not= {} result) (str type))
      (is (contains? (handlers/handle-event {:event/type type :state s}) :state)
          (str type " is routed to the shows handler"))))
  (testing "an unknown shows event does nothing"
    (is (= {} (shows-handlers/handle {:event/type :shows/nope :state (base)})))))

(def w #uuid "00000000-0000-0000-0000-0000000000a3")
(def x #uuid "00000000-0000-0000-0000-0000000000a4")

(defn- named [title & {:as more}] (merge a-show {:name title} more))

(defn- table-state
  []
  (with-shows (base) {u (named "One More Time" :show/info {:artist "Daft Punk"})
                      v (named "Strobe" :show/info {:artist "deadmau5"})
                      w (named "Around the World" :show/info {:artist "Daft Punk"} :timeline/chase :mtc)
                      x (named "Genesis" :show/info {:artist "Justice"})}))

(defn- ui-shows [s] (get-in s [:ui :shows]))

(deftest set-sort-maps-cleared-sort-to-ascending-test
  (let [sort-after (fn [before event]
                     (-> (base)
                         (assoc-in [:ui :shows :sort] before)
                         (handle (assoc event :event/type :shows/set-sort))
                         :state :ui :shows :sort))]
    (is (= {:column :artist :dir :asc} (sort-after {:column :title :dir :asc} {:column :artist :dir :asc})))
    (is (= {:column :artist :dir :desc} (sort-after {:column :artist :dir :asc} {:column :artist :dir :desc})))
    (is (= {:column :artist :dir :asc} (sort-after {:column :artist :dir :desc} {:column nil :dir nil}))
        "the third click: JavaFX cleared it, ascending again")
    (is (= {:column :bpm :dir :asc} (sort-after {:column :artist :dir :asc} {:column :bpm :dir :asc})))
    (is (= {:column :bpm :dir :asc} (sort-after {:column :bpm :dir :asc} {:column :status :dir :asc}))
        "▶ isn't sortable: unchanged")
    (is (= {:column :bpm :dir :asc} (sort-after {:column :bpm :dir :asc} {:column :nope :dir :asc})))
    (is (= {:column :duration-s :dir :desc} (sort-after {:column :bpm :dir :asc} {:column :duration-s :dir :desc})))))

(deftest select-replaces-with-gesture-test
  (let [s (assoc-in (table-state) [:ui :shows :selected] #{u v})]
    (is (= #{w} (:selected (ui-shows (:state (handle s {:event/type :shows/select :show-ids [w]}))))))
    (is (= #{} (:selected (ui-shows (:state (handle s {:event/type :shows/select :show-ids []}))))))))

(deftest query-and-scope-test
  (let [s (table-state)]
    (is (= "daft" (:query (ui-shows (:state (handle s {:event/type :shows/set-query :text "daft"}))))))
    (is (= "daft p" (:query (ui-shows (:state (handle s {:event/type :shows/set-query :fx/event "daft p"})))))
        "the field's :on-text-changed sends its text as :fx/event")
    (is (= :bpm (:scope (ui-shows (:state (handle s {:event/type :shows/set-scope :scope :bpm}))))))
    (is (= {:state s} (handle s {:event/type :shows/set-scope :scope :nope})) "not a scope: nothing")))

(deftest from-row-uses-selection-test
  (let [s (assoc-in (table-state) [:ui :shows :selected] #{u v})
        dup (fn [s event] (set (keys (get-in (:state (handle s (assoc event :event/type :shows/duplicate))) [:chains :shows]))))]
    (testing ":from-row on a selected row: the visible selection"
      (is (= 6 (count (dup s {:from-row u})))))
    (testing ":from-row on another row: that row"
      (is (= 5 (count (dup s {:from-row w})))))
    (testing "a selected row the search hides is left out"
      (let [hidden (assoc-in s [:ui :shows :query] "strobe")]
        (is (= 5 (count (dup hidden {:from-row v}))))
        (is (= 5 (count (dup hidden {:from-selection true}))))))
    (testing "Play and Open in Editor take the first in the table's order"
      (let [played (:state (handle s {:event/type :shows/play :from-selection true}))]
        (is (= u (get-in played [:ui :shows :manual])) "One More Time before Strobe"))
      (is (= u (get-in (handle s {:event/type :shows/open-editor :from-row v}) [:dispatch :data :show-id]))
          "v is selected: the selection, whose first in the table's order is u")
      (is (= w (get-in (handle s {:event/type :shows/open-editor :from-row w}) [:dispatch :data :show-id]))))))

(deftest edit-lifecycle-test
  (let [s0 (-> (table-state) (assoc-in [:ui :shows :selected] #{v}) history/mark-clean)
        editing (fn [s] (:editing (ui-shows s)))]
    (testing "a slow click on Strobe's Artist starts its edit, its draft the cell's text"
      (let [s1 (pipeline/run-event s0 {:event/type :shows/start-edit :show-id v :column :artist})]
        (is (= {:show-id v :column :artist :draft "deadmau5" :invalid? false} (editing s1)))
        (is (= 0 (pipeline/undo-depth s1)))
        (testing "a stale draft, for another cell, is ignored"
          (is (= (editing s1) (editing (pipeline/run-event s1 {:event/type :shows/edit-draft :show-id u :column :artist :text "x"}))))
          (is (= (editing s1) (editing (pipeline/run-event s1 {:event/type :shows/edit-draft :show-id v :column :title :text "x"})))))
        (let [s2 (pipeline/run-event s1 {:event/type :shows/edit-draft :show-id v :column :artist :fx/event "deadmau5Z"})]
          (is (= "deadmau5Z" (:draft (editing s2))))
          (testing "Enter: one undo step, Edit Show Info, the edit ends"
            (let [s3 (pipeline/run-event s2 {:event/type :shows/commit-edit :show-id v :column :artist})]
              (is (= "deadmau5Z" (get-in s3 [:chains :shows v :show/info :artist])))
              (is (nil? (editing s3)))
              (is (= 1 (pipeline/undo-depth s3)))
              (is (= "Edit Show Info" (history/undo-label (:history s3))))
              (is (= #{v} (:selected (ui-shows s3))) "still selected")
              (is (= s3 (pipeline/run-event s3 {:event/type :shows/commit-edit :show-id v :column :artist}))
                  "a second commit (the field's focus loss) does nothing")))
          (testing "Escape: the show unchanged, no undo step"
            (let [s3 (pipeline/run-event s2 {:event/type :shows/cancel-edit})]
              (is (nil? (editing s3)))
              (is (= (get-in s0 [:chains :shows]) (get-in s3 [:chains :shows])))
              (is (= 0 (pipeline/undo-depth s3))))))
        (testing "a draft equal to what the cell shows: no change, no undo step"
          (let [s3 (pipeline/run-event s1 {:event/type :shows/commit-edit :show-id v :column :artist})]
            (is (nil? (editing s3)))
            (is (identical? (get-in s0 [:chains :shows]) (get-in s3 [:chains :shows])))
            (is (= 0 (pipeline/undo-depth s3)))
            (is (false? (get-in s3 [:project :dirty?])))))
        (testing "a blank artist removes it, and :show/info with it"
          (let [s3 (-> s1
                       (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :artist :text "  "})
                       (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :artist}))]
            (is (not (contains? (get-in s3 [:chains :shows v]) :show/info)))))))
    (testing "BPM: a draft that doesn't parse stays open, invalid, with a notice"
      (let [s1 (-> s0
                   (pipeline/run-event {:event/type :shows/start-edit :show-id v :column :bpm})
                   (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :bpm :text "12x"}))
            effects (pipeline (assoc {:event/type :shows/commit-edit :show-id v :column :bpm} :state s1))
            s2 (:state effects)]
        (is (= "120.0" (:draft (editing (pipeline/run-event s0 {:event/type :shows/start-edit :show-id v :column :bpm})))))
        (is (= 120.0 (get-in s2 [:chains :shows v :timeline/tempo-bpm])) "unchanged")
        (is (= {:show-id v :column :bpm :draft "12x" :invalid? true :refused 1} (editing s2)))
        (is (= "'Strobe': BPM must be a number, e.g. 128" (get-in s2 [:ui :notice :text])))
        (is (= 0 (pipeline/undo-depth s2)))
        (testing "typing clears invalid; a number commits as Set Timeline Tempo"
          (let [s3 (-> s2
                       (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :bpm :text "128"})
                       (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :bpm}))]
            (is (= 128.0 (get-in s3 [:chains :shows v :timeline/tempo-bpm])))
            (is (= "Set Timeline Tempo" (history/undo-label (:history s3))))))
        (testing "an empty BPM unlocks the tempo"
          (let [s3 (-> s2
                       (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :bpm :text ""})
                       (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :bpm}))]
            (is (not (contains? (get-in s3 [:chains :shows v]) :timeline/tempo-bpm)))))))
    (testing "TC start: a timecode at the show's frame rate, Set Timecode"
      (let [s1 (pipeline/run-event s0 {:event/type :shows/start-edit :show-id v :column :tc-start})
            s2 (-> s1
                   (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :tc-start :text "01:00:00:15"})
                   (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :tc-start}))]
        (is (= "00:00:00:00" (:draft (editing s1))))
        (doseq [bad [##NaN ##Inf "3600"]]
          (is (= "" (:draft (editing (-> s0
                                         (assoc-in [:chains :shows v :timeline/tc-start] bad)
                                         (pipeline/run-event {:event/type :shows/start-edit :show-id v :column :tc-start})))))
              (str "a start that isn't a finite number starts an empty edit: " (pr-str bad))))
        (is (= 3600.5 (get-in s2 [:chains :shows v :timeline/tc-start])) "30 fps")
        (is (= "Set Timecode" (history/undo-label (:history s2))))
        (is (:invalid? (editing (-> s1
                                    (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :tc-start :text "1:00"})
                                    (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :tc-start})))))))
    (testing "Tab commits the title, then edits the artist; Shift-Tab goes back"
      (let [s1 (-> s0
                   (pipeline/run-event {:event/type :shows/start-edit :show-id v :column :title})
                   (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :title :text "Strobe (Live)"})
                   (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :title :then :next}))]
        (is (= "Strobe (Live)" (get-in s1 [:chains :shows v :name])))
        (is (= {:show-id v :column :artist :draft "deadmau5" :invalid? false} (editing s1)))
        (is (= :title (:column (editing (pipeline/run-event s1 {:event/type :shows/commit-edit :show-id v :column :artist :then :previous})))))
        (is (nil? (editing (pipeline/run-event s1 {:event/type :shows/commit-edit :show-id v :column :artist :then :nope}))))))
    (testing "the last column's Tab ends the edit"
      (is (nil? (editing (-> s0
                             (pipeline/run-event {:event/type :shows/start-edit :show-id v :column :tc-start})
                             (pipeline/run-event {:event/type :shows/commit-edit :show-id v :column :tc-start :then :next}))))))
    (testing "editing another cell commits this one first, in one step"
      (let [s1 (-> s0
                   (pipeline/run-event {:event/type :shows/start-edit :show-id v :column :album})
                   (pipeline/run-event {:event/type :shows/edit-draft :show-id v :column :album :text "For Lack of a Better Name"})
                   (pipeline/run-event {:event/type :shows/start-edit :show-id u :column :genre}))]
        (is (= "For Lack of a Better Name" (get-in s1 [:chains :shows v :show/info :album])))
        (is (= {:show-id u :column :genre :draft "" :invalid? false} (editing s1)))
        (is (= 1 (pipeline/undo-depth s1)))))
    (testing "F2: the first selected visible show's title"
      (is (= {:show-id v :column :title :draft "Strobe" :invalid? false}
             (editing (pipeline/run-event s0 {:event/type :shows/start-edit :from-selection true :column :title})))))
    (testing "refused: a column that isn't edited in the table, a missing show"
      (is (nil? (editing (pipeline/run-event s0 {:event/type :shows/start-edit :show-id v :column :duration}))))
      (is (nil? (editing (pipeline/run-event s0 {:event/type :shows/start-edit :show-id #uuid "00000000-0000-0000-0000-0000000000ff" :column :title})))))))

(deftest new-show-edits-its-title-test
  (let [s (pipeline/run-event (assoc-in (table-state) [:ui :shows :query] "daft") {:event/type :shows/create})
        id (first (get-in s [:ui :shows :selected]))]
    (is (= {:show-id id :column :title :draft "Untitled" :invalid? false :select? true} (:editing (ui-shows s))))
    (is (= "" (:query (ui-shows s))) "a search that hides it is cleared")
    (is (nil? (:select? (:editing (ui-shows (pipeline/run-event s {:event/type :shows/edit-draft :show-id id :column :title :text "A"}))))))))

(defn- committed-edit [state column text]
  (-> state
      (pipeline/run-event {:event/type :shows/start-edit :show-id u :column column})
      (pipeline/run-event {:event/type :shows/edit-draft :show-id u :column column :text text})
      (handle {:event/type :shows/commit-edit :show-id u :column column})))

(deftest info-bpm-and-tc-start-edits-test
  (let [s (table-state)]
    (is (= "Discovery" (get-in (committed-edit s :album " Discovery ") [:state :chains :shows u :show/info :album])))
    (is (= "Edit Show Info" (:history/description (committed-edit s :title "X"))))
    (is (= 99.5 (get-in (committed-edit s :bpm "99.5") [:state :chains :shows u :timeline/tempo-bpm])))
    (is (string? (get-in (committed-edit s :bpm "fast") [:state :ui :notice :text])))
    (is (= 60.0 (get-in (committed-edit s :tc-start "00:01:00:00") [:state :chains :shows u :timeline/tc-start])))))

(deftest duplicate-copies-without-timecode-test
  (let [s0 (history/mark-clean (assoc-in (table-state) [:ui :shows :selected] #{w}))
        s1 (pipeline/run-event s0 {:event/type :shows/duplicate :from-row w})
        [copy-id copy] (first (apply dissoc (get-in s1 [:chains :shows]) [u v w x]))]
    (is (= 5 (count (get-in s1 [:chains :shows]))))
    (is (= "Around the World (copy)" (:name copy)))
    (is (not (contains? copy :timeline/chase)) "timecode off")
    (is (empty? (set/intersection (uuids (get-in s0 [:chains :shows w])) (uuids copy))) "new ids throughout")
    (is (= (get-in copy [:tracks 0 :id]) (get-in copy [:items 0 :track-id])) "its clip still on its track")
    (is (= #{copy-id} (:selected (ui-shows s1))) "the copy is selected")
    (is (= "Duplicate Show" (history/undo-label (:history s1))))
    (is (= "Duplicate 2 Shows" (history/undo-label (:history (pipeline/run-event (assoc-in s0 [:ui :shows :selected] #{u v})
                                                              {:event/type :shows/duplicate :from-row u})))))))

(deftest delete-asks-then-cleans-up-test
  (let [ku (shows/play-key u)
        s0 (-> (table-state)
               (assoc-in [:ui :shows :selected] #{u v})
               (assoc-in [:ui :shows :manual] u)
               (assoc-in [:ui :shows :editing] {:show-id u :column :artist :draft "Daft" :invalid? false})
               (assoc-in [:playback :active-cues ku] {:run (random-uuid) :timeline? true})
               (assoc-in [:playback :chase-stopped (shows/play-key v)] [:chase 1])
               (assoc-in [:ui :timeline-editor u] {:cursor-beat 4.0})
               (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u})
               (assoc-in [:config :input :trigger-map] {:midi-1 {:type :toggle-show :target ku}
                                                        :midi-2 {:type :toggle-show :target (shows/play-key w)}
                                                        :key-a {:type :trigger-cue :target (tg/ck 0 0)}})
               history/mark-clean)]
    (testing "Delete asks first, about the visible selection"
      (let [asked (pipeline/run-event s0 {:event/type :shows/request-delete :from-selection true})
            dialog (get-in asked [:ui :dialogs :confirm])]
        (is (= (get-in s0 [:chains :shows]) (get-in asked [:chains :shows])) "nothing gone yet")
        (is (:open? dialog))
        (is (= "Delete 2 shows?" (:title dialog)))
        (is (= {:event/type :shows/delete :show-ids [u v]} (:confirm-event dialog)))
        (is (= "Delete \"Genesis\"?" (get-in (pipeline/run-event s0 {:event/type :shows/request-delete :from-row x})
                                             [:ui :dialogs :confirm :title]))
            "x isn't selected: x alone")
        (testing "yes deletes them, and what they leave behind"
          (let [s1 (pipeline/run-event asked {:event/type :ui/confirm})]
            (is (= #{w x} (set (keys (get-in s1 [:chains :shows])))))
            (is (nil? (get-in s1 [:playback :active-cues ku])) "its intent")
            (is (not (contains? (get-in s1 [:playback :chase-stopped]) (shows/play-key v))))
            (is (not (contains? (get-in s1 [:ui :timeline-editor]) u)) "its editor's view state")
            (is (false? (get-in s1 [:ui :dialogs :timeline-cue-editor :open?])) "its editor closes")
            (is (= #{:midi-2 :key-a} (set (keys (get-in s1 [:config :input :trigger-map])))) "its triggers")
            (is (nil? (:editing (ui-shows s1))))
            (is (nil? (:manual (ui-shows s1))))
            (is (= #{} (:selected (ui-shows s1))))
            (is (= "Delete 2 Shows" (history/undo-label (:history s1))))
            (is (= 1 (pipeline/undo-depth s1)))
            (testing "undo brings them back"
              (is (= #{u v w x} (set (keys (get-in (pipeline/run-event s1 {:event/type :edit/undo}) [:chains :shows]))))))))))
    (testing "nothing to delete: nothing"
      (is (= {:state s0} (handle s0 {:event/type :shows/request-delete :show-ids []})))
      (is (= {:state s0} (handle s0 {:event/type :shows/delete :show-ids [#uuid "00000000-0000-0000-0000-0000000000ff"]}))))))

(deftest table-events-return-state-test
  (doseq [type [:shows/start-edit :shows/edit-draft
                :shows/commit-edit :shows/cancel-edit :shows/duplicate :shows/request-delete :shows/delete
                :shows/set-query :shows/set-scope :shows/set-sort :shows/select]]
    (let [s (base)]
      (is (contains? (handlers/handle-event {:event/type type :state s}) :state) (str type)))))

(def sa #uuid "00000000-0000-0000-0000-0000000000d1")
(def sb #uuid "00000000-0000-0000-0000-0000000000d2")
(def sc #uuid "00000000-0000-0000-0000-0000000000d3")
(def ca #uuid "00000000-0000-0000-0000-0000000000e1")
(def cb #uuid "00000000-0000-0000-0000-0000000000e2")
(def cc #uuid "00000000-0000-0000-0000-0000000000e3")

(defn- tc-show
  [title clip-id tc-start beats & {:as extra}]
  (merge {:name title
          :editor-type :timeline
          :timeline/tempo-bpm 120.0
          :timeline/tc-fps 25
          :timeline/tc-start tc-start
          :tracks [{:id t1 :type :track :name "Track 1" :collapsed? false}]
          :items [{:id clip-id :type :preset :preset-id :circle :enabled? true :effects []
                   :track-id t1 :timeline/start 0.0 :timeline/duration beats}]}
         extra))

(defn- on [show] (assoc show :timeline/chase :mtc))

(defn- tc-state
  [library]
  (-> (base)
      (with-shows library)
      (assoc-in [:playback :active-cues] {})
      (assoc-in [:playback :playing?] false)
      (history/mark-clean)))

(defn- set-tc [state ids enabled?]
  (pipeline {:event/type :shows/set-sync :show-ids ids :sync (when enabled? :mtc) :state state}))

(defn- chase-of [state id] (get-in state [:chains :shows id :timeline/chase]))

(deftest timecode-sync-examples-test
  (testing "A on [0, 300): B [300, 600) goes on, the ends touch; one step, Sync to Timecode"
    (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 600.0)) sb (tc-show "B" cb 300.0 600.0)})
          result (set-tc s0 #{sb} true)
          s1 (:state result)]
      (is (= :mtc (chase-of s1 sb)))
      (is (not (contains? result :dispatch-later)) "no notice")
      (is (= 1 (pipeline/undo-depth s1)))
      (is (= "Sync to Timecode" (history/undo-label (:history s1))))
      (is (true? (get-in s1 [:project :dirty?])))))
  (testing "Trace 3: A on [0, 300), B [299, 600): refused, the document identical, no step"
    (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 600.0)) sb (tc-show "B" cb 299.0 602.0)})
          result (set-tc s0 #{sb} true)
          s1 (:state result)]
      (is (identical? (get-in s0 [:chains :shows]) (get-in s1 [:chains :shows])))
      (is (= {:text "'B' overlaps 'A' (00:00:00:00–00:05:00:00)" :level :warning}
             (select-keys (get-in s1 [:ui :notice]) [:text :level])))
      (is (= {:event {:event/type :ui/clear-notice :id (get-in s1 [:ui :notice :id])} :delay-ms 6000}
             (:dispatch-later result)))
      (is (= 0 (pipeline/undo-depth s1)))
      (is (false? (get-in s1 [:project :dirty?])))))
  (testing "none on: A [0, 300) and B [100, 400) asked together: A on, B refused, overlaps A"
    (let [s0 (tc-state {sa (tc-show "A" ca 0.0 600.0) sb (tc-show "B" cb 100.0 600.0)})
          result (set-tc s0 #{sa sb} true)
          s1 (:state result)]
      (is (= [:mtc nil] [(chase-of s1 sa) (chase-of s1 sb)]))
      (is (= "'B' overlaps 'A' (00:00:00:00–00:05:00:00)" (get-in s1 [:ui :notice :text])))
      (is (= "Sync to Timecode" (history/undo-label (:history s1))))
      (is (= 1 (pipeline/undo-depth s1)))))
  (testing "the table's order decides which of two goes on: B first when sorted by title, descending"
    (let [s0 (-> (tc-state {sa (tc-show "A" ca 0.0 600.0) sb (tc-show "B" cb 100.0 600.0)})
                 (assoc-in [:ui :shows :sort] {:column :title :dir :desc}))
          s1 (:state (set-tc s0 #{sa sb} true))]
      (is (= [nil :mtc] [(chase-of s1 sa) (chase-of s1 sb)]))
      (is (= "'A' overlaps 'B' (00:01:40:00–00:06:40:00)" (get-in s1 [:ui :notice :text])))))
  (testing "a show the table filters out comes after the shown ones"
    (let [s0 (-> (tc-state {sa (tc-show "A" ca 0.0 600.0) sb (tc-show "B" cb 100.0 600.0)})
                 (assoc-in [:ui :shows :query] "B"))
          s1 (:state (set-tc s0 #{sa sb} true))]
      (is (= [nil :mtc] [(chase-of s1 sa) (chase-of s1 sb)]))))
  (testing "C with its tempo unlocked: refused, needs a BPM"
    (let [s0 (tc-state {sc (dissoc (tc-show "C" cc 0.0 8.0) :timeline/tempo-bpm)})
          s1 (:state (set-tc s0 #{sc} true))]
      (is (nil? (chase-of s1 sc)))
      (is (= "'C' needs a BPM to follow timecode" (get-in s1 [:ui :notice :text])))))
  (testing "an empty show: refused"
    (let [s0 (tc-state {sc (shows/new-show {:name "C"})})
          s1 (:state (set-tc s0 #{sc} true))]
      (is (= "'C' needs a BPM to follow timecode" (get-in s1 [:ui :notice :text])) "the BPM is checked first")
      (let [s1 (:state (set-tc (assoc-in s0 [:chains :shows sc :timeline/tempo-bpm] 120.0) #{sc} true))]
        (is (nil? (chase-of s1 sc)))
        (is (= "'C' is empty" (get-in s1 [:ui :notice :text]))))))
  (testing "several refused: one notice naming each"
    (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 600.0))
                        sb (tc-show "B" cb 100.0 600.0)
                        sc (dissoc (tc-show "C" cc 0.0 8.0) :timeline/tempo-bpm)})
          result (set-tc s0 #{sb sc} true)]
      (is (= "2 shows not enabled: 'B' (overlaps 'A'), 'C' (needs a BPM)"
             (get-in result [:state :ui :notice :text])))
      (is (not (contains? result :history/description)))))
  (testing "A on: disable A; never refused, Sync Off"
    (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 600.0)) sb (on (tc-show "B" cb 300.0 600.0))})
          s1 (:state (set-tc s0 #{sa} false))]
      (is (= [nil :mtc] [(chase-of s1 sa) (chase-of s1 sb)]))
      (is (= "Sync Off" (history/undo-label (:history s1))))
      (is (nil? (get-in s1 [:ui :notice])))))
  (testing "already so, or a missing show: nothing"
    (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 600.0)) sb (tc-show "B" cb 300.0 600.0)})]
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sa} :sync :mtc})))
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sb} :sync nil})))
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sc} :sync :mtc})))
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :sync :mtc})))))
  (testing "a show going on is versioned for the chase in the same event"
    (let [s0 (tc-state {sb (tc-show "B" cb 300.0 600.0)})
          s1 (:state (set-tc s0 #{sb} true))]
      (is (number? (get-in s1 [:playback :chase-sources :cells (shows/play-key sb)]))))))

(defn- trace-1-state
  []
  (-> (tc-state {sa (on (tc-show "A" ca 0.0 600.0)) sb (on (tc-show "B" cb 300.0 600.0))})
      (assoc-in [:playback :playing?] true)
      (assoc-in [:playback :active-cues] {(shows/play-key sa) {:chasing? true :timeline? true
                                                               :chase-id [:d (shows/play-key sa) 3 nil 812]}})
      (assoc-in [:playback :chase-sources] {:next 5 :cells {(shows/play-key sa) 3 (shows/play-key sb) 4}})
      (history/mark-clean)))

(def ^:private move-a-clip
  {:event/type :timeline/apply-op :show-id sa :op {:op :move-clips :clip-ids #{ca} :delta 4.0}})

(deftest edit-that-overlaps-turns-timecode-off-test
  (let [s0 (trace-1-state)
        result (pipeline (assoc move-a-clip :state s0))
        s1 (:state result)
        notice (get-in s1 [:ui :notice])]
    (testing "A ends at 604 beats, [0, 302): its timecode goes off, B's stays"
      (is (= 4.0 (get-in s1 [:chains :shows sa :items 0 :timeline/start])))
      (is (= [nil :mtc] [(chase-of s1 sa) (chase-of s1 sb)]))
      (is (empty? (shows/invariant-violations (get-in s1 [:chains :shows])))))
    (testing "A's version and chase marker go in the same event; the last stops the transport"
      (is (= {:next 5 :cells {(shows/play-key sb) 4}} (get-in s1 [:playback :chase-sources])))
      (is (= {} (get-in s1 [:playback :active-cues])))
      (is (false? (get-in s1 [:playback :playing?]))))
    (testing "the notice, and its one timer"
      (is (= {:text "Timecode off for 'A': it now overlaps 'B' (00:05:00:00–00:10:00:00)" :level :warning}
             (select-keys notice [:text :level])))
      (is (= {:event {:event/type :ui/clear-notice :id (:id notice)} :delay-ms 6000} (:dispatch-later result))))
    (testing "one undo step, the edit's own label; unsaved"
      (is (= 1 (pipeline/undo-depth s1)))
      (is (= "Move Clip" (history/undo-label (:history s1))))
      (is (true? (get-in s1 [:project :dirty?]))))
    (testing "Trace 2: undo brings back both the clip and the timecode, and versions A again"
      (let [s2 (pipeline/run-event s1 {:event/type :edit/undo})]
        (is (= 0.0 (get-in s2 [:chains :shows sa :items 0 :timeline/start])))
        (is (= [:mtc :mtc] [(chase-of s2 sa) (chase-of s2 sb)]))
        (is (= 5 (get-in s2 [:playback :chase-sources :cells (shows/play-key sa)])))
        (is (= 6 (get-in s2 [:playback :chase-sources :next])))
        (is (empty? (shows/invariant-violations (get-in s2 [:chains :shows]))))))))

(deftest unlocking-tempo-turns-timecode-off-test
  (let [s0 (trace-1-state)
        s1 (:state (pipeline {:event/type :timeline/apply-op :show-id sa :op {:op :set-tempo :bpm nil} :state s0}))]
    (is (nil? (chase-of s1 sa)))
    (is (= "Timecode off for 'A': it needs a BPM" (get-in s1 [:ui :notice :text])))
    (is (= "Set Timeline Tempo" (history/undo-label (:history s1))))))

(deftest turn-off-names-every-show-it-turns-off-test
  (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 600.0))
                      sb (on (tc-show "B" cb 300.0 600.0))
                      sc (on (tc-show "C" cc 600.0 8.0))})
        both (fn [{:keys [state]}]
               {:state (-> state
                           (assoc-in [:chains :shows sb :timeline/tc-start] 200.0)
                           (update-in [:chains :shows sc] dissoc :timeline/tempo-bpm))})
        s1 (:state ((timeline-handlers/wrap-normalize-timelines both) {:event/type :test/edit :state s0}))]
    (is (= [:mtc nil nil] (map #(chase-of s1 %) [sa sb sc])))
    (is (= "Timecode off for 2 shows: 'B' (overlaps 'A'), 'C' (needs a BPM)" (get-in s1 [:ui :notice :text])))))

(deftest turn-off-merges-with-handler-notice-test
  (let [s0 (trace-1-state)
        grow-a #(assoc-in % [:chains :shows sa :timeline/length] 604.0)
        wrapped (fn [handler] ((timeline-handlers/wrap-normalize-timelines handler) {:event/type :test/edit :state s0}))]
    (testing "the handler's fresh notice and its timer: one notice, one timer"
      (let [result (wrapped #(notice/show-notice (grow-a (:state %)) "Saved BPM." :info))
            notice (get-in result [:state :ui :notice])]
        (is (nil? (chase-of (:state result) sa)))
        (is (= {:text "Saved BPM. Timecode off for 'A': it now overlaps 'B' (00:05:00:00–00:10:00:00)" :level :warning}
               (select-keys notice [:text :level])))
        (is (= {:event {:event/type :ui/clear-notice :id (:id notice)} :delay-ms 6000} (:dispatch-later result)))))
    (testing "an edit that leaves no timecode overlap: the effects as the handler left them"
      (let [effects {:state (assoc-in s0 [:chains :shows sa :name] "A2") :dispatch-later {:event {:event/type :x} :delay-ms 1}}
            result (wrapped (constantly effects))]
        (is (= (:dispatch-later effects) (:dispatch-later result)))
        (is (nil? (get-in result [:state :ui :notice])))))))

(deftest open-never-turns-timecode-off-test
  (let [loaded (-> (domains/build-initial-state)
                   (with-shows {sa (on (tc-show "A" ca 0.0 604.0)) sb (on (tc-show "B" cb 300.0 600.0))}))
        s1 (pipeline/run-event (base) {:event/type :file/project-loaded
                        :file-path "test-output/open-never-turns-timecode-off.zip"
                        :contents (persistent/project-files loaded)})]
    (is (= [:mtc :mtc] [(chase-of s1 sa) (chase-of s1 sb)]))
    (is (seq (shows/invariant-violations (get-in s1 [:chains :shows]))) "the file's shows, as they were")
    (is (nil? (get-in s1 [:ui :notice])))
    (is (false? (get-in s1 [:project :dirty?])))
    (testing "the next edit of A turns it off"
      (let [s2 (pipeline/run-event s1 {:event/type :timeline/set-name :show-id sa :name "A2"})]
        (is (nil? (chase-of s2 sa)))))))

(deftest undo-never-turns-timecode-off-test
  (let [s0 (tc-state {sa (on (tc-show "A" ca 0.0 604.0)) sb (on (tc-show "B" cb 300.0 600.0))})
        s1 (pipeline/run-event s0 {:event/type :timeline/set-name :show-id sa :name "A2"})
        s2 (pipeline/run-event (assoc-in s1 [:ui :notice] nil) {:event/type :edit/undo})
        s3 (pipeline/run-event s2 {:event/type :edit/redo})]
    (is (nil? (chase-of s1 sa)) "the edit turns it off")
    (is (= ["A" :mtc] [(get-in s2 [:chains :shows sa :name]) (chase-of s2 sa)]) "undo: as it was")
    (is (nil? (get-in s2 [:ui :notice])))
    (is (= ["A2" nil] [(get-in s3 [:chains :shows sa :name]) (chase-of s3 sa)]) "redo: the step as it was made")))

(deftest invariant-holds-after-random-edits-test
  (let [ids [sa sb sc u v]
        clip-of (zipmap ids [ca cb cc c1 #uuid "00000000-0000-0000-0000-0000000000e5"])
        s0 (tc-state (into {} (map-indexed (fn [i id] [id (tc-show (str "S" i) (clip-of id) (* 60.0 i) 64.0)])) ids))
        event (fn [^java.util.Random r]
                (let [id (ids (.nextInt r (count ids)))
                      op #(hash-map :event/type :timeline/apply-op :show-id id :op %)]
                  (case (.nextInt r 8)
                    0 {:event/type :shows/set-sync :show-ids #{id} :sync :mtc}
                    1 {:event/type :shows/set-sync
                       :show-ids (set (repeatedly (inc (.nextInt r 3)) #(ids (.nextInt r (count ids)))))
                       :sync (when (.nextBoolean r) :mtc)}
                    2 (op {:op :set-tempo :bpm ([nil 90.0 120.0 150.0] (.nextInt r 4))})
                    3 (op {:op :set-tc-start :seconds (* 10.0 (.nextInt r 40))})
                    4 (op {:op :move-clips :clip-ids #{(clip-of id)} :delta (- (.nextInt r 65) 32.0)})
                    5 (op {:op :set-length :beats (when (.nextBoolean r) (+ 4.0 (.nextInt r 200)))})
                    6 {:event/type :edit/undo}
                    7 {:event/type :edit/redo})))
        failure (some (fn [seed]
                        (let [r (java.util.Random. seed)]
                          (loop [s s0 n 0 events []]
                            (when (< n 30)
                              (let [e (event r)
                                    s' (pipeline/run-event s e)
                                    events (conj events e)
                                    bad (shows/invariant-violations (get-in s' [:chains :shows]))]
                                (if (seq bad)
                                  {:seed seed :events events :violations bad}
                                  (recur s' (inc n) events)))))))
                      (range 200))]
    (is (nil? failure) (pr-str failure))))

(def show-a #uuid "00000000-0000-0000-0000-0000000005a3")
(def show-b #uuid "00000000-0000-0000-0000-0000000005a1")
(def show-c #uuid "00000000-0000-0000-0000-0000000005a2")

(defn- abc-state
  []
  (-> (play-state)
      (with-shows {show-a (assoc a-show :name "A") show-b (assoc a-show :name "B") show-c (assoc a-show :name "C")})))

(defn- send-event [state event] (:state (handle state event)))
(defn- manual [state] (get-in state [:ui :shows :manual]))
(defn- playing-shows-of [state]
  (set (keep shows/key-show-id (keys (get-in state [:playback :active-cues])))))

(deftest play-replaces-previous-manual-show-test
  (let [ku (shows/play-key u)
        kv (shows/play-key v)
        grid-intent {:run (random-uuid)}]
    (testing ":manual nil, grid [0 0] playing: :shows/play u → [0 0] and [:show u] play; :manual u"
      (let [s (-> (play-state)
                  (assoc-in [:playback :active-cues (tg/ck 0 0)] grid-intent)
                  (assoc-in [:playback :playing?] true))
            s' (send-event s {:event/type :shows/play :show-id u})]
        (is (= #{(tg/ck 0 0) ku} (set (keys (get-in s' [:playback :active-cues])))))
        (is (= grid-intent (intent s' (tg/ck 0 0))))
        (is (= u (manual s')))))
    (testing ":manual u playing: :shows/play v → [:show u] gone, [:show v] from beat 0; :manual v"
      (let [s (-> (play-state)
                  (assoc-in [:playback :active-cues (tg/ck 0 0)] grid-intent)
                  (assoc-in [:playback :playing?] true)
                  (send-event {:event/type :shows/play :show-id u})
                  (send-event {:event/type :shows/play :show-id v}))]
        (is (nil? (intent s ku)))
        (is (= {:timeline? true :start-beat 0.0} (dissoc (intent s kv) :run)))
        (is (= grid-intent (intent s (tg/ck 0 0))) "grid cues keep playing")
        (is (= v (manual s)))))
    (testing "a show a pad started stays when another is played by hand"
      (let [s (-> (play-state)
                  (send-event {:event/type :shows/toggle-run :show-id u})
                  (send-event {:event/type :shows/play :show-id v}))]
        (is (= #{u v} (playing-shows-of s)))))))

(deftest play-refused-while-following-timecode-test
  (let [ku (shows/play-key u)
        kv (shows/play-key v)]
    (testing "v enabled: :shows/play v → unchanged, with the notice"
      (let [s (-> (with-shows (play-state) {u a-show v follower})
                  (send-event {:event/type :shows/play :show-id u}))
            result (handle s {:event/type :shows/play :show-id v})]
        (is (= "Follows timecode. Untick TC to play it by hand." (get-in result [:state :ui :notice :text])))
        (is (= (:playback s) (get-in result [:state :playback])))
        (is (= u (manual (:state result))))))
    (testing ":manual follows timecode now: ⏯, ⏹, seek, ⏭ and ⏮ do nothing"
      (let [marker {:chasing? true :timeline? true :chase-id [:d ku 0 nil 1]}
            s (-> (with-shows (play-state) {u follower v a-show})
                  (assoc-in [:ui :shows :manual] u)
                  (assoc-in [:playback :active-cues ku] marker)
                  (assoc-in [:playback :playing?] true))]
        (doseq [event [{:event/type :shows/toggle-play}
                       {:event/type :shows/stop}
                       {:event/type :shows/seek :show-id u :beat 4.0}
                       {:event/type :shows/next}
                       {:event/type :shows/previous}]]
          (is (= {:state s} (handle s event)) (str (:event/type event))))))
    (testing "and without a marker too"
      (let [s (-> (with-shows (play-state) {u follower v a-show})
                  (assoc-in [:ui :shows :manual] u))]
        (is (= {:state s} (handle s {:event/type :shows/toggle-play})))
        (is (nil? (intent (send-event s {:event/type :shows/next}) kv)))))))

(deftest next-previous-follow-visible-order-test
  (let [s (abc-state)
        with-manual #(assoc-in s [:ui :shows :manual] %)
        step (fn [state type] (send-event state {:event/type type}))]
    (testing "visible [A B C], :manual B: next plays C, previous plays A"
      (let [n (step (with-manual show-b) :shows/next)
            p (step (with-manual show-b) :shows/previous)]
        (is (= show-c (manual n)))
        (is (= #{show-c} (playing-shows-of n)))
        (is (= show-a (manual p)))
        (is (= #{show-a} (playing-shows-of p)))))
    (testing "B playing: next stops it and plays C from beat 0"
      (let [s' (-> s (send-event {:event/type :shows/play :show-id show-b}) (step :shows/next))]
        (is (= #{show-c} (playing-shows-of s')))
        (is (= 0.0 (:start-beat (intent s' (shows/play-key show-c)))))))
    (testing "at either end: unchanged"
      (is (= {:state (with-manual show-c)} (handle (with-manual show-c) {:event/type :shows/next})))
      (is (= {:state (with-manual show-a)} (handle (with-manual show-a) {:event/type :shows/previous}))))
    (testing "the table's order, not the library's: sorted by title descending"
      (let [desc (assoc-in (with-manual show-b) [:ui :shows :sort] {:column :title :dir :desc})]
        (is (= show-a (manual (step desc :shows/next))))
        (is (= show-c (manual (step desc :shows/previous))))))
    (testing ":manual filtered out, or none: next plays the first visible row, previous the last"
      (let [filtered (-> (with-manual show-b) (assoc-in [:ui :shows :query] "a"))]
        (is (= [show-a] (shows/visible-ids filtered)))
        (is (= show-a (manual (step filtered :shows/next))))
        (is (= show-a (manual (step filtered :shows/previous)))))
      (is (= show-a (manual (step s :shows/next))))
      (is (= show-c (manual (step s :shows/previous)))))
    (testing "a show that follows timecode is passed over"
      (let [s' (-> (with-manual show-a) (assoc-in (conj (shows/show-path show-b) :timeline/chase) :mtc))]
        (is (= show-c (manual (step s' :shows/next))))))
    (testing "no shows: nothing"
      (let [empty (with-shows (play-state) {})]
        (is (= {:state empty} (handle empty {:event/type :shows/next})))
        (is (= {:state empty} (handle empty {:event/type :shows/previous})))))))

(deftest play-after-stop-plays-alone-test
  (let [ku (shows/play-key u)
        s (-> (play-state)
              (tg/with-cue [0 0] {:items [{:type :preset :preset-id :circle :id (random-uuid)}]})
              (pipeline/run-event {:event/type :grid/trigger-cell :col 0 :row 0}))
        _ (is (some? (intent s (tg/ck 0 0))) "[0 0] plays")
        held (pipeline/run-event s {:event/type :transport/stop})
        _ (is (false? (get-in held [:playback :playing?])) "Stop holds it")
        _ (is (some? (intent held (tg/ck 0 0))))
        played (pipeline/run-event held {:event/type :shows/play :show-id u})]
    (is (true? (get-in played [:playback :playing?])))
    (is (= #{ku} (set (keys (get-in played [:playback :active-cues])))) "the show alone: [0 0] is let go")))

(deftest toggle-play-test
  (let [ku (shows/play-key u)
        toggle #(send-event % {:event/type :shows/toggle-play})]
    (testing "playing: pauses; paused: resumes, the same run"
      (let [s (send-event (play-state) {:event/type :shows/play :show-id u})
            paused (toggle s)
            resumed (toggle paused)]
        (is (true? (:paused? (intent paused ku))))
        (is (false? (:paused? (intent resumed ku))))
        (is (= (:run (intent s ku)) (:run (intent resumed ku))))))
    (testing "stopped or ended: plays it again from beat 0"
      (let [s (-> (play-state)
                  (send-event {:event/type :shows/play :show-id u})
                  (send-event {:event/type :shows/stop}))
            s' (toggle s)]
        (is (nil? (intent s ku)))
        (is (= {:timeline? true :start-beat 0.0} (dissoc (intent s' ku) :run)))
        (is (= u (manual s')))))
    (testing ":manual nil: the first selected visible show, else the first visible"
      (let [s (abc-state)]
        (is (= show-a (manual (toggle s))))
        (is (= show-b (manual (toggle (assoc-in s [:ui :shows :selected] #{show-b show-c})))) "in the table's order")
        (is (= show-a (manual (toggle (-> s
                                      (assoc-in [:ui :shows :selected] #{show-b})
                                      (assoc-in [:ui :shows :query] "a")))))
            "a selected show filtered out doesn't count")))
    (testing "no shows: nothing"
      (let [s (with-shows (play-state) {})]
        (is (= {:state s} (handle s {:event/type :shows/toggle-play})))))))

(deftest seek-test
  (let [ku (shows/play-key u)
        s (send-event (play-state) {:event/type :shows/play :show-id u})]
    (testing "the show played by hand gets a seek request"
      (let [s' (send-event s {:event/type :shows/seek :show-id u :beat 4.0})]
        (is (= 4.0 (get-in (intent s' ku) [:seek :beat])))
        (is (uuid? (get-in (intent s' ku) [:seek :id])))
        (is (= (:run (intent s ku)) (:run (intent s' ku))) "the same run")))
    (testing "paused: it seeks too"
      (let [s' (-> s (send-event {:event/type :shows/toggle-play}) (send-event {:event/type :shows/seek :beat 2.0}))]
        (is (= 2.0 (get-in (intent s' ku) [:seek :beat])))))
    (testing "past its 8 beats: to 8, and a paused one stays paused; before 0: to 0"
      (let [paused (send-event s {:event/type :shows/toggle-play})]
        (is (= [8.0 true] ((juxt (comp :beat :seek) :paused?) (intent (send-event paused {:event/type :shows/seek :beat 20.0}) ku))))
        (is (= 8.0 (get-in (intent (send-event s {:event/type :shows/seek :beat 20.0}) ku) [:seek :beat])))
        (is (= 0.0 (get-in (intent (send-event s {:event/type :shows/seek :beat -1.0}) ku) [:seek :beat])))))
    (testing "a release for a show no longer played by hand, stopped, or no beat: nothing"
      (is (= {:state s} (handle s {:event/type :shows/seek :show-id v :beat 4.0})))
      (let [stopped (send-event s {:event/type :shows/stop})]
        (is (= {:state stopped} (handle stopped {:event/type :shows/seek :show-id u :beat 4.0}))))
      (is (= {:state s} (handle s {:event/type :shows/seek :show-id u}))))))

(deftest transport-events-are-routed-test
  (doseq [type [:shows/toggle-play :shows/seek :shows/next :shows/previous]]
    (let [s (base)]
      (is (contains? (shows-handlers/handle {:event/type type :state s}) :state) (str type))
      (is (contains? (handlers/handle-event {:event/type type :state s}) :state)
          (str type " is routed to the shows handler")))))

(deftest set-sync-from-row-uses-selection-test
  (let [s0 (-> (tc-state {sa (tc-show "A" ca 0.0 600.0)
                          sb (tc-show "B" cb 300.0 600.0)
                          sc (tc-show "C" cc 600.0 600.0)})
               (assoc-in [:ui :shows :selected] #{sa sb}))
        on-ids (fn [result] (set (filter #(= :mtc (chase-of (:state result) %)) [sa sb sc])))]
    (testing "the row menu on a selected row: the visible selection"
      (let [result (pipeline {:event/type :shows/set-sync :from-row sb :sync :mtc :state s0})]
        (is (= #{sa sb} (on-ids result)))
        (is (= "Sync to Timecode" (history/undo-label (:history (:state result)))))))
    (testing "on a row outside the selection: that row"
      (is (= #{sc} (on-ids (pipeline {:event/type :shows/set-sync :from-row sc :sync :mtc :state s0})))))
    (testing "a selected row the search hides is left out"
      (let [hidden (assoc-in s0 [:ui :shows :query] "B")]
        (is (= #{sb} (on-ids (pipeline {:event/type :shows/set-sync :from-row sb :sync :mtc :state hidden}))))))
    (testing ":from-selection, and Disable for the selection"
      (let [s1 (:state (pipeline {:event/type :shows/set-sync :from-selection true :sync :mtc :state s0}))
            s2 (:state (pipeline {:event/type :shows/set-sync :from-row sa :sync nil :state s1}))]
        (is (= #{sa sb} (on-ids {:state s1})))
        (is (= #{} (on-ids {:state s2})))
        (is (= "Sync Off" (history/undo-label (:history s2))))))))

(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})

(defn- cdj-show
  [title clip-id tc-start beats & {:as extra}]
  (merge (tc-show title clip-id tc-start beats) {:show/track strobe} extra))

(defn- set-sync [state ids sync]
  (pipeline {:event/type :shows/set-sync :show-ids ids :sync sync :state state}))

(deftest set-sync-test
  (testing "CDJ: on, one undo step, Sync to CDJ; versioned for the chase"
    (let [s0 (tc-state {sa (cdj-show "A" ca 0.0 600.0)})
          result (set-sync s0 #{sa} :djlink)
          s1 (:state result)]
      (is (= :djlink (chase-of s1 sa)))
      (is (not (contains? result :dispatch-later)) "no notice")
      (is (= 1 (pipeline/undo-depth s1)))
      (is (= "Sync to CDJ" (history/undo-label (:history s1))))
      (is (number? (get-in s1 [:playback :chase-sources :cells (shows/play-key sa)])))
      (testing "; then Timecode, then Off"
        (let [s2 (:state (set-sync s1 #{sa} :mtc))
              s3 (:state (set-sync s2 #{sa} nil))]
          (is (= [:mtc nil] [(chase-of s2 sa) (chase-of s3 sa)]))
          (is (= ["Sync to Timecode" "Sync Off"] [(history/undo-label (:history s2)) (history/undo-label (:history s3))]))
          (is (= 3 (pipeline/undo-depth s3)))
          (is (= :djlink (chase-of (pipeline/run-event s2 {:event/type :edit/undo}) sa)) "undo goes back to CDJ")))))
  (testing "CDJ refusals: no track, no BPM, empty; no undo step"
    (let [refused (fn [show]
                    (let [s0 (tc-state {sa show})
                          result (set-sync s0 #{sa} :djlink)]
                      (is (nil? (chase-of (:state result) sa)))
                      (is (not (contains? result :history/description)))
                      (get-in result [:state :ui :notice :text])))]
      (is (= "'A' needs a track. Import it from rekordbox first." (refused (tc-show "A" ca 0.0 600.0))))
      (is (= "'A' needs a BPM to follow the CDJs" (refused (dissoc (cdj-show "A" ca 0.0 600.0) :timeline/tempo-bpm))))
      (is (= "'A' is empty" (refused (assoc (cdj-show "A" ca 0.0 600.0) :items []))))))
  (testing "several: those that pass go on, the rest named in one notice"
    (let [s0 (tc-state {sa (cdj-show "A" ca 0.0 600.0)
                        sb (tc-show "B" cb 0.0 600.0)
                        sc (dissoc (cdj-show "C" cc 0.0 8.0) :timeline/tempo-bpm)})
          result (set-sync s0 #{sa sb sc} :djlink)]
      (is (= [:djlink nil nil] (map #(chase-of (:state result) %) [sa sb sc])))
      (is (= "2 shows not enabled: 'B' (needs a track), 'C' (needs a BPM)" (get-in result [:state :ui :notice :text])))
      (is (= "Sync to CDJ" (history/undo-label (get-in result [:state :history]))))))
  (testing "CDJ shows take no part in the timecode overlap rule"
    (let [s0 (tc-state {sa (assoc (cdj-show "A" ca 0.0 600.0) :timeline/chase :djlink)
                        sb (tc-show "B" cb 100.0 600.0)})
          s1 (:state (set-sync s0 #{sb} :mtc))]
      (is (= [:djlink :mtc] [(chase-of s1 sa) (chase-of s1 sb)]) "B follows timecode over A's range")
      (let [s2 (:state (set-sync s1 #{sa} :mtc))]
        (is (= :djlink (chase-of s2 sa)) "but A can't then follow timecode there")
        (is (= "'A' overlaps 'B' (00:01:40:00–00:06:40:00)" (get-in s2 [:ui :notice :text]))))))
  (testing "Off turns off either"
    (let [s0 (tc-state {sa (assoc (cdj-show "A" ca 0.0 600.0) :timeline/chase :djlink)
                        sb (on (tc-show "B" cb 300.0 600.0))})]
      (is (= [nil nil] (map #(chase-of (:state (set-sync s0 #{sa sb} nil)) %) [sa sb])))))
  (testing "targets: :show-id, :from-row, :from-selection"
    (let [s0 (-> (tc-state {sa (cdj-show "A" ca 0.0 600.0) sb (cdj-show "B" cb 0.0 600.0)})
                 (assoc-in [:ui :shows :selected] #{sa sb}))]
      (is (= :djlink (chase-of (:state (handle s0 {:event/type :shows/set-sync :show-id sa :sync :djlink})) sa)))
      (is (= #{sa sb} (set (filter #(= :djlink (chase-of (:state (pipeline {:event/type :shows/set-sync :from-row sa :sync :djlink :state s0})) %))
                                   [sa sb]))))
      (is (= #{sa sb} (set (filter #(= :djlink (chase-of (:state (pipeline {:event/type :shows/set-sync :from-selection true :sync :djlink :state s0})) %))
                                   [sa sb]))))))
  (testing "already so, a missing show, an unknown sync: nothing"
    (let [s0 (tc-state {sa (assoc (cdj-show "A" ca 0.0 600.0) :timeline/chase :djlink) sb (tc-show "B" cb 0.0 600.0)})]
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sa} :sync :djlink})))
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sb} :sync nil})))
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sc} :sync :djlink})))
      (is (= {:state s0} (handle s0 {:event/type :shows/set-sync :show-ids #{sb} :sync :osc}))))))

(deftest djlink-show-not-playable-by-hand-test
  (let [ku (shows/play-key u)
        kv (shows/play-key v)
        cdj (assoc a-show :timeline/chase :djlink :show/track strobe)]
    (testing ":shows/play is refused, with the CDJ sentence"
      (let [s (with-shows (play-state) {u a-show v cdj})
            result (handle s {:event/type :shows/play :show-id v})]
        (is (= "Follows the CDJs. Set Sync to Off to play it by hand." (get-in result [:state :ui :notice :text])))
        (is (= (:playback s) (get-in result [:state :playback])))))
    (testing "the transport leaves it alone: ⏯ ⏹ seek ⏭ ⏮"
      (let [s (-> (with-shows (play-state) {u cdj v a-show})
                  (assoc-in [:ui :shows :manual] u)
                  (assoc-in [:playback :active-cues ku] {:chasing? true :timeline? true :chase-id [:d ku 0 nil 1]}))]
        (doseq [event [{:event/type :shows/toggle-play} {:event/type :shows/stop}
                       {:event/type :shows/seek :show-id u :beat 4.0} {:event/type :shows/next}]]
          (is (= {:state s} (handle s event)) (str (:event/type event))))))
    (testing "⏯ with nothing played by hand skips it"
      (let [s (with-shows (play-state) {u cdj v a-show})]
        (is (= v (manual (send-event s {:event/type :shows/toggle-play}))))))
    (testing "the editor's transport ignores it (unless-chasing)"
      (let [s (with-shows (play-state) {u cdj})]
        (is (= {:state s} (handle s {:event/type :timeline/play :show-id u})))
        (is (nil? (intent (send-event s {:event/type :timeline/toggle-play :show-id u}) ku)))))
    (testing "a trigger's toggle: stopped for the episode, then follows again (B7)"
      (let [episode [:d ku 0 nil 1]
            s (-> (with-shows (play-state) {u cdj})
                  (assoc-in [:playback :active-cues ku] {:chasing? true :timeline? true :chase-id episode}))
            held (send-event s {:event/type :shows/toggle-run :show-id u})
            again (send-event held {:event/type :shows/toggle-run :show-id u})]
        (is (= episode (get-in held [:playback :chase-stopped ku])))
        (is (nil? (intent held ku)))
        (is (not (contains? (get-in again [:playback :chase-stopped]) ku)))
        (is (nil? (intent again ku)) "the clock takes it over")
        (is (= s (send-event s {:event/type :shows/toggle-run :show-id kv})) "none for a missing show")
        (is (nil? (intent (send-event (with-shows (play-state) {u cdj}) {:event/type :shows/toggle-run :show-id u}) ku))
            "not driven: left alone, the deck starts it")))))

(deftest djlink-turned-off-after-edit-test
  (let [s0 (tc-state {sa (assoc (cdj-show "A" ca 0.0 600.0) :timeline/chase :djlink)})]
    (testing "unlocking the tempo turns CDJ sync off, with a notice, in the edit's step"
      (let [s1 (:state (pipeline {:event/type :timeline/apply-op :show-id sa :op {:op :set-tempo :bpm nil} :state s0}))]
        (is (nil? (chase-of s1 sa)))
        (is (= "CDJ sync off for 'A': it needs a BPM" (get-in s1 [:ui :notice :text])))
        (is (= "Set Timeline Tempo" (history/undo-label (:history s1))))
        (is (= :djlink (chase-of (pipeline/run-event s1 {:event/type :edit/undo}) sa)) "undo brings it back")))
    (testing "losing the track too"
      (let [drop-track (fn [{:keys [state]}] {:state (update-in state [:chains :shows sa] dissoc :show/track)})
            s1 (:state ((timeline-handlers/wrap-normalize-timelines drop-track) {:event/type :test/edit :state s0}))]
        (is (nil? (chase-of s1 sa)))
        (is (= "CDJ sync off for 'A': it needs a track" (get-in s1 [:ui :notice :text])))))
    (testing "a mix of both kinds"
      (let [s0 (tc-state {sa (assoc (cdj-show "A" ca 0.0 600.0) :timeline/chase :djlink)
                          sb (on (tc-show "B" cb 300.0 600.0))})
            unlock (fn [{:keys [state]}] {:state (reduce #(update-in %1 [:chains :shows %2] dissoc :timeline/tempo-bpm) state [sa sb])})
            s1 (:state ((timeline-handlers/wrap-normalize-timelines unlock) {:event/type :test/edit :state s0}))]
        (is (= [nil nil] (map #(chase-of s1 %) [sa sb])))
        (is (= "Sync off for 2 shows: 'B' (needs a BPM), 'A' (needs a BPM)" (get-in s1 [:ui :notice :text])))))))

(deftest duplicate-keeps-takes-consistent-test
  (let [recorded (clojure.edn/read-string (slurp "test-resources/recorded-shows/recorded-show.edn"))
        [id show] (first recorded)
        s0 (assoc-in (with-shows (base) recorded) [:ui :shows :selected] #{id})
        s1 (pipeline/run-event s0 {:event/type :shows/duplicate :from-row id})
        [_ copy] (first (dissoc (get-in s1 [:chains :shows]) id))
        takes (model/takes-by-track (:tracks copy))]
    (is (some? copy))
    (is (empty? (set/intersection (uuids show) (set (remove (comp #{(.getMostSignificantBits (tg/cid 0 0)) (.getMostSignificantBits (tg/fid 0 0))} #(.getMostSignificantBits ^java.util.UUID %))
                                                           (disj (uuids copy) #uuid "00000000-0000-4000-8000-0000000000e1")))))
        "new ids throughout, but the recording session's and the grid cues and effect cells the takes name")
    (is (identical? copy (model/normalize-timeline-cue copy)) "normal form: every reference followed its take and item")
    (is (= (count (filter :take-id (:items show))) (count (filter :take-id (:items copy)))) "every lane item stays on a lane")
    (doseq [item (:items copy) :when (:take/source item)]
      (let [{:keys [take-id item-id]} (:take/source item)]
        (is (some #(= take-id (:id %)) (get takes (:track-id item))))
        (is (some #(and (= item-id (:id %)) (= take-id (:take-id %))) (:items copy)) "its source, copied too")))))

(deftest turning-on-a-show-whose-start-cant-be-read-is-refused-saying-why-test
  (testing "one, then two"
    (let [s0 (tc-state {sc (tc-show "C" cc "1:00" 8.0)})
          s1 (:state (set-tc s0 #{sc} true))]
      (is (nil? (chase-of s1 sc)))
      (is (= "'C' has a timecode start that can't be read" (get-in s1 [:ui :notice :text]))))
    (let [s0 (tc-state {sb (tc-show "B" cb ##NaN 8.0)
                        sc (dissoc (tc-show "C" cc 0.0 8.0) :timeline/tempo-bpm)})]
      (is (= "2 shows not enabled: 'B' (its timecode start can't be read), 'C' (needs a BPM)"
             (get-in (set-tc s0 #{sb sc} true) [:state :ui :notice :text]))))))

(deftest a-follower-whose-start-cant-be-read-is-turned-off-saying-why-test
  (testing "a follower from a file: the next edit turns it off"
    (let [s0 (tc-state {sa (on (tc-show "A" ca "1:00" 600.0))
                        sb (on (tc-show "B" cb ##Inf 600.0))
                        sc (on (tc-show "C" cc 1200.0 8.0))})
          one (:state (pipeline {:event/type :timeline/set-name :show-id sa :name "A1" :state s0}))
          both (fn [{:keys [state]}]
                 {:state (-> state
                             (assoc-in [:chains :shows sa :name] "A2")
                             (assoc-in [:chains :shows sb :name] "B2"))})
          two (:state ((timeline-handlers/wrap-normalize-timelines both) {:event/type :test/edit :state s0}))]
      (is (= "Timecode off for 'A1': its timecode start can't be read" (get-in one [:ui :notice :text])))
      (is (= [nil :mtc] [(chase-of one sa) (chase-of one sb)]))
      (is (= "Timecode off for 2 shows: 'A2' (its timecode start can't be read), 'B2' (its timecode start can't be read)"
             (get-in two [:ui :notice :text]))))))
