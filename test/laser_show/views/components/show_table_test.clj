(ns laser-show.views.components.show-table-test
  "The Shows table's columns, its edit field's keys, and the Sync and status cells of
   CDJ shows, as their cell factories describe them (clicking is
   shows-cdj-views-test's)."
  (:require [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.show-table :as show-table]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene Parent Scene]
           [javafx.scene.control TableView TextField]))

(deftest columns-and-ids-test
  (let [descs show-table/column-descs]
    (is (= #{"shows-col-status" "shows-col-sync" "shows-col-title" "shows-col-artist" "shows-col-album"
             "shows-col-bpm" "shows-col-key" "shows-col-genre" "shows-col-duration" "shows-col-tc-start"
             "shows-col-tc-end"}
           (set (map :id (vals descs)))))
    (is (= "shows-col-tc-start" (show-table/column-id :tc-start)))
    (is (false? (:sortable (:status descs))) "▶ isn't sortable")
    (is (every? true? (map :sortable (vals (dissoc descs :status)))))
    (is (every? #(= identity (:cell-value-factory %)) (vals descs)) "each cell gets its whole row")))

(def ^:private id #uuid "00000000-0000-0000-0000-0000000000a1")

(deftest row-menu-acts-from-its-row-test
  (let [menu (desc/render (desc/context (desc/starter-state)) {:fx/type @#'show-table/row-menu :show-id id})
        event (into {} (map (juxt :text :on-action)) (:items menu))]
    (is (= {:event/type :shows/request-delete :from-row id} (event "Delete…")))
    (is (= {:event/type :shows/set-sync :from-row id :sync :djlink} (event "Sync: CDJ")))))

(defn- table-state []
  (-> (domains/build-initial-state)
      (assoc-in [:chains :shows] {id {:name "Strobe" :editor-type :timeline :show/info {:artist "deadmau5"}
                                      :timeline/tempo-bpm 128.0 :tracks [] :items []}})
      (assoc-in [:ui :shows :editing] {:show-id id :column :artist :draft "deadmau5" :invalid? false})))

(defn- lay-out! [^Parent root]
  (.applyCss root)
  (.layout root))

(deftest draft-keystrokes-run-one-body-test
  (let [ran (atom [])
        call-context-fn @#'lifecycle/call-context-fn]
    (with-redefs-fn {#'lifecycle/call-context-fn (fn [context desc]
                                                    (swap! ran conj (harness/type-name (:fx/type desc)))
                                                    (call-context-fn context desc))}
      (fn []
        (harness/on-fx
         (fn []
           (let [ctx (volatile! (fx/create-context (table-state) state/cache-factory))
                 desc {:fx/type :v-box :pref-width 900 :pref-height 300
                       :children [{:fx/type show-table/show-table}]}
                 component (volatile! (fx/create-component desc (harness/opts @ctx)))
                 root (fx/instance @component)
                 _ (Scene. root 900 300)
                 field #(some (fn [n] (when (and (instance? TextField n) (= "shows-edit-field" (.getId n))) n))
                              (harness/nodes root))
                 type! (fn [text]
                         (reset! ran [])
                         (vswap! ctx fx/swap-context assoc-in [:ui :shows :editing :draft] text)
                         (vswap! component fx/advance-component desc (harness/opts @ctx))
                         (lay-out! root)
                         (frequencies @ran))]
             (try
               (lay-out! root)
               (testing "the edited cell holds the field, with the draft"
                 (is (some? (field)))
                 (is (= "deadmau5" (.getText ^TextField (field))))
                 (is (instance? TableView (.lookup root "#shows-table"))))
               (testing "a keystroke runs the edit field's body, and no other"
                 (let [runs (type! "deadmau5Z")]
                   (is (= {"laser-show.views.components.show-table/edit-field" 1} runs) (pr-str runs))
                   (is (= "deadmau5Z" (.getText ^TextField (field))) "an unfocused field shows the draft")))
               (finally (fx/delete-component @component (harness/opts @ctx)))))))))))

(deftest a-timecode-start-that-isnt-a-number-shows-a-muted-dash-test
  (is (= ["—" "shows-cell-muted"] (#'show-table/shown :tc-start {:tc-start-s nil :fps 30}))
      "tc/tc-start gives nil for a start that isn't finite, as :tc-end shows none")
  (is (= "shows-cell-mono" (second (#'show-table/shown :tc-start {:tc-start-s 0.0 :fps 30})))))

(def ^:private off-id #uuid "00000000-0000-0000-0000-0000000007a1")
(def ^:private tc-id #uuid "00000000-0000-0000-0000-0000000007a2")
(def ^:private cdj-id #uuid "00000000-0000-0000-0000-0000000007a3")
(def ^:private bare-id #uuid "00000000-0000-0000-0000-0000000007a4")

(def ^:private strobe-track
  {:title "Strobe (Original Mix)" :artist "deadmau5" :duration-ms 637000})

(defn- sync-show
  [title & {:as more}]
  (let [track (random-uuid)]
    (merge {:name title
            :editor-type :timeline
            :timeline/tempo-bpm 120.0
            :tracks [{:id track :type :track :name "Track 1" :collapsed? false}]
            :items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :effects []
                     :track-id track :timeline/start 0.0 :timeline/duration 64.0}]}
           more)))

(defn- sync-library-state
  []
  (assoc-in (desc/starter-state) [:chains :shows]
            {off-id (sync-show "Off show")
             tc-id (sync-show "TC show" :timeline/chase :mtc)
             cdj-id (sync-show "Strobe" :timeline/chase :djlink :show/track strobe-track :show/anchor-ms 1000.0)
             bare-id (sync-show "No track" :timeline/chase :djlink)}))

(defn- driven-by
  [state player show-id]
  (update-in state [:backend :djlink] merge
             {:state :online
              :decks {player {:player player :loaded? true :track strobe-track :show-id show-id
                              :playing? true :master? true :on-air? true
                              :caps {:precise? true :metadata? true :beats? true}}}
              :driving player}))

(defn- table-cell
  [state column show-id]
  (let [describe (get-in show-table/column-descs [column :cell-factory :describe])]
    (desc/render (desc/context state) (:graphic (describe {:id show-id})))))

(defn- selected-syncs
  [tree]
  (into #{} (keep #(when (:value %) (last (:address %)))) (desc/components tree applied-value/applied-control)))

(deftest sync-column-shows-each-source-test
  (let [s0 (sync-library-state)]
    (testing "each show's own segment is selected, and only it"
      (doseq [[id sync] [[off-id :off] [tc-id :mtc] [cdj-id :djlink] [bare-id :djlink]]]
        (is (= #{sync} (selected-syncs (table-cell s0 :sync id))) (str id))))
    (testing "a CDJ show without a track: ⚠ Needs a track"
      (let [tree (table-cell s0 :sync bare-id)]
        (is (= "⚠" (:text (desc/by-id tree (str "shows-cdj-problem-" bare-id)))))
        (is (str/starts-with? (desc/tooltip tree (str "shows-cdj-problem-" bare-id)) "Needs a track"))
        (is (nil? (desc/by-id tree (str "shows-tc-problem-" bare-id))) "no timecode reason for a CDJ show")))
    (testing "a CDJ show with a track and a BPM has no ⚠"
      (let [tree (table-cell s0 :sync cdj-id)]
        (is (nil? (desc/by-id tree (str "shows-cdj-problem-" cdj-id))))
        (is (nil? (desc/by-id tree (str "shows-tc-problem-" cdj-id))))))
    (testing "while deck 2 plays its track: CDJ 2"
      (is (nil? (desc/by-id (table-cell s0 :status cdj-id) (str "shows-status-" cdj-id))))
      (let [tree (table-cell (driven-by s0 2 cdj-id) :status cdj-id)]
        (is (= "CDJ 2" (:text (desc/by-id tree (str "shows-status-" cdj-id)))))
        (is (contains? (desc/style-classes tree (str "shows-status-" cdj-id)) "running"))))
    (testing "another deck drives another show: the chip goes"
      (let [s (driven-by s0 3 off-id)]
        (is (nil? (desc/by-id (table-cell s :status cdj-id) (str "shows-status-" cdj-id))))
        (is (nil? (desc/by-id (table-cell s :status off-id) (str "shows-status-" off-id))) "an Off show isn't the CDJs'")))))
