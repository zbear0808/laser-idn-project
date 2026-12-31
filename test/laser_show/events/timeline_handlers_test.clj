(ns laser-show.events.timeline-handlers-test
  (:require [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.effects.shape]
            [laser-show.animation.presets :as presets]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.state.domains :refer [build-initial-state]]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.editor-defaults :as editor-defaults]
            [laser-show.timeline.hits :as hits]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]
            [laser-show.test-support.pipeline :as pipeline]))

(def base-state
  (build-initial-state))

(def u #uuid "00000000-0000-0000-0000-00000000e001")
(def u2 #uuid "00000000-0000-0000-0000-00000000e002")

(defn- show-state
  ([cue] (show-state base-state cue))
  ([state cue] (assoc-in state [:chains :shows u] cue)))

(defn- show-of [s] (get-in s [:chains :shows u]))
(defn- empty-show [] (model/normalize-timeline-cue {:editor-type :timeline :items []}))

(defn- run [state event]
  (timeline-handlers/handle (assoc event :show-id u :state state)))

(deftest ui-state-is-per-show-test
  (let [s0 (-> base-state
               (assoc-in [:chains :shows] {u (empty-show) u2 (empty-show)})
               (assoc-in [:ui :timeline-editor u] {:selection #{:x} :cursor-beat 8.0 :zoom-x 80.0})
               (assoc-in [:list-ui [:timeline-tracks u]] {:selected-ids #{:t}}))
        s1 (:state (timeline-handlers/handle {:event/type :timeline/set-cursor-beat :show-id u2 :beat 4.0 :state s0}))
        s2 (:state (timeline-handlers/handle {:event/type :timeline/select-items :show-id u2 :ids [:y] :state s1}))]
    (testing "editing another show's view leaves this one alone"
      (is (= {:selection #{:x} :cursor-beat 8.0 :zoom-x 80.0} (get-in s2 [:ui :timeline-editor u])))
      (is (= {:cursor-beat 4.0 :selection #{:y}} (get-in s2 [:ui :timeline-editor u2])))
      (is (= {:selected-ids #{:t}} (get-in s2 [:list-ui [:timeline-tracks u]]))))))

(deftest event-show-fallback-test
  (let [s0 (-> base-state
               (assoc-in [:chains :shows] {u (empty-show) u2 (empty-show)})
               (assoc-in [:ui :timeline-editor] {u {:selection #{:a}} u2 {:selection #{:b}}}))
        clear (fn [dialog event]
                (let [s (assoc-in s0 [:ui :dialogs :timeline-cue-editor] dialog)]
                  [s (:state (timeline-handlers/handle (merge {:event/type :timeline/clear-selection :state s} event)))]))
        cleared (fn [s] (set (keep (fn [[id v]] (when (empty? (:selection v)) id)) (get-in s [:ui :timeline-editor]))))]
    (testing "the event's show wins over the dialog's"
      (is (= #{u} (cleared (second (clear {:open? true :show-id u2} {:show-id u}))))))
    (testing "no show: the dialog's"
      (is (= #{u2} (cleared (second (clear {:open? true :show-id u2} {}))))))
    (testing "no show and no dialog's: nothing changes"
      (let [[s s'] (clear {:open? false} {})]
        (is (identical? s s'))))
    (testing ":col :row (an old caller) are ignored, never a path"
      (let [[_ s'] (clear {:open? true :show-id u2} {:col 0 :row 0})]
        (is (= #{u2} (cleared s')))
        (is (nil? (get-in s' [:ui :timeline-editor [0 0]])))))))

(deftest time-commands-take-the-time-selection-test
  (let [s0 (-> (show-state {:editor-type :timeline
                            :tracks [{:id :t :type :track}]
                            :items [{:id :c :type :preset :preset-id :circle :track-id :t
                                     :timeline/start 8.0 :timeline/duration 4.0}]})
               (assoc-in [:ui :timeline-editor u :time-selection] {:from 1.0 :to 4.0 :lanes [{:track :t}]}))
        start-after #(get-in (show-of (:state (run s0 {:event/type %}))) [:items 0 :timeline/start])]
    (is (= 11.0 (start-after :timeline/insert-silence)))
    (is (= 5.0 (start-after :timeline/delete-time)))
    (testing "Paste Time lands on the grid, as Paste does, wherever a ruler click left the cursor"
      (let [pasted (-> (assoc-in s0 [:ui :timeline-editor u :time-selection] {:from 8.0 :to 12.0 :lanes [{:track :t}]})
                       (run {:event/type :timeline/copy-time})
                       :state
                       (assoc-in [:ui :timeline-editor u :cursor-beat] 8.1)
                       (assoc-in [:ui :timeline-prefs :snap] {:enabled? true :value 1.0})
                       (run {:event/type :timeline/paste-time}))]
        (is (= [8.0 12.0] (sort (map :timeline/start (:items (show-of (:state pasted)))))) "the clip at 8 moved whole, not cut")))))

(deftest add-track-does-not-stamp-target-test
  (let [s0 (show-state {:target :front :tracks [] :items []})
        tracks (fn [ev] (:tracks (show-of (:state (run s0 ev)))))]
    (is (not (contains? (last (tracks {:event/type :timeline/add-track})) :target)) "a new track inherits")
    (is (not (contains? (last (tracks {:event/type :timeline/add-folder})) :target)))
    (is (= :back (:target (last (tracks {:event/type :timeline/add-track :target :back})))))
    (is (= [:auto/left :auto/right] (:target (last (tracks {:event/type :timeline/add-folder :target [:auto/right :auto/left]})))))))

(deftest set-track-and-clip-target-test
  (let [s0 (show-state {:editor-type :timeline
                        :tracks [{:id :f :type :group :items [{:id :t :type :track}]}]
                        :items [{:id :c :type :preset :preset-id :circle :track-id :t :timeline/start 0.0 :timeline/duration 4.0}]})
        r1 (run s0 {:event/type :timeline/set-track-target :track-id :f :target :auto/center})
        r2 (run (:state r1) {:event/type :timeline/set-clip-target :clip-ids #{:c} :target [:graphics :auto/left]})
        cue #(show-of (:state %))]
    (is (= :auto/center (get-in (cue r1) [:tracks 0 :target])))
    (is (= "Change Track Target" (:history/description r1)))
    (is (= [:graphics :auto/left] (get-in (cue r2) [:items 0 :target])))
    (is (= "Change Clip Target" (:history/description r2)))
    (let [r3 (run (:state r2) {:event/type :timeline/set-clip-target :clip-ids #{:c} :target nil})]
      (is (not (contains? (get-in (cue r3) [:items 0]) :target)) "nil: it inherits again"))))

(deftest set-cue-target-test
  (let [s0 (show-state (assoc (empty-show) :name "Intro"))
        r1 (run s0 {:event/type :timeline/set-cue-target :target :auto/left})
        r2 (run (:state r1) {:event/type :timeline/set-cue-target :target :inherit})
        r3 (run (:state r1) {:event/type :timeline/set-cue-target :target nil})]
    (is (= :auto/left (:target (show-of (:state r1)))))
    (is (= "Change Show Target" (:history/description r1)))
    (is (not (contains? (show-of (:state r2)) :target)) ":inherit clears it")
    (is (not (contains? (show-of (:state r3)) :target)) "nil clears it")
    (is (identical? s0 (:state (run s0 {:event/type :timeline/set-cue-target :target :inherit})))
        "clearing what isn't set changes nothing")
    (testing "the show lock refuses it"
      (is (contains? show-lock/blocked-events :timeline/set-cue-target)))))

(deftest set-name-clears-editing-flag-test
  (let [s0 (-> (show-state (assoc (empty-show) :name "Intro"))
               (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u :editing-name? true}))
        named (:state (run s0 {:event/type :timeline/set-name :name "Outro"}))
        cleared (:state (run s0 {:event/type :timeline/set-name :name ""}))]
    (is (= "Outro" (:name (show-of named))))
    (is (false? (get-in named [:ui :dialogs :timeline-cue-editor :editing-name?])))
    (is (not (contains? (show-of cleared) :name)) "\"\" removes the name")
    (is (false? (get-in cleared [:ui :dialogs :timeline-cue-editor :editing-name?])))
    (testing "a missing show: unchanged"
      (let [s (update-in s0 [:chains :shows] dissoc u)]
        (is (= {:state s} (run s {:event/type :timeline/set-name :name "X"})))))
    (testing "the undo label"
      (let [s1 (:state (events/handle-event-pipeline (assoc {:event/type :timeline/set-name :show-id u :name "Outro"}
                                                            :state (assoc s0 :history {:undo-stack [] :redo-stack [] :transaction nil}))))]
        (is (= "Rename Show" (history/undo-label (:history s1))))))))

(deftest handle-add-preset-to-track-test
  (testing "adds preset at cursor-beat on resolved leaf track"
    (let [add-res (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :circle})
          items (:items (show-of (:state add-res)))
          added (first items)]
      (is (= 1 (count items)))
      (is (= :circle (:preset-id added)))
      (is (some? (:track-id added)))
      (is (= 0.0 (:timeline/start added)))
      (is (= 4.0 (:timeline/duration added)))
      (is (= 4.0 (get-in add-res [:state :ui :timeline-editor u :cursor-beat])))
      (is (= #{(:id added)} (get-in add-res [:state :ui :timeline-editor u :selection])))
      (is (= #{(:track-id added)} (get-in add-res [:state :list-ui [:timeline-tracks u] :selected-ids])))))

  (testing "advances cursor beat for successive additions"
    (let [s1 (:state (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :circle}))
          s2 (:state (run s1 {:event/type :timeline/add-preset-to-track :item-id :square}))
          items (:items (show-of s2))]
      (is (= 2 (count items)))
      (is (= 0.0 (:timeline/start (first items))))
      (is (= 4.0 (:timeline/start (second items))))
      (is (= 8.0 (get-in s2 [:ui :timeline-editor u :cursor-beat]))))))

(deftest handle-select-track-test
  (testing "sets selected-ids and last-selected-id in canonical list-ui state"
    (let [track-id (random-uuid)
          result (run (show-state (empty-show)) {:event/type :timeline/select-track :track-id track-id})
          ui-state (get-in result [:state :list-ui [:timeline-tracks u]])]
      (is (= #{track-id} (:selected-ids ui-state)))
      (is (= track-id (:last-selected-id ui-state))))))

(deftest handle-add-track-test
  (testing "appends track and selects it in canonical list-ui state"
    (let [result (run (show-state (empty-show)) {:event/type :timeline/add-track})
          tracks (:tracks (show-of (:state result)))
          new-track (last tracks)
          ui-state (get-in result [:state :list-ui [:timeline-tracks u]])]
      (is (seq tracks))
      (is (= #{(:id new-track)} (:selected-ids ui-state)))
      (is (= (:id new-track) (:last-selected-id ui-state))))))

(deftest handle-delete-selection-test
  (let [a (random-uuid) b (random-uuid) c (random-uuid)
        s0 (show-state {:items [{:id a :preset-id :circle}
                                {:id b :preset-id :square}
                                {:id c :preset-id :line}]})]
    (testing "removes only the selected clips and clears the selection"
      (let [s1 (assoc-in s0 [:ui :timeline-editor u :selection] #{a c})
            res (run s1 {:event/type :timeline/delete-selection})]
        (is (= [b] (mapv :id (:items (show-of (:state res))))))
        (is (= #{} (get-in res [:state :ui :timeline-editor u :selection])))
        (is (= "Delete 2 Clips" (:history/description res)))))

    (testing "is a no-op with an empty selection"
      (let [s1 (assoc-in s0 [:ui :timeline-editor u :selection] #{})
            res (run s1 {:event/type :timeline/delete-selection})]
        (is (identical? s1 (:state res)))))))

(deftest set-snap-from-the-combo-test
  (let [s0 (assoc-in base-state [:ui :timeline-prefs :snap] {:enabled? false :value 0.25})]
    (testing "the combo's item (:fx/event [label beats]) sets the value, leaving the magnet alone"
      (is (= {:enabled? false :value 0.5}
             (get-in (run s0 {:event/type :timeline/set-snap :fx/event ["1/8" 0.5]}) [:state :ui :timeline-prefs :snap]))))
    (testing "the checkbox's false turns the magnet off"
      (let [on (assoc-in s0 [:ui :timeline-prefs :snap :enabled?] true)]
        (is (false? (get-in (run on {:event/type :timeline/set-snap :fx/event false})
                            [:state :ui :timeline-prefs :snap :enabled?])))))
    (testing "the value it has already: nothing changes"
      (is (identical? s0 (:state (run s0 {:event/type :timeline/set-snap :fx/event ["1/16" 0.25]}))))
      (is (identical? s0 (:state (run s0 {:event/type :timeline/set-snap :value 0.25}))))
      (is (identical? s0 (:state (run s0 {:event/type :timeline/set-snap :fx/event false})))))
    (testing "what isn't an item, such as the nil a combo sends while its items change: nothing changes"
      (doseq [e [nil 0.5 ["1/8"] ["1/8" "0.5"] ["1/8" ##NaN]]]
        (is (identical? s0 (:state (run s0 {:event/type :timeline/set-snap :fx/event e}))) (pr-str e))))))

(deftest set-effect-enabled-to-its-value-changes-nothing-test
  (let [s0 (show-state {:editor-type :timeline
                        :tracks [{:id :t1 :type :track}]
                        :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true
                                 :timeline/start 0.0 :timeline/duration 4.0
                                 :effects [{:id :e0 :effect-id :scale :params {} :enabled? true}]}]})
        op (fn [on] {:event/type :timeline/set-effect-enabled :fx/event on
                     :op {:op :set-effect-enabled :clip-ids #{:c1} :effect-instance-ids #{:e0}}})]
    (testing "the card's check box set to the value it shows: no edit, no undo step"
      (let [res (run s0 (op true))]
        (is (identical? s0 (:state res)))
        (is (nil? (:history/description res)))))
    (testing "turned off: one edit"
      (let [res (run s0 (op false))]
        (is (false? (get-in (show-of (:state res)) [:items 0 :effects 0 :enabled?])))
        (is (= "Toggle Effect" (:history/description res)))))
    (testing "it only ever sets the switch, whatever op the event carries"
      (let [res (run s0 (assoc-in (op false) [:op :op] :remove-effect))]
        (is (= [false] (map :enabled? (get-in (show-of (:state res)) [:items 0 :effects]))))))))

(deftest set-tc-fps-from-the-combo-test
  (let [s0 (show-state (empty-show))
        s25 (show-state (assoc (empty-show) :timeline/tc-fps 25))
        fps (fn [e] {:event/type :timeline/set-tc-fps :fx/event e})]
    (testing "another frame rate: one edit"
      (let [res (run s0 (fps 25))]
        (is (= 25 (:timeline/tc-fps (show-of (:state res)))))
        (is (= "Set Timecode" (:history/description res)))))
    (testing "the rate the show has, the default included: no edit, no undo step"
      (doseq [[s e] [[s0 30] [s0 30.0] [s25 25] [s25 25.0]]]
        (let [res (run s (fps e))]
          (is (identical? s (:state res)) (pr-str e))
          (is (nil? (:history/description res))))))
    (testing "what isn't a frame rate, such as the nil a combo sends while its items change: no edit"
      (doseq [e [nil 48 "25" ##NaN]]
        (let [res (run s25 (fps e))]
          (is (identical? s25 (:state res)) (pr-str e))
          (is (nil? (:history/description res))))))))

(deftest loop-op-on-missing-loop-stays-disabled-test
  (let [s0 (show-state {:editor-type :timeline :items []})
        res (run s0 {:event/type :timeline/apply-op :op {:op :move-loop :delta 2.0}})]
    (is (false? (get-in (show-of (:state res)) [:loop :enabled?])))
    (is (== 2.0 (get-in (show-of (:state res)) [:loop :start])))))

(deftest shortening-a-show-trims-its-loop-test
  (let [clip (fn [id start] {:id id :type :preset :preset-id :circle :track-id :t :timeline/start start :timeline/duration 8.0})
        s0 (-> (show-state {:editor-type :timeline :tracks [{:id :t :type :track}]
                            :items [(clip :a 0.0) (clip :b 8.0)]
                            :loop {:enabled? true :start 8.0 :duration 6.0}})
               (history/mark-clean))
        pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :show-id u :state s))))
        op (fn [s o] (pipe s {:event/type :timeline/apply-op :op o}))
        loop-of #(:loop (show-of %))]
    (testing "the end handle drawn in to 12, inside the loop: the loop ends there too"
      (let [s (op s0 {:op :set-length :beats 12.0})]
        (is (= [12.0 {:enabled? true :start 8.0 :duration 4.0}] [(:timeline/length (show-of s)) (loop-of s)]))
        (testing "and one Undo puts both back"
          (let [undone (pipe s {:event/type :edit/undo})]
            (is (= (show-of s0) (show-of undone)))
            (is (= (show-of s) (show-of (pipe undone {:event/type :edit/redo}))) "Redo: both again")))
        (testing "lengthened again, the loop stays as it was trimmed"
          (is (= {:enabled? true :start 8.0 :duration 4.0} (loop-of (op s {:op :set-length :beats 20.0})))))))
    (testing "drawn in to the loop's start or before it: the loop is switched off, where it was"
      (doseq [beats [8.0 6.0]]
        (is (= {:enabled? false :start 8.0 :duration 6.0} (loop-of (op s0 {:op :set-length :beats beats}))) (str beats))))
    (testing "less than the shortest loop left inside: switched off too"
      (let [s (assoc-in s0 [:chains :shows u :loop :start] (- 12.0 (/ takes/min-clip-length 2.0)))]
        (is (false? (:enabled? (loop-of (op s {:op :set-length :beats 12.0})))))))
    (testing "the last clip deleted under the loop: the show ends at 8, and the loop is switched off"
      (let [s (op s0 {:op :delete-clips :clip-ids #{:b}})]
        (is (= 8.0 (model/effective-length (show-of s))))
        (is (= {:enabled? false :start 8.0 :duration 6.0} (loop-of s)))
        (is (= (show-of s0) (show-of (pipe s {:event/type :edit/undo}))) "one Undo"))
      (let [s (op (assoc-in s0 [:chains :shows u :loop] {:enabled? true :start 4.0 :duration 6.0})
                  {:op :delete-clips :clip-ids #{:b}})]
        (is (= {:enabled? true :start 4.0 :duration 4.0} (loop-of s)) "one that starts inside ends at 8")))
    (testing "a grid timeline (an older file's, in [:chains :cue-chains]) made shorter: its loop too"
      (let [cell (show-of s0)
            s (-> s0 (tg/with-cue [0 0] cell) (history/mark-clean))
            out (pipe s {:event/type :chain/set-items :domain :timeline-items :entity-key (tg/ck 0 0) :items [(clip :a 0.0)]})]
        (is (= {:enabled? false :start 8.0 :duration 6.0} (get-in out (tg/cue-path out [0 0] :loop))))))
    (testing "an edit that doesn't shorten the show leaves a loop inside it alone"
      (is (= (loop-of s0) (loop-of (op s0 {:op :set-length :beats 32.0})))))
    (testing "a file opened over it, another document, is as it was saved: its loop past its end too"
      (let [opened (-> s0
                       (assoc-in [:project :document-id] #uuid "00000000-0000-0000-0000-00000000d0c9")
                       (assoc-in [:chains :shows u :timeline/length] 4.0))
            wrapped ((timeline-handlers/wrap-normalize-timelines (fn [_] {:state opened})) {:event/type :file/opened :state s0})]
        (is (= {:enabled? true :start 8.0 :duration 6.0} (loop-of (:state wrapped))))))))

(deftest every-switched-on-loop-stays-inside-its-show-test
  (let [clip (fn [id start] {:id id :type :preset :preset-id :circle :track-id :t :timeline/start start :timeline/duration 8.0})
        show (fn [loop] (cond-> {:editor-type :timeline :tracks [{:id :t :type :track}] :items [(clip :a 0.0) (clip :b 8.0)]}
                          loop (assoc :loop loop)))
        at (fn [cue] (history/mark-clean (show-state cue)))
        pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :show-id u :state s))))
        op (fn [s o] (pipe s {:event/type :timeline/apply-op :op o}))
        loop-of #(:loop (show-of %))]
    (testing "the first Loop covers the show, or the time selected in its open editor"
      (let [bars-1-4 {:editor-type :timeline :tracks [{:id :t :type :track}]
                      :items [(clip :a 0.0) (assoc (clip :b 8.0) :timeline/duration 4.0) (assoc (clip :c 12.0) :timeline/duration 4.0)]}
            bars-64 (assoc bars-1-4 :timeline/length 256.0)
            time-selected (fn [s] (assoc-in s [:ui :timeline-editor u :time-selection] {:from 32.0 :to 48.0 :lanes [{:track :t}]}))
            editor (fn [s] (assoc-in s [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u}))
            toggled (fn [s] (loop-of (pipe s {:event/type :timeline/toggle-loop})))]
        (is (= {:enabled? true :start 0.0 :duration 256.0} (toggled (at bars-64))))
        (is (= {:enabled? true :start 0.0 :duration 16.0}
               (toggled (editor (assoc-in (at bars-1-4) [:ui :timeline-editor u :selection] #{:c}))))
            "a selected clip doesn't count")
        (is (= {:enabled? true :start 32.0 :duration 16.0} (toggled (editor (time-selected (at bars-64))))))
        (is (= {:enabled? true :start 0.0 :duration 256.0} (toggled (time-selected (at bars-64))))
            "a time selection left in a closed editor doesn't count")
        (is (= {:enabled? true :start 8.0 :duration 4.0}
               (toggled (editor (time-selected (at (assoc bars-64 :loop {:enabled? false :start 8.0 :duration 4.0}))))))
            "a show with a range keeps it")
        (let [bad (at (assoc bars-64 :loop {:enabled? true :start ##NaN :duration 4.0}))
              off (pipe bad {:event/type :timeline/toggle-loop})]
          (is (false? (:enabled? (loop-of off))) "an unreadable range that is on goes off")
          (is (= {:enabled? true :start 0.0 :duration 256.0} (toggled off)) "and then covers the show"))
        (testing "what Loop says it would turn on is what it turns on, fitted into the show"
          (let [selected (fn [from to] (assoc-in (editor (at bars-64)) [:ui :timeline-editor u :time-selection]
                                                 {:from from :to to :lanes [{:track :t}]}))
                saved (fn [show start duration] (at (assoc show :loop {:enabled? false :start start :duration duration})))]
            (doseq [[says s beats] [["time selected past the end" (selected 300.0 316.0) [240.0 256.0]]
                                    ["time selected across it" (selected 240.0 272.0) [240.0 256.0]]
                                    ["a range saved before the show was cut" (saved bars-1-4 32.0 16.0) [0.0 16.0]]
                                    ["a range inside it" (saved bars-64 32.0 16.0) [32.0 48.0]]
                                    ["an unreadable one, time selected" (assoc-in (selected 300.0 304.0) (conj (shows/show-path u) :loop)
                                                                                  {:enabled? false :start ##NaN :duration 4.0})
                                     [252.0 256.0]]]]
              (is (= beats (shows/loop-range s u) (model/loop-brace {:loop (toggled s)})) says))))))
    (testing "the first Loop on a 2-beat show"
      (let [s (pipe (at {:editor-type :timeline :tracks [{:id :t :type :track}] :items [] :timeline/length 2.0})
                    {:event/type :timeline/toggle-loop})]
        (is (= {:enabled? true :start 0.0 :duration 2.0} (loop-of s)))))
    (testing "Loop on fits a loop switched off past the end back inside, keeping its length"
      (let [off (op (at (show {:enabled? true :start 8.0 :duration 6.0})) {:op :set-length :beats 6.0})
            _ (is (= {:enabled? false :start 8.0 :duration 6.0} (loop-of off)))
            on (pipe off {:event/type :timeline/toggle-loop})]
        (is (= {:enabled? true :start 0.0 :duration 6.0} (loop-of on)))
        (is (= (loop-of off) (loop-of (pipe on {:event/type :edit/undo}))) "one Undo")))
    (testing "Loop on with a loop that starts inside ends it at the end"
      (is (= {:enabled? true :start 10.0 :duration 6.0}
             (loop-of (pipe (at (show {:enabled? false :start 10.0 :duration 8.0})) {:event/type :timeline/toggle-loop})))))
    (testing "a loop dragged past the end stops there, its length kept"
      (let [s0 (at (show {:enabled? true :start 8.0 :duration 6.0}))
            s (op s0 {:op :move-loop :delta 4.0})]
        (is (= {:enabled? true :start 10.0 :duration 6.0} (loop-of s)))
        (is (= (loop-of s0) (loop-of (pipe s {:event/type :edit/undo}))) "one Undo")
        (is (= {:enabled? false :start 10.0 :duration 6.0}
               (loop-of (op (at (show {:enabled? false :start 8.0 :duration 6.0})) {:op :move-loop :delta 4.0})))
            "a loop switched off too")))
    (testing "a loop's end trimmed past the show's end stops there"
      (is (= {:enabled? true :start 8.0 :duration 8.0}
             (loop-of (op (at (show {:enabled? true :start 8.0 :duration 6.0})) {:op :trim-loop-end :to 20.0})))))
    (testing "a show too short for any loop: Loop writes none"
      (is (nil? (loop-of (pipe (at {:editor-type :timeline :tracks [{:id :t :type :track}] :items []})
                               {:event/type :timeline/toggle-loop})))))
    (testing "a hand-made file's switched-on loop past its end fits in at its first edit"
      (is (= {:enabled? true :start 10.0 :duration 6.0}
             (loop-of (op (at (show {:enabled? true :start 20.0 :duration 6.0})) {:op :rename-track :track-id :t :name "Lasers"})))))))

(deftest update-tracks-deleting-track-deletes-its-clips-test
  (let [s0 (-> (show-state {:editor-type :timeline
                            :tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}
                                     {:id :t2 :type :track}]
                            :items [{:id :a :track-id :t1 :timeline/start 0.0 :timeline/duration 4.0}
                                    {:id :b :track-id :t2 :timeline/start 0.0 :timeline/duration 4.0}]})
               (assoc-in [:ui :timeline-editor u :selection] #{:a :b}))
        cue (fn [tracks]
              (:state (run s0 {:event/type :timeline/update-tracks :items tracks})))]
    (testing "deleting the folder deletes the clips of the track inside it"
      (let [s1 (cue [{:id :t2 :type :track}])]
        (is (= [:b] (mapv :id (:items (show-of s1)))))
        (is (= #{:b} (get-in s1 [:ui :timeline-editor u :selection])))))
    (testing "reordering or regrouping keeps every clip"
      (let [s1 (cue [{:id :t2 :type :track} {:id :t1 :type :track}])]
        (is (= [:a :b] (mapv :id (:items (show-of s1)))))))
    (testing "a show that isn't there isn't made (it was a cleared cell's)"
      (let [s (update-in s0 [:chains :shows] dissoc u)]
        (is (= {:state s} (run s {:event/type :timeline/update-tracks :items [{:id :t9 :type :track}]})))))))

(deftest apply-op-prunes-selection-test
  (let [s0 (-> (show-state {:editor-type :timeline
                            :tracks [{:id :t1 :type :track}]
                            :items [{:id :a :track-id :t1 :timeline/start 0.0 :timeline/duration 4.0}
                                    {:id :b :track-id :t1 :timeline/start 4.0 :timeline/duration 4.0}]})
               (assoc-in [:ui :timeline-editor u :selection] #{:a :b}))
        res (run s0 {:event/type :timeline/apply-op :op {:op :delete-clips :clip-ids #{:a}}})]
    (is (= [:b] (mapv :id (:items (show-of (:state res))))))
    (is (= #{:b} (get-in res [:state :ui :timeline-editor u :selection])))
    (is (= "Delete Clip" (:history/description res))))
  (testing "unknown ops change nothing"
    (let [s0 (show-state (empty-show))
          res (run s0 {:event/type :timeline/apply-op :op {:op :nope}})]
      (is (identical? s0 (:state res))))))

(def ^:private addressed-events
  [{:event/type :timeline/select-items :ids [:c1] :mode :replace}
   {:event/type :timeline/clear-selection}
   {:event/type :timeline/delete-selection}
   {:event/type :timeline/select-track :track-id :t1}
   {:event/type :timeline/set-cursor-beat :beat 4.0}
   {:event/type :timeline/nudge-selection :delta-beats 1.0}
   {:event/type :timeline/toggle-loop}
   {:event/type :timeline/apply-op :op {:op :set-tempo :bpm 128.0}}
   {:event/type :timeline/quantize-selection}
   {:event/type :timeline/apply-quantize-settings}
   {:event/type :timeline/update-tracks :items [{:id :t2 :type :track}] :history/description "Reorder Items"}
   {:event/type :timeline/add-track}
   {:event/type :timeline/add-folder}
   {:event/type :timeline/set-track-target :track-id :t1 :target :auto/left}
   {:event/type :timeline/set-clip-target :clip-ids #{:c1} :target :graphics}
   {:event/type :timeline/add-preset-to-track :item-id :square :track-id :t1 :start 8.25}
   {:event/type :timeline/add-effect-to-item :item-id :scale :target-item-ids #{:c1} :index 1 :select-target? true}
   {:event/type :timeline/play :from 3.0}
   {:event/type :timeline/toggle-play}
   {:event/type :timeline/stop}
   {:event/type :timeline/seek :beat 6.0}
   {:event/type :timeline/set-name :name "Intro"}
   {:event/type :timeline/set-cue-target :target :auto/left}
   {:event/type :timeline/select-range :track-id :t1 :start 0.0 :end 4.0}
   {:event/type :timeline/comp-range}
   {:event/type :timeline/swap-take :direction :next}
   {:event/type :timeline/comp-take-into-range :track-id :t1 :take-id :k1}
   {:event/type :timeline/audition-take :track-id :t1 :take-id :k1}])

(defn- a-show []
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track}]
   :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true :effects []
            :timeline/start 0.0 :timeline/duration 16.0}]})

(deftest edits-never-create-a-show-test
  (let [s0 (-> base-state
               (assoc-in [:chains :shows] {u2 (a-show)})
               (assoc-in [:ui :timeline-editor u :selection] #{:c1}))]
    (doseq [event addressed-events]
      (testing (str (:event/type event))
        (is (identical? s0 (:state (run s0 event))) "the handler")
        (is (identical? s0 (:state (events/handle-event-pipeline (assoc event :show-id u :state s0))))
            "the pipeline")))
    (testing "the open dialog's show, gone (undo removed it): nothing either"
      (let [s (assoc-in s0 [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u})]
        (doseq [event addressed-events]
          (is (identical? s (:state (timeline-handlers/handle (assoc event :state s)))) (str (:event/type event))))))))

(deftest no-handler-touches-cue-chains-test
  (let [grid-timeline (assoc (a-show) :timeline/chase :mtc)
        s0 (-> base-state
               (tg/set-cues {[0 0] grid-timeline})
               (assoc-in [:chains :shows] {u (a-show)})
               (assoc-in [:ui :timeline-editor u :selection] #{:c1})
               (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u}))
        ccs (get-in s0 [:chains :cue-chains])]
    (doseq [event addressed-events
            event [(assoc event :show-id u) (assoc event :col 0 :row 0)]]
      (testing (pr-str (select-keys event [:event/type :show-id :col]))
        (let [s1 (:state (events/handle-event-pipeline (assoc event :state s0)))]
          (is (identical? ccs (get-in s1 [:chains :cue-chains])))
          (is (nil? (get-in s1 [:ui :timeline-editor [0 0]])))
          (is (nil? (get-in s1 [:playback :active-cues (tg/ck 0 0)]))))))))

(defn- transport-state []
  (show-state {:editor-type :timeline
               :tracks [{:id :t :type :track}]
               :items [{:id :a :track-id :t :timeline/start 0.0 :timeline/duration 16.0}]}))

(defn- timing-at [s] (get-in s [:playback :active-cues [:show u]]))

(deftest play-from-cursor-test
  (let [s0 (assoc-in (transport-state) [:ui :timeline-editor u :cursor-beat] 6.0)
        s1 (:state (run s0 {:event/type :timeline/play :time 1000}))]
    (is (= 6.0 (:start-beat (timing-at s1))) "the show clock starts the run there")
    (is (true? (:timeline? (timing-at s1))))
    (is (uuid? (:run (timing-at s1))))
    (is (not (contains? (timing-at s1) :accumulated-beats)) "an intent holds no position")
    (is (true? (get-in s1 [:playback :playing?]))))
  (testing "a cursor at the end of a non-looping timeline plays from 0"
    (let [s0 (assoc-in (transport-state) [:ui :timeline-editor u :cursor-beat] 16.0)
          s1 (:state (run s0 {:event/type :timeline/play}))]
      (is (= 0.0 (:start-beat (timing-at s1))))))
  (testing ":from overrides the cursor"
    (let [s1 (:state (run (transport-state) {:event/type :timeline/play :from 3.0}))]
      (is (= 3.0 (:start-beat (timing-at s1)))))))

(deftest show-transport-uses-show-key-test
  (let [s0 (-> (transport-state)
               (tg/with-cue [0 0] (a-show))
               (assoc-in [:ui :timeline-editor u :cursor-beat] 6.0))
        steps (reductions (fn [s ev] (:state (run s ev))) s0
                          [{:event/type :timeline/play}
                           {:event/type :timeline/toggle-play}
                           {:event/type :timeline/seek :beat 2.0}
                           {:event/type :timeline/stop}])
        [_ played paused sought stopped] steps]
    (is (= {:run (:run (timing-at played)) :timeline? true :start-beat 6.0} (timing-at played)))
    (doseq [s (rest steps)]
      (is (every? #{[:show u]} (keys (get-in s [:playback :active-cues]))) "no [col row] key is written"))
    (is (true? (:paused? (timing-at paused))))
    (is (= 2.0 (get-in (timing-at sought) [:seek :beat])))
    (is (nil? (timing-at stopped)))))

(deftest pause-freezes-position-test
  (let [s1 (:state (run (transport-state) {:event/type :timeline/play :from 2.0}))
        s2 (:state (run s1 {:event/type :timeline/toggle-play}))
        s3 (:state (run s2 {:event/type :timeline/play}))]
    (is (true? (:paused? (timing-at s2))))
    (is (false? (:paused? (timing-at s3))) "play resumes")
    (is (= (:run (timing-at s1)) (:run (timing-at s3))) "the same run, so from where it paused")
    (is (nil? (:seek (timing-at s3))) "resuming without :from doesn't seek")
    (testing "play with :from while paused resumes and seeks"
      (let [s4 (:state (run s2 {:event/type :timeline/play :from 7.0}))]
        (is (= [false 7.0] ((juxt :paused? (comp :beat :seek)) (timing-at s4))))))))

(deftest seek-inactive-sets-cursor-only-test
  (let [s1 (:state (run (transport-state) {:event/type :timeline/seek :beat 5.0}))]
    (is (= 5.0 (get-in s1 [:ui :timeline-editor u :cursor-beat])))
    (is (nil? (timing-at s1))))
  (testing "seeking a playing timeline asks the show clock to move it, once per seek"
    (let [s1 (:state (run (transport-state) {:event/type :timeline/play :from 0.0}))
          s2 (:state (run s1 {:event/type :timeline/seek :beat 9.0}))
          s3 (:state (run s2 {:event/type :timeline/seek :beat 9.0}))]
      (is (= 9.0 (get-in (timing-at s2) [:seek :beat])))
      (is (uuid? (get-in (timing-at s2) [:seek :id])))
      (is (not= (get-in (timing-at s2) [:seek :id]) (get-in (timing-at s3) [:seek :id]))
          "seeking to the same beat again is a new request"))))

(deftest seek-past-the-end-stops-at-the-end-test
  (let [after (fn [s & events] (reduce #(:state (run %1 %2)) s events))
        paused (after (transport-state) {:event/type :timeline/play :from 4.0} {:event/type :timeline/toggle-play})]
    (testing "a paused show seeked past its 16 beats is asked to 16, and stays paused"
      (let [s (after paused {:event/type :timeline/seek :beat 20.0})]
        (is (= 16.0 (get-in (timing-at s) [:seek :beat])))
        (is (true? (:paused? (timing-at s))))
        (is (= 20.0 (get-in s [:ui :timeline-editor u :cursor-beat]))
            "the cursor is the editor's: it may be past the end, as a lane press puts it")
        (testing "Play from there resumes the same run where it is, as Play at the end did"
          (let [played (after s {:event/type :timeline/play})]
            (is (= [false (:run (timing-at s)) (:seek (timing-at s))]
                   ((juxt :paused? :run :seek) (timing-at played))))))))
    (testing "before 0: 0"
      (is (= 0.0 (get-in (timing-at (after paused {:event/type :timeline/seek :beat -3.0})) [:seek :beat]))))
    (testing "Play :from past the end, paused or playing: the end too"
      (is (= 16.0 (get-in (timing-at (after paused {:event/type :timeline/play :from 30.0})) [:seek :beat])))
      (is (= 16.0 (get-in (timing-at (after paused {:event/type :timeline/play} {:event/type :timeline/play :from 30.0}))
                          [:seek :beat]))))
    (testing "started past its end: a looping show at its end, from where its loop takes it; one that doesn't loop from 0"
      (let [looping (assoc-in (transport-state) [:chains :shows u :loop] {:enabled? true :start 4.0 :duration 4.0})]
        (is (= 16.0 (:start-beat (timing-at (after looping {:event/type :timeline/play :from 30.0})))))
        (is (= 0.0 (:start-beat (timing-at (after (transport-state) {:event/type :timeline/play :from 30.0})))))
        (testing "; a loop switched on with a ##NaN or text start doesn't loop (model/loop-of): from 0"
          (doseq [start [##NaN "4"]]
            (let [bad (assoc-in (transport-state) [:chains :shows u :loop] {:enabled? true :start start :duration 4.0})]
              (is (= 0.0 (:start-beat (timing-at (after bad {:event/type :timeline/play :from 30.0})))) (pr-str start)))))))))

(deftest stop-keeps-cursor-test
  (let [s0 (assoc-in (transport-state) [:ui :timeline-editor u :cursor-beat] 4.0)
        s1 (:state (run s0 {:event/type :timeline/play}))
        s2 (:state (run s1 {:event/type :timeline/stop}))]
    (is (nil? (timing-at s2)))
    (is (false? (get-in s2 [:playback :playing?])))
    (is (= 4.0 (get-in s2 [:ui :timeline-editor u :cursor-beat])))))

(deftest chasing-timeline-ignores-transport-test
  (let [s0 (assoc-in (transport-state) [:chains :shows u :timeline/chase] :mtc)]
    (doseq [t [:timeline/play :timeline/toggle-play :timeline/stop]]
      (is (= s0 (:state (run s0 {:event/type t}))) (str t)))))

(deftest seek-ignored-while-chasing-test
  (let [s0 (-> (transport-state)
               (assoc-in [:chains :shows u :timeline/chase] :mtc)
               (assoc-in [:playback :active-cues [:show u]] {:chasing? true :timeline? true}))]
    (is (identical? s0 (:state (run s0 {:event/type :timeline/seek :beat 3.0})))
        "no :seek lands in the chase marker, and the cursor stays")
    (testing "the ruler still moves the cursor, through set-cursor-beat"
      (is (= 3.0 (get-in (:state (run s0 {:event/type :timeline/set-cursor-beat :beat 3.0}))
                         [:ui :timeline-editor u :cursor-beat]))))))

(deftest reconcile-chase-sources-test
  (let [[u0 u1 u2 u3] (map #(java.util.UUID. 0 (+ 0xf00 %)) (range 4))
        k (fn [id] [:show id])]
    (testing "each changed follower gets the next version, a show that stops following loses its own"
      (let [follower {:editor-type :timeline :timeline/chase :mtc :items []}
            ordinary {:editor-type :timeline :items []}
            marker {:chasing? true :timeline? true :chase-id [:d (k u0) 0 nil 1]}
            s0 (-> base-state
                   (assoc-in [:project :document-id] :d)
                   (assoc-in [:chains :shows] {u0 follower u1 follower u2 ordinary})
                   (assoc-in [:playback :chase-sources] {:next 5 :cells {(k u0) 3 (k u1) 4}})
                   (assoc-in [:playback :active-cues] {(k u0) marker (k u2) {:run :r}})
                   (assoc-in [:playback :playing?] true)
                   (assoc-in [:playback :active-cell] (k u0)))
            sources #(get-in % [:playback :chase-sources])
            edit (fn [s id cue] (timeline-handlers/reconcile-chase-sources s (assoc-in s [:chains :shows id] cue)))]
        (is (identical? s0 (timeline-handlers/reconcile-chase-sources s0 s0)) "nothing changed")
        (let [after (assoc-in s0 [:ui :notice] {:text "x"})]
          (is (identical? after (timeline-handlers/reconcile-chase-sources s0 after)) "the shows identical: nothing to version"))
        (testing "an edited follower, even one equal to the show it replaced, is a new version; its marker stays"
          (let [s (edit s0 u0 (into {} follower))]
            (is (= {:next 6 :cells {(k u0) 5 (k u1) 4}} (sources s)))
            (is (= marker (get-in s [:playback :active-cues (k u0)])))))
        (testing "Follow off: its version and its marker go, as a cue stops; another show's stays"
          (let [s (edit s0 u0 ordinary)]
            (is (= {:next 5 :cells {(k u1) 4}} (sources s)) ":next never goes back")
            (is (= {(k u2) {:run :r}} (get-in s [:playback :active-cues])))
            (is (= [true (k u2)] ((juxt :playing? :active-cell) (:playback s))) "another show plays on, with the focus")))
        (testing "the last marker going stops the transport"
          (let [alone (update-in s0 [:playback :active-cues] dissoc (k u2))
                s (timeline-handlers/reconcile-chase-sources alone (update-in alone [:chains :shows] dissoc u0))]
            (is (= [false {} nil] ((juxt :playing? :active-cues :active-cell) (:playback s))))
            (is (= {:next 5 :cells {(k u1) 4}} (sources s)))))
        (testing "a run at the key (written by the edit itself) stays"
          (let [s (timeline-handlers/reconcile-chase-sources s0 (-> s0
                                                                    (assoc-in [:chains :shows u0] ordinary)
                                                                    (assoc-in [:playback :active-cues (k u0)] {:run :r2})))]
            (is (= {:run :r2} (get-in s [:playback :active-cues (k u0)])))))
        (testing "an ordinary show's edit, and a new follower"
          (is (= (sources s0) (sources (edit s0 u2 (assoc ordinary :name "x")))))
          (is (= {:next 6 :cells {(k u0) 3 (k u1) 4 (k u3) 5}} (sources (edit s0 u3 follower)))))
        (testing "a new document: its followers start at 0, the counter at the new one's"
          (let [s (timeline-handlers/reconcile-chase-sources s0 (-> s0
                                                                    (assoc-in [:project :document-id] :d2)
                                                                    (assoc :playback (:playback base-state))))]
            (is (= {:next 1 :cells {(k u0) 0 (k u1) 0}} (sources s)))))))
    (testing "through the pipeline: Follow on and off, undo and redo"
      (let [s0 (-> base-state
                   (assoc-in [:project :document-id] :d)
                   (assoc-in [:chains :shows u] {:editor-type :timeline :items []
                                                 :timeline/tempo-bpm 120.0 :timeline/length 8.0}))
            pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :state s))))
            follow (fn [s src] (pipe s {:event/type :timeline/apply-op :show-id u :op {:op :set-chase :source src}}))
            version #(get-in % [:playback :chase-sources :cells [:show u]])
            on (follow s0 :mtc)
            off (follow on nil)
            undone (pipe off {:event/type :edit/undo})
            redone (pipe undone {:event/type :edit/redo})]
        (is (= [1 nil 2 nil] (map version [on off undone redone])) "undo and redo are versioned too")
        (is (= 3 (get-in redone [:playback :chase-sources :next])))
        (is (= :mtc (get-in undone [:chains :shows u :timeline/chase])))))))

(deftest pipeline-normalizes-an-edited-show-test
  (let [s0 (show-state {:editor-type :timeline
                        :tracks [{:id :t :type :track}]
                        :items [{:id :c :type :preset :preset-id :circle :track-id :t
                                 :timeline/start 0.0 :timeline/duration 4.0}]})
        raw (assoc-in s0 [:chains :shows u :items 0 :track-id] nil)
        out (events/handle-event-pipeline {:event/type :chain/set-items :domain :timeline-items
                                           :entity-key [:show u]
                                           :items (:items (show-of raw))
                                           :state s0})]
    (is (= :t (get-in (show-of (:state out)) [:items 0 :track-id]))
        "a clip without a track is put back on one, as a grid timeline's is")))

(deftest add-effect-to-track-test
  (let [run-add (fn [extra] (show-of (:state (run (transport-state)
                                                  (merge {:event/type :timeline/add-effect-to-item
                                                          :item-id :scale
                                                          :item {:id :scale :parameters [{:key :x-scale :default 9.0}]}}
                                                         extra)))))]
    (is (= [{:effect-id :scale :params (effects/get-default-params :scale) :enabled? true}]
           (mapv #(dissoc % :id) (get-in (run-add {:target-track-id :t}) [:tracks 0 :effects]))))
    (is (= :scale (get-in (run-add {:target-item-ids #{:a}}) [:items 0 :effects 0 :effect-id])))
    (is (= (show-of (transport-state)) (run-add {})) "no target")
    (is (= (show-of (transport-state)) (run-add {:target-track-id :t :item-id :no-such-effect}))
        "an id no effect has")))

(deftest track-effect-param-edit-via-chain-events-test
  (let [s0 (assoc-in (transport-state) [:chains :shows u :tracks 0 :effects]
                     [{:id :e :effect-id :scale :params {:x-scale 1.0} :enabled? true}])
        r (handlers/handle-event {:event/type :chain/update-param :domain :timeline-tracks :entity-key [:show u]
                                  :effect-path [0 :effects 0] :param-key :x-scale :fx/event 0.5 :state s0})]
    (is (= 0.5 (get-in (show-of (:state r)) [:tracks 0 :effects 0 :params :x-scale])))))

(defn- drop-state
  []
  (-> (show-state {:editor-type :timeline
                   :tracks [{:id :f :type :group :items [{:id :t1 :type :track}]}
                            {:id :t2 :type :track}]
                   :items [{:id :a :type :preset :preset-id :circle :track-id :t1
                            :timeline/start 2.0 :timeline/duration 4.0
                            :effects [{:id :e0 :effect-id :scale :params {} :enabled? true}
                                      {:id :e1 :effect-id :scale :params {} :enabled? true}]}]})
      (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u})
      (assoc-in [:ui :timeline-editor u :selection] #{})
      (assoc-in [:list-ui [:timeline-tracks u]] {:selected-ids #{:t2} :last-selected-id :t2})))

(defn- add-effect [s extra]
  (:state (run s (merge {:event/type :timeline/add-effect-to-item :item-id :rotation} extra))))

(defn- selection-of [s] (get-in s [:ui :timeline-editor u :selection]))
(defn- sidebar-of [s] (get-in s [:list-ui [:timeline-tracks u] :selected-ids]))

(deftest add-effect-with-index-and-select-target-test
  (testing "a clip: inserted at :index, the clip and its track get selected"
    (let [s (add-effect (drop-state) {:target-item-ids #{:a} :index 1 :select-target? true})
          fx (get-in (show-of s) [:items 0 :effects])]
      (is (= [:scale :rotation :scale] (mapv :effect-id fx)))
      (is (= [:e0 :e1] [(:id (fx 0)) (:id (fx 2))]))
      (is (= #{:a} (selection-of s)))
      (is (= #{:t1} (sidebar-of s)))))
  (testing "a folder: appended, the selection clears and the folder is the sidebar track"
    (let [s (add-effect (assoc-in (drop-state) [:ui :timeline-editor u :selection] #{:a})
                        {:target-track-id :f :select-target? true})]
      (is (= [:rotation] (mapv :effect-id (get-in (show-of s) [:tracks 0 :effects]))))
      (is (= #{} (selection-of s)))
      (is (= #{:f} (sidebar-of s)))))
  (testing "a click (no :select-target?) leaves the selection alone"
    (let [s (add-effect (drop-state) {:target-item-ids #{:a}})]
      (is (= 3 (count (get-in (show-of s) [:items 0 :effects]))))
      (is (= #{} (selection-of s)))
      (is (= #{:t2} (sidebar-of s)))))
  (testing "an unknown target changes nothing, not even the selection"
    (let [s0 (drop-state)]
      (is (identical? s0 (add-effect s0 {:target-item-ids #{:nope} :select-target? true})))))
  (testing "several clips: a copy each with an id of its own, one undo step; one that's gone is left out"
    (let [s0 (update-in (drop-state) [:chains :shows u :items] conj {:id :b :type :preset :preset-id :square :track-id :t2 :timeline/start 0.0 :timeline/duration 2.0}
                        {:id :c :type :preset :preset-id :square :track-id :t2 :timeline/start 4.0 :timeline/duration 2.0})
          r (run s0 {:event/type :timeline/add-effect-to-item :item-id :rotation :target-item-ids #{:a :b :gone}})
          fxs (mapcat :effects (:items (show-of (:state r))))]
      (is (= [[:scale :scale :rotation] [:rotation] []] (mapv #(mapv :effect-id (:effects %)) (:items (show-of (:state r))))))
      (is (= 4 (count (set (map :id fxs)))))
      (is (= "Add Effect to 2 Clips" (:history/description r))))))

(def ^:private drop-view {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0 :width 1000 :height 400})

(defn- canvas-drop
  [s payload x y]
  (let [cue (show-of s)
        rows (layout/rows (:tracks cue) (:items cue))
        h (assoc (hits/hit-test rows cue drop-view x y #{}) :beat (layout/x->beat drop-view x))]
    (drop/drop-target payload h {:show-id u :cue cue
                                 :snap (get-in s [:ui :timeline-prefs :snap] {:enabled? true :value 0.25})})))

(def ^:private square-payload {:laser-show/drag :bank-item :kind :preset :id :square :category :geometric})
(def ^:private scale-payload {:laser-show/drag :bank-item :kind :effect :id :scale :category :shape})

(deftest drop-is-one-undo-step-test
  (let [s0 (assoc (drop-state) :history {:undo-stack [] :redo-stack [] :transaction nil})
        pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :state s))))]
    (doseq [[label payload [x y] changed?]
            [["Add Clip" square-payload [413 118] #(= 2 (count (:items (show-of %))))]
             ["Replace Clip" square-payload [150 81] #(= [:square] (mapv :preset-id (:items (show-of %))))]
             ["Add Effect" scale-payload [150 81] #(= 3 (count (get-in (show-of %) [:items 0 :effects])))]
             ["Add Effect" scale-payload [400 81] #(seq (:effects (model/find-track (:tracks (show-of %)) :t1)))]]]
      (testing (str label " at " x "," y)
        (let [{:keys [event]} (canvas-drop s0 payload x y)
              s1 (pipe s0 event)]
          (is (changed? s1))
          (is (= 1 (pipeline/undo-depth s1)) "exactly one undo entry")
          (is (= label (history/undo-label (:history s1))))
          (let [s2 (pipe s1 {:event/type :edit/undo})]
            (is (= (:items (show-of s0)) (:items (show-of s2))))
            (is (= (:tracks (show-of s0)) (:tracks (show-of s2))))))))))

(deftest ghost-matches-committed-clip-test
  (doseq [snap [{:enabled? true :value 0.25} {:enabled? true :value 1.0} {:enabled? false :value 0.25}]
          [x y] [[413 118] [350 81] [150 49] [3 118]]]
    (let [s0 (assoc-in (drop-state) [:ui :timeline-prefs :snap] snap)
          {:keys [event preview]} (canvas-drop s0 square-payload x y)
          s1 (:state (timeline-handlers/handle (assoc event :state s0)))
          id (first (selection-of s1))
          clip (some #(when (= id (:id %)) %) (:items (show-of s1)))]
      (is (= [(:row-id (:ghost preview)) (:start (:ghost preview)) (:length (:ghost preview))]
             [(:track-id clip) (:timeline/start clip) (:timeline/duration clip)])
          (pr-str snap x y)))))

(defn- quantize-show []
  {:editor-type :timeline
   :tracks [{:id :t-hit :type :track} {:id :t2 :type :track}]
   :items [{:id :v7c :type :group :track-id :t-hit :recorded {:role :hit :voice :hit :session :s1 :pass 1}
            :timeline/start 12.1 :timeline/duration 0.94 :items []}
           {:id :p7c :type :press :role :hit :track-id :t-hit :recorded {:session :s1 :pass 1}
            :timeline/start 12.1 :timeline/duration 0.39 :press {:src :input}}
           {:id :m1 :type :preset :preset-id :circle :track-id :t2 :timeline/start 3.9 :timeline/duration 4.0}]})

(defn- quantize-state [selection]
  (-> (show-state (model/normalize-timeline-cue (quantize-show)))
      (assoc-in [:ui :timeline-editor u :selection] selection)
      (assoc-in [:ui :timeline-prefs :snap] {:enabled? false :value 0.5})))

(defn- item-start [s id] (some #(when (= id (:id %)) (:timeline/start %)) (:items (show-of s))))

(deftest quantize-selection-test
  (let [s0 (quantize-state #{:v7c})
        r (run s0 {:event/type :timeline/quantize-selection})]
    (is (= [12.0 12.0] [(item-start (:state r) :v7c) (item-start (:state r) :p7c)])
        "the grid :current is the snap value, magnet off too")
    (is (= "Quantize Clip" (:history/description r)))
    (is (= 3.9 (item-start (:state r) :m1))))
  (testing "Quantize Settings' Quantize: the editor's show, and the window closes"
    (let [s0 (-> (quantize-state #{:v7c})
                 (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id u})
                 (assoc-in [:ui :dialogs :quantize-settings :open?] true))
          s1 (:state (timeline-handlers/handle {:event/type :timeline/apply-quantize-settings :state s0}))]
      (is (= 12.0 (item-start s1 :v7c)))
      (is (false? (get-in s1 [:ui :dialogs :quantize-settings :open?])))))
  (testing "nothing selected, or no editor open: nothing"
    (let [s0 (quantize-state #{})]
      (is (identical? s0 (:state (run s0 {:event/type :timeline/quantize-selection})))))
    (let [s0 (quantize-state #{:v7c})]
      (is (identical? s0 (:state (timeline-handlers/handle {:event/type :timeline/apply-quantize-settings :state s0})))))
    (let [s0 (-> (quantize-state #{:v7c})
                 (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? false :show-id u})
                 (assoc-in [:ui :dialogs :quantize-settings :open?] true))]
      (is (identical? s0 (:state (timeline-handlers/handle {:event/type :timeline/apply-quantize-settings :state s0})))
          "the editor closed on the show: its data still names it, but a hidden show isn't edited"))))

(deftest set-quantize-is-session-state-test
  (let [set-q (fn [s m] (:state (timeline-handlers/handle (merge {:event/type :timeline/set-quantize :state s} m))))
        q (fn [s] (get-in s [:ui :timeline-prefs :quantize]))]
    (is (= (quantize/normalize-settings nil) (q base-state)))
    (is (= 1.0 (:amount (q (set-q base-state {:amount 1.7})))))
    (is (= 0.0 (:amount (q (set-q base-state {:amount -0.2})))))
    (is (= 0.5 (:grid (q (set-q base-state {:grid 0.5})))))
    (is (= :current (:grid (q (set-q (set-q base-state {:grid 0.5}) {:grid :current})))))
    (is (= :current (:grid (q (set-q base-state {:grid 0})))))
    (is (= 0.25 (:record (q (set-q base-state {:record 0.25})))))
    (is (nil? (:record (q (set-q (set-q base-state {:record 0.25}) {:record 0})))))
    (is (= {:grid :current :amount 1.0 :starts? false :ends? true :record nil}
           (q (set-q base-state {:starts? false :ends? true}))) "only the keys given change")
    (is (history/document-roots-identical? base-state (set-q base-state {:amount 0.5}))
        "no undo step, nothing unsaved")))

(deftest quantize-goes-through-the-show-lock-test
  (let [s0 (-> (quantize-state #{:v7c})
               (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
               (assoc-in [:ui :show-lock?] true))
        pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :state s))))
        s1 (pipe s0 {:event/type :timeline/quantize-selection :show-id u})]
    (is (= 12.0 (item-start s1 :v7c)) "it applies")
    (is (= 12.0 (item-start (pipe s1 {:event/type :edit/undo}) :v7c)) "its Undo waits for the unlock")))

(defn- takes-state []
  (-> (show-state (model/apply-op (model/normalize-timeline-cue
                                   {:editor-type :timeline :tracks [{:id :t :type :track}]
                                    :items [{:id :m :type :preset :preset-id :circle :track-id :t
                                             :timeline/start 0.0 :timeline/duration 8.0}]}) {:op :add-take :track-id :t :take {:id :k1 :span [0.0 4.0]
                                      :items [{:id :v1 :type :preset :preset-id :square :timeline/start 1.0 :timeline/duration 1.0}]}}))
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})))

(deftest take-ops-are-one-undo-step-test
  (let [s0 (takes-state)
        pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :state s))))]
    (doseq [[label op] [["Record Take 2" {:op :add-take :track-id :t :take {:id :k2 :name "Take 2" :span [4.0 8.0] :items []}}]
                        ["Split Clip" {:op :split-clips :clip-ids #{:m} :at 6.0 :snap? false}]
                        ["Comp Take" {:op :comp :track-id :t :take-id :k1}]
                        ["Rename Take" {:op :rename-take :track-id :t :take-id :k1 :name "Verse"}]
                        ["Delete Take" {:op :delete-take :track-id :t :take-id :k1}]
                        ["Delete Take Lanes" {:op :delete-takes :track-id :t}]
                        ["Move Take" {:op :move-take :track-id :t :take-id :k1 :to 0}]
                        ["Insert Take Lane" {:op :insert-take :track-id :t}]
                        ["Duplicate Take" {:op :duplicate-take :track-id :t :take-id :k1}]]]
      (testing label
        (let [s1 (pipe s0 {:event/type :timeline/apply-op :show-id u :op op})]
          (is (not= (show-of s0) (show-of s1)))
          (is (= 1 (count (get-in s1 [:history :undo-stack]))) "exactly one undo entry")
          (is (= label (history/undo-label (:history s1))))
          (is (= (show-of s0) (update (show-of (pipe s1 {:event/type :edit/undo})) :tracks
                                      (fn [ts] (mapv #(dissoc % :takes-shown?) ts))))
              "undone, but the lanes an insert showed (a live field)"))))))

(deftest show-takes-is-no-undo-step-test
  (let [s0 (takes-state)
        pipe (fn [s event] (:state (events/handle-event-pipeline (assoc event :state s))))
        s1 (pipe s0 {:event/type :timeline/apply-op :show-id u :op {:op :show-takes :track-id :t :shown? true}})]
    (is (true? (:takes-shown? (model/find-track (:tracks (show-of s1)) :t))))
    (is (empty? (get-in s1 [:history :undo-stack])) "a live field: no undo step")
    (let [s2 (pipe s1 {:event/type :timeline/apply-op :show-id u :op {:op :show-takes :track-id :t :shown? false}})]
      (is (not (contains? (model/find-track (:tracks (show-of s2)) :t) :takes-shown?)))
      (is (empty? (get-in s2 [:history :undo-stack]))))))

(defn- lanes-cue
  []
  (let [clip (fn [id s] {:id id :type :preset :preset-id :square :timeline/start s :timeline/duration 1.0})]
    (-> (model/normalize-timeline-cue {:editor-type :timeline :tracks [{:id :t :type :track}] :items []})
        (model/apply-op {:op :add-take :track-id :t :take {:id :k1 :span [0.0 8.0] :items [(clip :v1 2.0)]}})
        (model/apply-op {:op :add-take :track-id :t :take {:id :k2 :span [0.0 8.0] :items [(clip :v2 3.0)]}})
        (model/apply-op {:op :add-take :track-id :t :take {:id :k3 :span [16.0 24.0] :items [(clip :v3 17.0)]}})
        (model/apply-op {:op :add-take :track-id :t :take {:id :k4 :span [0.0 8.0] :items [(clip :v4 2.5)]}})
        (model/apply-op {:op :show-takes :track-id :t :shown? true}))))

(defn- lanes-state []
  (assoc (show-state (lanes-cue)) :history {:undo-stack [] :redo-stack [] :transaction nil}))

(defn- pipe [s event] (:state (events/handle-event-pipeline (assoc event :show-id u :state s))))

(defn- range-of [s] (get-in s [:ui :timeline-editor u :range]))

(defn- main-sources
  [s]
  (into {} (keep #(when-let [k (get-in % [:take/source :take-id])]
                    (when (< (:timeline/start %) 8.0) [(get-in % [:take/source :item-id]) k])))
        (remove :take-id (:items (show-of s)))))

(defn- with-range [s r] (assoc-in s [:ui :timeline-editor u :range] r))

(deftest select-range-snaps-test
  (let [s0 (assoc-in (lanes-state) [:ui :timeline-editor u :selection] #{:v1})
        s1 (:state (run s0 {:event/type :timeline/select-range :track-id :t :take-id :k1 :start 2.1 :end 0.9}))]
    (is (= {:track-id :t :take-id :k1 :start 1.0 :end 2.0} (range-of s1)) "snapped to the 1/16 grid, in order")
    (is (= #{} (get-in s1 [:ui :timeline-editor u :selection])) "a range clears the clip selection")
    (is (= {:track-id :t :take-id nil :start 0.9 :end 2.1}
           (range-of (:state (run s0 {:event/type :timeline/select-range :track-id :t :take-id nil
                                      :start 2.1 :end 0.9 :snap? false}))))
        "unsnapped, on the main lane")
    (testing "nothing: under 1/16 beat, a take that isn't there, hidden lanes, a folder or no track"
      (doseq [e [{:start 1.0 :end 1.01 :take-id :k1}
                 {:start 1.0 :end 3.0 :take-id :k9}
                 {:start 1.0 :end 3.0 :track-id :nope}]]
        (is (identical? s0 (:state (run s0 (merge {:event/type :timeline/select-range :track-id :t} e)))) (pr-str e)))
      (let [hidden (pipe s0 {:event/type :timeline/apply-op :op {:op :show-takes :track-id :t :shown? false}})]
        (is (nil? (range-of (:state (run hidden {:event/type :timeline/select-range :track-id :t :take-id :k1
                                                 :start 1.0 :end 3.0})))))))))

(deftest comp-range-test
  (let [s0 (with-range (lanes-state) {:track-id :t :take-id :k1 :start 0.0 :end 8.0})
        s1 (pipe s0 {:event/type :timeline/comp-range})]
    (is (= {:v1 :k1} (main-sources s1)) "k1's clip replaces k4's on the main lane")
    (is (= "Comp Take 1" (history/undo-label (:history s1))))
    (is (= 1 (count (get-in s1 [:history :undo-stack]))))
    (is (= (range-of s0) (range-of s1)) "the range stays")
    (is (= {:v1 :k1} (main-sources (pipe s0 {:event/type :timeline/comp-range :take-id :k2 :start 6.0 :end 7.0})))
        "a stale :take-id or :start in the event is ignored: the range in state decides")
    (testing "a range on the main lane, or none: nothing"
      (is (identical? (show-of s0) (show-of (pipe (with-range s0 {:track-id :t :start 0.0 :end 8.0}) {:event/type :timeline/comp-range}))))
      (is (identical? (show-of s0) (show-of (pipe (with-range s0 nil) {:event/type :timeline/comp-range})))))))

(deftest swap-take-test
  (let [s0 (lanes-state)
        swap (fn [r dir] (pipe (with-range s0 (assoc r :track-id :t :start 2.0 :end 4.0))
                               {:event/type :timeline/swap-take :direction dir}))]
    (testing "from lane k1, ↓: k2, and the range moves there"
      (let [s1 (swap {:take-id :k1} :next)]
        (is (= {:v2 :k2} (main-sources s1)))
        (is (= :k2 (:take-id (range-of s1))))
        (is (= "Comp Take 2" (history/undo-label (:history s1))))))
    (testing "from lane k2, ↓: k4, skipping k3, which doesn't meet the range"
      (is (= :k4 (:take-id (range-of (swap {:take-id :k2} :next))))))
    (testing "no wrap"
      (is (identical? (show-of s0) (show-of (swap {:take-id :k4} :next))))
      (is (identical? (show-of s0) (show-of (swap {:take-id :k1} :prev)))))
    (testing "from the main lane, comped from k4: ↑ picks k2, and the range stays on the main lane"
      (let [s1 (swap {:take-id nil} :prev)]
        (is (= {:v2 :k2} (main-sources s1)))
        (is (nil? (:take-id (range-of s1))))))))

(deftest comp-take-into-range-test
  (let [s0 (with-range (lanes-state) {:track-id :t :take-id nil :start 0.0 :end 8.0})
        s1 (pipe s0 {:event/type :timeline/comp-take-into-range :track-id :t :take-id :k2})]
    (is (= {:v2 :k2} (main-sources s1)))
    (is (= "Comp Take 2" (history/undo-label (:history s1))))
    (testing "a range on a lane, another track's, or an unknown take: nothing"
      (doseq [[r k] [[{:track-id :t :take-id :k1 :start 0.0 :end 8.0} :k2]
                     [{:track-id :other :take-id nil :start 0.0 :end 8.0} :k2]
                     [{:track-id :t :take-id nil :start 0.0 :end 8.0} :k9]]]
        (is (identical? (show-of s0) (show-of (pipe (with-range s0 r) {:event/type :timeline/comp-take-into-range
                                                                        :track-id :t :take-id k}))))))))

(deftest audition-take-toggles-test
  (let [s0 (lanes-state)
        audition #(get-in % [:ui :timeline-editor u :audition])
        s1 (pipe s0 {:event/type :timeline/audition-take :track-id :t :take-id :k2})]
    (is (= {:t :k2} (audition s1)))
    (is (= {:t :k3} (audition (pipe s1 {:event/type :timeline/audition-take :track-id :t :take-id :k3}))) "one a track")
    (is (= {} (audition (pipe s1 {:event/type :timeline/audition-take :track-id :t :take-id :k2}))) "the same take again: off")
    (is (empty? (get-in s1 [:history :undo-stack])) "UI state: no undo step")
    (is (identical? s0 (pipe s0 {:event/type :timeline/audition-take :track-id :t :take-id :k9})))))

(deftest deleted-take-leaves-no-audition-or-range-test
  (let [s0 (-> (lanes-state)
               (assoc-in [:ui :timeline-editor u :audition] {:t :k2})
               (with-range {:track-id :t :take-id :k2 :start 0.0 :end 4.0}))
        s1 (pipe s0 {:event/type :timeline/apply-op :op {:op :delete-take :track-id :t :take-id :k2}})]
    (is (= {} (get-in s1 [:ui :timeline-editor u :audition])))
    (is (nil? (range-of s1)))
    (testing "another take's range and audition stay"
      (let [s2 (pipe (-> s0 (assoc-in [:ui :timeline-editor u :audition] {:t :k1})
                         (with-range {:track-id :t :take-id :k1 :start 0.0 :end 4.0}))
                     {:event/type :timeline/apply-op :op {:op :delete-take :track-id :t :take-id :k2}})]
        (is (= {:t :k1} (get-in s2 [:ui :timeline-editor u :audition])))
        (is (= :k1 (:take-id (range-of s2))))))))

(deftest hidden-lanes-leave-the-selection-test
  (let [s0 (-> (lanes-state)
               (assoc-in [:ui :timeline-editor u :selection] #{:v1 :v2})
               (assoc-in [:ui :timeline-editor u :audition] {:t :k1})
               (with-range {:track-id :t :take-id :k1 :start 0.0 :end 4.0}))
        main-id (first (keys (main-sources s0)))
        main-copy (some #(when (= :v4 (get-in % [:take/source :item-id])) (:id %)) (:items (show-of s0)))
        s0 (update-in s0 [:ui :timeline-editor u :selection] conj main-copy)
        s1 (pipe s0 {:event/type :timeline/apply-op :op {:op :show-takes :track-id :t :shown? false}})]
    (is (= :v4 main-id))
    (is (= #{main-copy} (get-in s1 [:ui :timeline-editor u :selection])) "only the main lane's stays selected")
    (is (nil? (range-of s1)))
    (is (= {} (get-in s1 [:ui :timeline-editor u :audition])))))

(deftest undone-take-leaves-a-silent-audition-test
  (let [s0 (lanes-state)
        s1 (pipe s0 {:event/type :timeline/apply-op :op {:op :insert-take :track-id :t :new-take-id :k5}})
        s2 (pipe s1 {:event/type :timeline/audition-take :track-id :t :take-id :k5})
        s3 (pipe s2 {:event/type :edit/undo})
        cue (show-of s3)]
    (is (= {:t :k5} (get-in s3 [:ui :timeline-editor u :audition])) "the audition stays in UI state")
    (is (= {} (takes/audible (model/takes-by-track (:tracks cue)) {:t :k5})) "and nothing plays it")
    (is (= (remove :take-id (:items cue)) (model/playing-items cue {:audition (get-in s3 [:ui :timeline-editor u :audition])}))
        "the main lane plays")))

(deftest select-items-clears-the-range-test
  (let [s0 (with-range (lanes-state) {:track-id :t :take-id :k1 :start 0.0 :end 4.0})]
    (is (nil? (range-of (:state (run s0 {:event/type :timeline/select-items :ids [:v1] :mode :replace})))))
    (is (some? (range-of (:state (run s0 {:event/type :timeline/select-items :ids [:v1] :mode :add})))))
    (is (nil? (range-of (:state (run s0 {:event/type :timeline/clear-selection})))))))

(deftest preset-drop-on-a-lane-adds-to-its-take-test
  (let [s1 (pipe (lanes-state) {:event/type :timeline/add-preset-to-track :item-id :square :track-id :t :take-id :k3 :start 18.0})
        added (some #(when (= 18.0 (:timeline/start %)) %) (:items (show-of s1)))]
    (is (= [:t :k3] ((juxt :track-id :take-id) added)))))

(deftest effects-refuse-items-that-make-no-light-test
  (let [s0 (show-state {:editor-type :timeline :tracks [{:id :t :type :track}]
                        :items [{:id :p :type :press :track-id :t :timeline/start 0.0 :timeline/duration 0.5}
                                {:id :a :type :automation :track-id :t :timeline/start 0.0 :timeline/duration 4.0}
                                {:id :b :type :blackout :track-id :t :timeline/start 0.0 :timeline/duration 1.0}
                                {:id :n :type :note :track-id :t :timeline/start 0.0 :timeline/duration 1.0}
                                {:id :f :type :fx :track-id :t :effects [] :timeline/start 0.0 :timeline/duration 4.0}]})]
    (doseq [id [:p :a :b :n]]
      (is (identical? s0 (:state (run s0 {:event/type :timeline/add-effect-to-item :item-id :scale :target-item-ids #{id}}))) (str id)))
    (is (= 1 (count (:effects (some #(when (= :f (:id %)) %)
                                    (:items (show-of (:state (run s0 {:event/type :timeline/add-effect-to-item
                                                                       :item-id :scale :target-item-ids #{:f}}))))))))
        "an :fx item takes it")
    (is (= [:f] (keep #(when (seq (:effects %)) (:id %)) (:items (show-of (:state (run s0 {:event/type :timeline/add-effect-to-item :item-id :scale
                                                                                     :target-item-ids #{:p :a :b :f}}))))))
        "with others selected, it alone")))

(def ^:private ghost-file {:sha "g" :name "GHOST.ild" :frames 916})

(defn- ilda-clip-of [s] (first (:items (show-of s))))

(deftest add-ilda-clip-is-one-play-long-test
  (let [s (:state (run (show-state (assoc-in base-state [:timing :bpm] 120.0) (empty-show))
                       {:event/type :timeline/add-preset-to-track :item-id :ilda :params {:file ghost-file}}))
        clip (ilda-clip-of s)]
    (is (= ghost-file (get-in clip [:params :file])))
    (is (= :loop (get-in clip [:params :playback])) "the rest of the params are the preset's")
    (is (< (Math/abs (- 61.0667 (double (:timeline/duration clip)))) 1.0e-3) "916 frames at 30 fps, at 120 BPM"))
  (testing "a locked tempo is the clip's"
    (let [clip (ilda-clip-of (:state (run (show-state (assoc (empty-show) :timeline/tempo-bpm 60.0))
                                          {:event/type :timeline/add-preset-to-track :item-id :ilda :params {:file ghost-file}})))]
      (is (< (Math/abs (- 30.5333 (double (:timeline/duration clip)))) 1.0e-3))))
  (testing "a file whose frame count can't be read gets the usual length; one frame at 120 fps the shortest"
    (is (= 4.0 (:timeline/duration (ilda-clip-of (:state (run (show-state (empty-show))
                                                              {:event/type :timeline/add-preset-to-track :item-id :ilda
                                                               :params {:file (assoc ghost-file :frames ##NaN)}}))))))
    (is (= takes/min-clip-length
           (:timeline/duration (ilda-clip-of (:state (run (show-state (empty-show))
                                                          {:event/type :timeline/add-preset-to-track :item-id :ilda
                                                           :params {:file (assoc ghost-file :frames 1) :fps 120.0}}))))))))

(deftest update-clip-param-test
  (let [s (:state (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :ilda :params {:file ghost-file}}))
        id (:id (ilda-clip-of s))
        edit (fn [s ev] (run s (merge {:event/type :timeline/update-clip-param :clip-ids #{id}} ev)))
        r (edit s {:param-key :timing :fx/event :beats})]
    (is (= :beats (get-in (ilda-clip-of (:state r)) [:params :timing])))
    (is (= "Edit Clip" (:history/description r)))
    (testing "a typed number, read as its field reads it"
      (is (= 12.5 (get-in (ilda-clip-of (:state (edit s {:param-key :fps :text "12.5" :min 1.0 :max 120.0 :is-int? false})))
                          [:params :fps]))))
    (testing "a preset inside a grid cue's clip, and it alone"
      (let [inner (fn [id] {:id id :type :preset :preset-id :circle :params {:radius 0.5}})
            grouped (show-state (model/normalize-timeline-cue
                                 {:editor-type :timeline :tracks [{:id :t1 :type :track}]
                                  :items [{:id :g :type :group :track-id :t1 :timeline/start 0.0 :timeline/duration 4.0
                                           :items [(inner :in) (inner :beside)]}]}))
            r (run grouped {:event/type :timeline/update-clip-param :clip-ids #{:in} :param-key :radius :fx/event 0.3})]
        (is (= [0.3 0.5] (mapv (comp :radius :params) (:items (first (:items (show-of (:state r))))))))
        (is (= "Edit Clip" (:history/description r)))))
    (testing "nothing for text that isn't a number, the file, a key the preset hasn't, or a clip that's gone"
      (doseq [ev [{:param-key :fps :text "fast" :min 1.0 :max 120.0 :is-int? false}
                  {:param-key :file :fx/event {:sha "x"}}
                  {:param-key :radius :fx/event 0.4}
                  {:param-key :timing :fx/event :beats :clip-ids #{(random-uuid)}}]]
        (is (identical? s (:state (edit s ev))) (pr-str ev))))))

(def ^:private several-clips
  (model/normalize-timeline-cue
   {:editor-type :timeline
    :tracks [{:id :t1 :type :track}]
    :items (vec (map-indexed (fn [i [id preset params]]
                               {:id id :type :preset :preset-id preset :params params :track-id :t1
                                :timeline/start (* 4.0 (double i)) :timeline/duration 4.0})
                             [[:a :circle {:radius 0.5}] [:b :circle {:radius 0.2}] [:sq :square {:size 0.3}]
                              [:ghost :ilda {:file ghost-file}] [:other :circle {:radius 0.1}]]))}))

(defn- by-clip [s f] (into {} (map (juxt :id f)) (:items (show-of s))))

(deftest one-edit-of-several-clips-test
  (let [s (show-state several-clips)]
    (testing "a setting reaches the clips that have the first one's, and no other"
      (let [r (run s {:event/type :timeline/update-clip-param :clip-ids #{:b :a :sq :gone} :param-key :radius :fx/event 0.4})]
        (is (= {:a 0.4 :b 0.4 :sq nil :ghost nil :other 0.1} (by-clip (:state r) (comp :radius :params))))
        (is (= "Edit 2 Clips" (:history/description r)))))
    (testing "a whole number stays one, and a slider let go where it was is no edit"
      (let [points (fn [s v] (run s {:event/type :timeline/update-clip-param :clip-ids #{:a :b} :param-key :num-points :fx/event v}))
            r (:state (points s 63.6))
            value (get-in (by-clip r :params) [:a :num-points])]
        (is (= [64 true] [value (int? value)]))
        (is (identical? r (:state (points r 64.0))))))
    (testing "a colour reaches the clips that have one"
      (let [r (run s {:event/type :timeline/update-clip-color :clip-ids #{:a :sq :ghost :gone} :color [1.0 0.0 0.0]})]
        (is (= {:a 1.0 :b nil :sq 1.0 :ghost nil :other nil} (by-clip (:state r) (comp :red :params))))
        (is (= "Edit 2 Clips" (:history/description r)))))
    (testing "a target reaches all"
      (let [r (run s {:event/type :timeline/set-clip-target :clip-ids #{:a :ghost :gone} :target :graphics})]
        (is (= {:a :graphics :b nil :sq nil :ghost :graphics :other nil} (by-clip (:state r) :target)))
        (is (= "Change Target of 2 Clips" (:history/description r)))))
    (testing "a bad value changes none"
      (doseq [ev [{:event/type :timeline/update-clip-param :param-key :radius :fx/event ##NaN}
                  {:event/type :timeline/update-clip-param :param-key :radius :text "wide" :min 0.0 :max 1.0 :is-int? false}
                  {:event/type :timeline/update-clip-color :color [##Inf 0.0 0.0]}]]
        (is (identical? s (:state (run s (assoc ev :clip-ids #{:a :b})))) (pr-str ev))))))

(deftest update-clip-color-test
  (let [s (:state (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :circle}))
        clip (ilda-clip-of s)
        r (run s {:event/type :timeline/update-clip-color :clip-ids #{(:id clip)} :color [1.0 0.5 2.0]})]
    (is (= {:red 1.0 :green 0.5 :blue 1.0} (select-keys (:params (ilda-clip-of (:state r))) [:red :green :blue]))
        "a pick sets all three, clamped, as one step")
    (is (= "Edit Clip" (:history/description r)))
    (is (identical? s (:state (run s {:event/type :timeline/update-clip-color :clip-ids #{(:id clip)} :color [##NaN 0.0 0.0]}))))
    (testing "a preset without a colour takes none"
      (let [s (:state (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :ilda :params {:file ghost-file}}))
            id (:id (ilda-clip-of s))]
        (is (identical? s (:state (run s {:event/type :timeline/update-clip-color :clip-ids #{id} :color [1.0 0.0 0.0]}))))))))

(deftest apply-clip-look-test
  (let [s (:state (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :abstract}))
        id (:id (ilda-clip-of s))
        s (:state (run s {:event/type :timeline/update-clip-color :clip-ids #{id} :color [1.0 0.0 0.0]}))
        look (fn [s look-id clip-id] (run s {:event/type :timeline/apply-clip-look :clip-id clip-id :look-id look-id}))
        r (look s :star id)]
    (is (= (assoc (presets/look-params :abstract :star) :red 1.0 :green 0.0 :blue 0.0)
           (:params (ilda-clip-of (:state r))))
        "the look's params, and the clip's colour")
    (is (= "Apply Look" (:history/description r)))
    (testing "nothing for a look or a clip there isn't"
      (is (identical? s (:state (look s :nope id))))
      (is (identical? s (:state (look s :star (random-uuid))))))))

(deftest update-clip-text-test
  (let [s (:state (run (show-state (empty-show)) {:event/type :timeline/add-preset-to-track :item-id :text}))
        clip (ilda-clip-of s)
        edit (fn [v] (run s {:event/type :timeline/update-clip-param :clip-ids #{(:id clip)} :param-key :text :value v}))
        r (edit "DROP")]
    (is (= "LASER" (get-in clip [:params :text])) "a new Text clip starts with the default")
    (is (= "DROP" (get-in (ilda-clip-of (:state r)) [:params :text])))
    (is (= "Edit Clip" (:history/description r)))
    (is (= "“OK”" (get-in (ilda-clip-of (:state (edit "“OK”"))) [:params :text])) "stored as typed: the font folds it only when drawing")
    (is (= "“DROP”" (presets/item-name (ilda-clip-of (:state r)))) "its label is its text")
    (doseq [bad [42 nil]]
      (is (identical? s (:state (edit bad))) (pr-str bad)))))

(def ^:private pa-c1 #uuid "00000000-0000-4000-8000-0000000f00c1")
(def ^:private pa-c2 #uuid "00000000-0000-4000-8000-0000000f00c2")
(def ^:private pa-e1 #uuid "00000000-0000-4000-8000-0000000f00e1")
(def ^:private pa-e7 #uuid "00000000-0000-4000-8000-0000000f00e7")
(def ^:private pa-t1 #uuid "00000000-0000-4000-8000-0000000f0001")

(defn- pa-show []
  (model/normalize-timeline-cue
   {:editor-type :timeline
    :tracks [{:id pa-t1 :type :track :name "Track 1"
              :effects [{:id pa-e7 :effect-id :scale :enabled? true :params {:x-scale 2.0}}]}]
    :items [{:id pa-c1 :type :preset :preset-id :circle :track-id pa-t1 :enabled? true :params {}
             :timeline/start 8.0 :timeline/duration 8.0
             :effects [{:id pa-e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
                        :items [{:id :inner :effect-id :scale :enabled? true :params {}}]}]}
            {:id pa-c2 :type :preset :preset-id :square :track-id pa-t1 :enabled? true :params {} :effects []
             :timeline/start 0.0 :timeline/duration 4.0}]}))

(defn- open-lanes
  [s]
  (into #{} (filter #(= :envelope (first %))) (layout/shown-lanes (show-of s) (editor-defaults/view (get-in s [:ui :timeline-editor u])))))

(defn- opened []
  (let [s0 (-> (show-state (pa-show)) (assoc-in [:ui :timeline-editor u :selection] #{pa-c1}))]
    (:state (run s0 {:event/type :timeline/edit-envelope :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale}))))

(defn- steps [s] (count (get-in s [:history :undo-stack])))

(deftest edit-envelope-opens-its-clips-effects-test
  (let [s1 (opened)
        lane [:envelope pa-c1 pa-e1 :x-scale]
        run-1 (fn [e] (:state (run s1 e)))
        view (fn [s k] (get-in s [:ui :timeline-editor u k]))]
    (is (= #{lane} (open-lanes s1)))
    (is (= [{pa-t1 pa-c1} #{pa-e1}] [(view s1 :open-clips) (view s1 :open-effects)]))
    (testing "adding a curve writes its first point at the marker, at the value it has now: one step, nothing else changed"
      (let [s0 (assoc-in (assoc (show-state (pa-show)) :history {:undo-stack [] :redo-stack [] :transaction nil}) [:ui :timeline-editor u :cursor-beat] 10.0)
            start (double (get-in (pa-show) [:items 0 :timeline/start]))
            edit {:event/type :timeline/edit-envelope :show-id u :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale}
            added (pipeline/run-event s0 edit)
            again (pipeline/run-event added edit)
            back (pipeline/run-event added {:event/type :edit/undo})]
        (is (= {:x-scale [[(- 10.0 start) 0.6]]} (get-in (show-of added) [:items 0 :effects 0 :automation])))
        (is (= (pa-show) (update-in (show-of added) [:items 0 :effects 0] dissoc :automation)))
        (is (= [1 "Add Automation"] [(steps added) (:description (peek (get-in added [:history :undo-stack])))]))
        (is (= 0 (get-in added [:ui :timeline-editor u :auto-point :index])) "picked")
        (is (= (show-of added) (show-of again)) "one there: only opened")
        (is (= (pa-show) (show-of back)))))
    (testing "over keyframes in seconds: at the marker's own beat, at the show's tempo"
      (let [posed (-> (show-state (assoc-in (pa-show) [:items 0 :effects 0 :keyframe-modulator]
                                            (merge kf/default-config {:enabled? true :loop-mode :once :time-unit :seconds :period 1.0
                                                                      :keyframes [{:position 0.0 :params {:x-scale 0.0}} {:position 1.0 :params {:x-scale 2.0}}]})))
                      (assoc-in [:ui :timeline-editor u :cursor-beat] (+ 1.0 (double (get-in (pa-show) [:items 0 :timeline/start]))))
                      (assoc-in [:timing :bpm] 120.0))]
        (is (= [[1.0 0.6]] (get-in (show-of (:state (run posed {:event/type :timeline/edit-envelope :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale})))
                                   [:items 0 :effects 0 :automation :x-scale])))))
    (doseq [[why e] [["an effect that isn't one of c1's" {:effect-instance-id :inner}]
                     ["an unknown parameter" {:param-key :no-such-param}]
                     ["another clip's" {:clip-id pa-c2}]]]
      (is (empty? (open-lanes (:state (run (show-state (pa-show))
                                           (merge {:event/type :timeline/edit-envelope :clip-id pa-c1 :effect-instance-id pa-e1
                                                   :param-key :x-scale}
                                                  e)))))
          why))
    (testing "what is selected doesn't close it"
      (is (= #{lane} (open-lanes (run-1 {:event/type :timeline/select-items :ids [pa-c2] :mode :replace}))))
      (is (= #{lane} (open-lanes (run-1 {:event/type :timeline/clear-selection})))))
    (testing "hidden, its effect closed, its clip closed, and back"
      (is (empty? (open-lanes (run-1 {:event/type :timeline/hide-lane :owner-id pa-c1 :effect-id pa-e1 :param-key :x-scale}))))
      (is (empty? (open-lanes (run-1 {:event/type :timeline/toggle-effect-row :node-id pa-e1}))))
      (let [closed (run-1 {:event/type :timeline/toggle-clip-effects :clip-id pa-c1})]
        (is (empty? (open-lanes closed)))
        (is (= #{lane} (open-lanes (:state (run closed {:event/type :timeline/toggle-clip-effects :clip-id pa-c1})))))))
    (testing "a clip moved to another track stays open there, once"
      (let [t2 (random-uuid)
            moved (-> s1 (update-in [:chains :shows u :tracks] conj {:id t2 :type :track :name "T2"})
                      (run {:event/type :timeline/apply-op :op {:op :move-clips :clip-ids #{pa-c1} :anchor-id pa-c1 :delta 0.0 :to-track t2}}) :state)]
        (is (= {t2 pa-c1} (view moved :open-clips)))))
    (testing "Automate unfolds the folders its effect is in"
      (let [child (random-uuid)
            grouped (-> s1 (update-in [:chains :shows u :items] (partial mapv #(if (= pa-c1 (:id %)) (-> (assoc % :type :group :items [{:id child :type :preset :preset-id :circle :effects (:effects %)}]) (dissoc :effects :preset-id)) %)))
                        (assoc-in [:ui :timeline-editor u :folded-groups] #{child}))]
        (is (empty? (open-lanes grouped)))
        (is (= #{lane} (open-lanes (:state (run grouped {:event/type :timeline/edit-envelope :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale})))))))
    (testing "one clip at a time on a track"
      (is (= {pa-t1 pa-c2} (view (run-1 {:event/type :timeline/toggle-clip-effects :clip-id pa-c2}) :open-clips))))
    (testing "an effect's bar selects its clip and names the card to show, each time anew"
      (let [reveal {:event/type :timeline/reveal-effect :clip-id pa-c1 :node-id pa-e1}
            s2 (run-1 reveal)]
        (is (= [#{pa-c1} {:effect-id pa-e1 :n 1}] [(view s2 :selection) (view s2 :revealed)]))
        (is (= 2 (:n (view (:state (run s2 reveal)) :revealed))))
        (testing "and opens it when it's folded, no other"
          (let [folded (:state (run s1 {:event/type :timeline/fold-cards :effect-ids [pa-e1 nil pa-e7] :fold? true}))]
            (is (= #{pa-e1 pa-e7} (view folded :folded-cards)))
            (is (= #{pa-e7} (view (:state (run folded reveal)) :folded-cards)))
            (is (= #{pa-e1} (view (:state (run folded {:event/type :timeline/fold-cards :effect-ids [pa-e7] :fold? false})) :folded-cards)))))))
    (is (= #{lane} (open-lanes (run-1 {:event/type :timeline/apply-op :op {:op :split-clips :clip-ids #{pa-c1} :at 12.0}})))
        "split: c1 is the left half")))

(deftest deleting-the-clip-closes-its-effects-test
  (let [s1 (opened)
        deleted (:state (run s1 {:event/type :timeline/apply-op :op {:op :delete-clips :clip-ids #{pa-c1}}}))]
    (is (= {} (get-in deleted [:ui :timeline-editor u :open-clips])))
    (is (empty? (open-lanes (:state (run s1 {:event/type :timeline/apply-op
                                             :op {:op :remove-effect :clip-ids #{pa-c1} :effect-instance-ids #{pa-e1}}}))))
        "its effect removed")))

(deftest automate-track-param-adds-or-selects-test
  (let [s0 (assoc (show-state (pa-show)) :history {:undo-stack [] :redo-stack [] :transaction nil})
        ev {:event/type :timeline/automate-track-param :show-id u :track-id pa-t1 :effect-instance-id pa-e7 :param-key :x-scale}
        s1 (:state (events/handle-event-pipeline (assoc ev :state s0)))]
    (is (true? (get-in s1 [:ui :timeline-editor u :automation-mode?])) "turns on Automation Mode")
    (is (= [[pa-e7 :x-scale]] (get-in s1 [:ui :timeline-editor u :shown-lanes pa-t1])) "shows the inline lane")
    (is (empty? (get-in s1 [:history :undo-stack])) "view-only, no undo step")
    (let [s2 (:state (events/handle-event-pipeline (assoc ev :state s1)))]
      (is (= [[pa-e7 :x-scale]] (get-in s2 [:ui :timeline-editor u :shown-lanes pa-t1])) "a second dispatch keeps one lane"))))

(def ^:private pa-f #uuid "00000000-0000-4000-8000-0000000f000f")
(def ^:private pa-e8 #uuid "00000000-0000-4000-8000-0000000f00e8")

(def ^:private master-lane [:master-envelope :slider-1])

(defn- auto-lanes-state []
  (let [folder {:id pa-f :type :group :name "Folder" :collapsed? false
                :effects [{:id pa-e8 :effect-id :set-hue :enabled? true :params {:hue 0.0}
                           :automation {:hue [[0.0 0.0] [8.0 1.0]]}}]}]
    (-> (show-state (-> (pa-show)
                        (assoc-in [:tracks 0 :effects 0 :automation] {:x-scale [[0.0 0.7]]})
                        (update :tracks #(vector (assoc folder :items %)))
                        (assoc :master {:automation {:slider-1 [[0.0 1.0] [8.0 0.5]]}})
                        model/normalize-timeline-cue))
        (assoc-in [:ui :timeline-editor u :automation-mode?] true))))

(defn- lanes-in-view [s]
  (layout/shown-lanes (show-of s) (editor-defaults/view (get-in s [:ui :timeline-editor u]))))

(deftest a-lane-with-points-hides-until-it-is-shown-again-test
  (let [s0 (auto-lanes-state)
        track-lane [:track-envelope pa-t1 pa-e7 :x-scale]
        folder-lane [:track-envelope pa-f pa-e8 :hue]
        all #{track-lane folder-lane master-lane}
        track {:owner-id pa-t1 :effect-id pa-e7 :param-key :x-scale}
        folder {:owner-id pa-f :effect-id pa-e8 :param-key :hue}
        automate {:event/type :timeline/automate-track-param :track-id pa-f :effect-instance-id pa-e8 :param-key :hue}]
    (is (= all (lanes-in-view s0)))
    (doseq [[lane hide show] [[track-lane (assoc track :event/type :timeline/hide-lane) (assoc track :event/type :timeline/show-lane)]
                              [folder-lane (assoc folder :event/type :timeline/hide-lane) (assoc folder :event/type :timeline/show-lane)]
                              [folder-lane (assoc folder :event/type :timeline/hide-lane) automate]
                              [master-lane {:event/type :timeline/hide-master-lane :slot :slider-1}
                               {:event/type :timeline/show-master-lane :slot :slider-1}]]]
      (let [selected (assoc-in s0 [:ui :timeline-editor u :auto-selection] {:lanes [lane] :start 0.0 :end 4.0})
            hidden (:state (run selected hide))
            twice (:state (run hidden hide))
            back (:state (run twice show))]
        (is (= (disj all lane) (lanes-in-view hidden) (lanes-in-view twice)) (str "hidden: " lane))
        (is (nil? (get-in hidden [:ui :timeline-editor u :auto-selection])) "and out of the time selection")
        (is (= (show-of s0) (show-of hidden)) "its points are kept")
        (is (= all (lanes-in-view back)) (str (:event/type show) " shows it again"))
        (is (= [1] (distinct (map count (vals (get-in back [:ui :timeline-editor u :shown-lanes]))))) "once")))))

(def ^:private env-lane [:envelope pa-c1 pa-e1 :x-scale])
(def ^:private track-lane [:track-envelope pa-t1 pa-e7 :x-scale])

(defn- auto-sel-state []
  (let [opened (opened)
        cue (model/apply-op (show-of opened) {:op :set-track-envelope :track-id pa-t1 :effect-instance-id pa-e7 :param-key :x-scale
                                       :edit :add :point [0.0 0.7]})]
    (-> (show-state opened cue)
        (update-in [:ui :timeline-editor u] dissoc :auto-point)
        (assoc-in [:ui :timeline-editor u :automation-mode?] true)
        (assoc-in [:ui :timeline-editor u :shown-lanes pa-t1] [[pa-e7 :x-scale]])
        (assoc-in [:ui :timeline-prefs :snap] {:enabled? true :value 0.25}))))

(defn- auto-sel [s] (get-in s [:ui :timeline-editor u :auto-selection]))

(defn- select-auto [s & {:as more}]
  (:state (run s (merge {:event/type :timeline/select-automation :lanes [env-lane] :start 9.1 :end 10.9 :snap? true} more))))

(deftest select-automation-test
  (let [s0 (auto-sel-state)
        s1 (select-auto s0)]
    (is (= {:lanes [env-lane] :start 9.0 :end 11.0} (auto-sel s1)) "snapped to the grid")
    (is (= {:lanes [env-lane] :start 9.1 :end 10.9} (auto-sel (select-auto s0 :snap? false))) "the shortcut held: not")
    (is (= {:lanes [env-lane track-lane] :start 9.0 :end 11.0} (auto-sel (select-auto s0 :lanes [env-lane track-lane]))) "across lanes")
    (is (= {:lanes [env-lane] :start 9.0 :end 14.0} (auto-sel (select-auto s1 :start 14.0 :end 14.0 :extend? true)))
        "Shift-click extends it")
    (is (= {:lanes [env-lane track-lane] :start 7.0 :end 11.0}
           (auto-sel (select-auto s1 :lanes [track-lane] :start 7.0 :end 7.0 :extend? true))))
    (is (nil? (auto-sel (select-auto s0 :start 9.9 :end 10.1))) "nothing left once snapped: none")
    (is (nil? (auto-sel (select-auto s0 :lanes [:nope [:envelope pa-c2 pa-e1 :x-scale]]))) "no lane shown: none")
    (is (= [track-lane] (:lanes (auto-sel (select-auto s0 :lanes [:nope track-lane])))) "only the lanes shown")
    (is (= (show-of s0) (show-of s1)) "the show is untouched")
    (let [cleared (:state (run s1 {:event/type :timeline/clear-automation-selection}))]
      (is (nil? (auto-sel cleared)))
      (is (seq (open-lanes cleared)) "the envelope stays open"))))

(deftest one-current-selection-test
  (let [live (fn [s] (into #{} (keep (fn [[k v]] (when (seq v) k)))
                           (select-keys (get-in s [:ui :timeline-editor u]) [:selection :auto-selection :auto-point :time-selection :range])))
        do! (fn [s event] (:state (run s event)))
        time {:event/type :timeline/select-time :from 1.0 :to 3.0 :lanes [{:track pa-t1}]}
        range {:event/type :timeline/select-range :track-id pa-t1 :start 1.0 :end 3.0}
        clip {:event/type :timeline/select-items :ids [pa-c2] :mode :replace}
        point {:event/type :timeline/select-point :lane track-lane :beat 0.0 :index 0}
        s0 (-> (auto-sel-state)
               (assoc-in [:ui :timeline-editor u :selection] #{pa-c1})
               (update-in [:chains :shows u] model/apply-op {:op :set-loop :enabled? true :start 0.0 :duration 4.0}))]
    (doseq [[label event expected]
            [["a clip" clip #{:selection}]
             ["a clip added" (assoc clip :mode :add) #{:selection}]
             ["a clip toggled" (assoc clip :mode :toggle) #{:selection}]
             ["a clip added to the show" {:event/type :timeline/add-preset-to-track :item-id :star :track-id pa-t1 :start 20.0} #{:selection}]
             ["a clip's effect" {:event/type :timeline/reveal-effect :clip-id pa-c1 :node-id pa-e1} #{:selection}]
             ["nothing" {:event/type :timeline/clear-selection} #{}]
             ["time" time #{:time-selection}]
             ["the loop" {:event/type :timeline/select-loop} #{:time-selection}]
             ["a range for takes" range #{:range}]]
            [before s] {"automation" (select-auto s0 :lanes [track-lane]) "time" (do! s0 time)}]
      (is (= expected (live (do! s event))) (str label ", after " before)))
    (is (= #{:time-selection} (live (-> s0 (do! range) (do! time)))) "time, after a range")
    (is (= #{:time-selection} (live (-> s0 (do! (assoc time :to 1.0)) (do! {:event/type :timeline/nudge-selection :direction :right :extend? true}))))
        "Shift+arrow gives the time a length: it replaces the clips")
    (doseq [event [time range]]
      (is (= #{:auto-selection} (live (select-auto (do! s0 event) :lanes [track-lane]))) "automation, after time or a range")
      (is (= #{:auto-point} (live (-> s0 (do! event) (do! point)))) "a point, after time or a range"))
    (is (= #{:auto-point :selection} (live (do! s0 point))) "a point keeps the clips too")
    (is (= #{:auto-selection :selection} (live (select-auto s0)))
        "automation keeps the clips, whose effects' card stays open")))

(deftest move-automation-selection-test
  (let [s1 (select-auto (auto-sel-state))
        move (fn [s by] (auto-sel (:state (run s {:event/type :timeline/move-automation-selection :by by}))))]
    (is (= {:lanes [env-lane] :start 10.0 :end 12.0} (move s1 1.0)))
    (is (= {:lanes [env-lane] :start 0.0 :end 2.0} (move s1 -12.0)) "never before 0")
    (is (= (auto-sel s1) (move s1 ##NaN)) "a bad value moves nothing")
    (is (nil? (move (auto-sel-state) 1.0)) "no selection: none")))

(deftest prune-drops-a-gone-lane-from-the-selection-test
  (let [s1 (select-auto (auto-sel-state) :lanes [env-lane track-lane])]
    (is (= [track-lane] (:lanes (auto-sel (:state (run s1 {:event/type :timeline/toggle-clip-effects :clip-id pa-c1}))))) "its clip's effects closed")
    (is (= [env-lane] (:lanes (auto-sel (:state (run s1 {:event/type :timeline/apply-op :op {:op :remove-effect :track-id pa-t1 :effect-instance-ids #{pa-e7}}})))))
        "removing the effect drops its track envelope lane")
    (let [only-env (select-auto (auto-sel-state))]
      (is (nil? (auto-sel (:state (run only-env {:event/type :timeline/apply-op :op {:op :delete-clips :clip-ids #{pa-c1}}}))))
          "its last lane gone: no selection"))))

(deftest a-lanes-menu-copies-and-pastes-that-lane-test
  (let [curved [[8.0 0.0 0.5] [10.0 1.0]]
        s0 (-> (auto-sel-state)
               (assoc-in [:chains :shows u :master :automation :slider-1] curved)
               (assoc-in [:ui :timeline-editor u :auto-selection] {:lanes [env-lane] :start 8.0 :end 10.0}))
        copied (:state (run s0 {:event/type :timeline/copy-automation :lane [:master-envelope :slider-1]}))
        pasted (:state (run copied {:event/type :timeline/paste-automation :lane [:master-envelope :slider-2]}))]
    (is (= curved (get-in (show-of pasted) [:master :automation :slider-2]))
        "the lane clicked, not the selection's first, with its bend")))

(deftest showing-a-lane-unfolds-its-track-test
  (let [folded (:state (run (auto-sel-state) {:event/type :timeline/toggle-fold-lanes :track-id pa-t1}))
        shown (:state (run folded {:event/type :timeline/show-lane :owner-id pa-t1 :effect-id pa-e7 :param-key :x-scale}))]
    (is (= #{pa-t1} (get-in folded [:ui :timeline-editor u :folded-lanes])))
    (is (= #{} (get-in shown [:ui :timeline-editor u :folded-lanes])))))

(defn- folded-curve-state []
  (assoc-in (auto-sel-state) [:ui :timeline-editor u :folded-lanes] #{}))

(deftest a-lane-hidden-from-view-leaves-the-selection-test
  (let [s1 (select-auto (folded-curve-state) :lanes [env-lane track-lane])]
    (is (= [env-lane track-lane] (:lanes (auto-sel s1))) "unfolded: both lanes are shown")
    (let [folded (:state (run s1 {:event/type :timeline/toggle-fold-lanes :track-id pa-t1}))]
      (is (= [env-lane] (:lanes (auto-sel folded))) "track lanes folded: the track envelope lane is gone from it")
      (is (nil? (auto-sel (select-auto folded :lanes [track-lane]))) "and can't be selected")
      (let [stale (-> folded
                      (assoc-in [:ui :timeline-editor u :auto-selection] {:lanes [track-lane] :start 9.0 :end 11.0})
                      (assoc-in [:ui :timeline-editor u :selection] #{pa-c2}))
            r (run stale {:event/type :timeline/delete-automation-selection})
            pts (get-in (show-of (:state r)) [:tracks 0 :effects 0 :automation :x-scale])]
        (is (= [[0.0 0.7]] pts) "nothing is written into the hidden lane")
        (is (not-any? #(= pa-c2 (:id %)) (:items (show-of (:state r)))) "Delete deletes the selected clips, as without one")))))

(def ^:private pa-env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(defn- with-pa-envelope [s]
  (update-in s [:chains :shows u :items]
             (fn [items] (mapv #(cond-> % (= pa-c1 (:id %)) (assoc-in [:effects 0 :automation] {:x-scale pa-env-pts})) items))))

(defn- pa-env [s] (get-in (some #(when (= pa-c1 (:id %)) %) (:items (show-of s))) [:effects 0 :automation :x-scale]))

(defn- round-pts [pts] (mapv (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p)) pts))

(deftest delete-automation-selection-test
  (let [s0 (with-pa-envelope (auto-sel-state))
        delete (fn [s] (run s {:event/type :timeline/delete-automation-selection}))]
    (doseq [[start end pts] [[9.0 11.0 [[0.0 0.55] [1.0 0.5875] [3.0 0.6625] [4.0 0.7] [8.0 0.55]]]
                             [10.0 14.0 [[0.0 0.55] [2.0 0.625] [6.0 0.625] [8.0 0.55]]]
                             [4.0 20.0 [[0.0 0.55] [8.0 0.55]]]]]
      (let [r (delete (select-auto s0 :start start :end end :snap? false))]
        (is (= pts (round-pts (pa-env (:state r)))) (str "[" start ", " end "]"))
        (is (= "Delete Automation" (:history/description r)))))
    (let [r (delete (select-auto s0 :lanes [env-lane track-lane] :start 9.0 :end 11.0))
          pts (get-in (show-of (:state r)) [:tracks 0 :effects 0 :automation :x-scale])]
      (is (= [[0.0 0.55] [1.0 0.5875] [3.0 0.6625] [4.0 0.7] [8.0 0.55]] (round-pts (pa-env (:state r)))))
      (is (= [[0.0 0.7] [9.0 0.7] [11.0 0.7]] (round-pts pts)) "the track envelope's, at its show beats")
      (is (= "Delete Automation" (:history/description r)) "both lanes, one step")
      (is (= {:lanes [env-lane track-lane] :start 9.0 :end 11.0} (auto-sel (:state r))) "the selection stays"))
    (is (= "Delete Clip" (:history/description (delete s0))) "no time selection: the selected clips, as Delete")))

(defn- simplify [s & {:as more}]
  (run s (merge {:event/type :timeline/simplify-automation} more)))

(def ^:private dense-pts
  (mapv (fn [i] [(double i) (if (even? i) 0.5 0.505)]) (range 9)))

(defn- dense-state []
  (-> (auto-lanes-state)
      (assoc-in [:chains :shows u :master :automation :slider-1] dense-pts)
      (assoc-in [:chains :shows u :tracks 0 :effects 0 :automation :hue] dense-pts)))

(defn- master-pts [s] (get-in (show-of s) [:master :automation :slider-1]))

(defn- folder-pts [s] (get-in (show-of s) [:tracks 0 :effects 0 :automation :hue]))

(deftest simplify-automation-test
  (let [s0 (dense-state)
        folder-lane [:track-envelope pa-f pa-e8 :hue]
        select (fn [s lanes start end] (assoc-in s [:ui :timeline-editor u :auto-selection] {:lanes lanes :start start :end end}))]
    (testing "a lane's menu, no time selection: the whole lane"
      (let [r (simplify s0 :lane master-lane)]
        (is (= [[0.0 0.5] [8.0 0.5]] (master-pts (:state r))))
        (is (= dense-pts (folder-pts (:state r))) "no other lane")
        (is (some? (:history/description r)) "one undo step")))
    (testing "in the time selection: its span only"
      (let [s (:state (simplify (select s0 [master-lane] 2.0 6.0) :lane master-lane))]
        (is (= [0.0 1.0 2.0 6.0 7.0 8.0] (mapv first (master-pts s))))))
    (testing "a selection on another lane doesn't cut this one's"
      (is (= [[0.0 0.5] [8.0 0.5]] (master-pts (:state (simplify (select s0 [folder-lane] 2.0 6.0) :lane master-lane))))))
    (testing "a shaped point is kept, and doesn't stop the rest"
      (let [s (assoc-in s0 [:chains :shows u :master :automation :slider-1 4] [4.0 0.5 0.5])]
        (is (= [[0.0 0.5] [4.0 0.5 0.5] [5.0 0.505] [8.0 0.5]] (master-pts (:state (simplify s :lane master-lane)))))))
    (testing "nothing to thin, or no lane: no step"
      (is (nil? (:history/description (simplify (auto-lanes-state) :lane master-lane))))
      (is (nil? (:history/description (simplify s0)))))))

(deftest toggle-draw-mode-test
  (let [s0 (show-state (pa-show))
        s1 (:state (run s0 {:event/type :timeline/toggle-draw-mode}))
        s2 (:state (run s1 {:event/type :timeline/toggle-draw-mode}))]
    (is (true? (get-in s1 [:ui :timeline-editor u :draw-mode?])))
    (is (false? (get-in s2 [:ui :timeline-editor u :draw-mode?])))
    (is (= (show-of s0) (show-of s2)) "the show is untouched")))

(defn- automated-state []
  (let [cue (-> (pa-show)
                (model/apply-op {:op :set-envelope :clip-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale
                                 :edit :add :point [0.0 0.6]})
                (model/apply-op {:op :set-track-envelope :track-id pa-t1 :effect-instance-id pa-e7 :param-key :x-scale
                                 :edit :add :point [0.0 0.7]}))]
    (assoc (show-state cue) :history {:undo-stack [] :redo-stack [] :transaction nil})))

(defn- off-keys [s] (automation/off-keys (show-of s)))

(def ^:private clip-fx
  {:domain :timeline-items :entity-key [:show u] :effect-path [0 :effects 0] :effect-instance-id pa-e1 :owner-id pa-c1})

(deftest editing-an-automated-param-overrides-it-test
  (let [s0 (automated-state)]
    (testing "a slider drag: one undo step, coalesced, with its override"
      (let [drag #(merge clip-fx {:event/type :chain/update-param :param-key :x-scale :value % :history/coalesce-key [:drag pa-e1]})
            s2 (-> s0 (pipeline/run-event (drag 1.5)) (pipeline/run-event (drag 2.0)))
            back (pipeline/run-event s2 {:event/type :edit/undo})]
        (is (= 2.0 (get-in (show-of s2) [:items 0 :effects 0 :params :x-scale])))
        (is (= #{[pa-e1 :x-scale]} (off-keys s2)))
        (is (= [[0.0 0.6]] (get-in (show-of s2) [:items 0 :effects 0 :automation :x-scale])) "the envelope is kept")
        (is (= 1 (steps s2)))
        (is (= 1.0 (get-in (show-of back) [:items 0 :effects 0 :params :x-scale])) "undo: the value")
        (is (= #{} (off-keys back)) "and the override")))
    (testing "a text entry"
      (let [s1 (pipeline/run-event s0 (merge clip-fx {:event/type :chain/update-param-from-text :param-key :x-scale
                                            :min -5.0 :max 5.0 :is-int? false :text "1.5"}))]
        (is (= #{[pa-e1 :x-scale]} (off-keys s1)))
        (is (= 1 (steps s1)))))
    (testing "a parameter with no automation: no override"
      (let [s1 (pipeline/run-event s0 (merge clip-fx {:event/type :chain/update-param :param-key :y-scale :value 1.5}))]
        (is (= 1.5 (get-in (show-of s1) [:items 0 :effects 0 :params :y-scale])))
        (is (= #{} (off-keys s1)))))
    (testing "∿ on a track effect's automated parameter"
      (let [s1 (pipeline/run-event s0 {:event/type :modulator/toggle :domain :timeline-tracks :entity-key [:show u]
                             :effect-instance-id pa-e7 :owner-id pa-t1 :param-key :x-scale :fx/event true
                             :param-spec {:key :x-scale :type :float :min -5.0 :max 5.0 :default 1.0}})
            back (pipeline/run-event s1 {:event/type :edit/undo})]
        (is (map? (get-in (show-of s1) [:tracks 0 :effects 0 :params :x-scale])) "a modulator")
        (is (= #{[pa-e7 :x-scale]} (off-keys s1)))
        (is (= [[0.0 0.7]] (get-in (show-of s1) [:tracks 0 :effects 0 :automation :x-scale])) "its inline envelope is kept")
        (is (= 1 (steps s1)))
        (is (= #{} (off-keys back)))
        (is (= 2.0 (get-in (show-of back) [:tracks 0 :effects 0 :params :x-scale])))))))

(defn- marker-state
  [beat writes?]
  (cond-> (assoc-in (automated-state) [:ui :timeline-editor u :cursor-beat] beat)
    writes? (pipeline/run-event {:event/type :timeline/toggle-write-curves :show-id u :effect-instance-id pa-e1})))

(defn- marker-fx [s] (get-in (show-of s) [:items 0 :effects 0]))

(deftest a-stopped-edit-sets-a-point-at-the-marker-test
  (let [start (double (get-in (show-of (automated-state)) [:items 0 :timeline/start]))
        s0 (marker-state (+ start 2.0) true)
        drag #(merge clip-fx {:event/type :chain/update-param :param-key :x-scale :value % :history/coalesce-key [:drag pa-e1]})]
    (testing "a drag: one point, one step, the param and the curve's switch untouched"
      (let [s1 (-> s0 (pipeline/run-event (drag 1.5)) (pipeline/run-event (drag 2.0)))
            back (pipeline/run-event s1 {:event/type :edit/undo})]
        (is (= [[0.0 0.6] [2.0 0.7]] (get-in (marker-fx s1) [:automation :x-scale])))
        (is (= 1.0 (get-in (marker-fx s1) [:params :x-scale])))
        (is (= #{} (off-keys s1)))
        (is (= 1 (steps s1)))
        (is (= (show-of s0) (show-of back)))))
    (testing "two axes of a visual editor at once, one without a curve"
      (let [s1 (pipeline/run-event s0 (merge clip-fx {:event/type :chain/update-spatial-params :point-id :p :x 2.0 :y 3.0
                                                      :param-map {:p {:x :x-scale :y :y-scale}}}))]
        (is (= {:x-scale [[0.0 0.6] [2.0 0.7]] :y-scale [[2.0 0.8]]} (:automation (marker-fx s1))))
        (is (= 1 (steps s1)))))
    (testing "paused is not playing"
      (is (= [[0.0 0.6] [2.0 0.7]]
             (get-in (marker-fx (pipeline/run-event (update s0 :playback assoc :playing? true :active-cues {[:show u] {:paused? true}}) (drag 2.0)))
                     [:automation :x-scale]))))
    (testing "nor is held, by BLACKOUT or Stop"
      (is (= [[0.0 0.6] [2.0 0.7]]
             (get-in (marker-fx (pipeline/run-event (update s0 :playback assoc :playing? false :active-cues {[:show u] {:run :r}}) (drag 2.0)))
                     [:automation :x-scale]))))
    (testing "a colour: a curve each"
      (let [colour (-> s0
                       (assoc-in [:chains :shows u :items 0 :effects 0] {:id pa-e1 :effect-id :set-color :enabled? true :params {:red 1.0 :green 1.0 :blue 1.0}})
                       (pipeline/run-event (merge clip-fx {:event/type :chain/update-color-param :color [0.5 0.25 1.0]})))]
        (is (= {:red [[2.0 0.5]] :green [[2.0 0.25]]} (:automation (marker-fx colour))) "blue didn't move")))
    (testing "the static value of a modulator switched off"
      (let [off {:type :sine :active? false :value 1.0 :min 0.5 :max 2.0}
            s1 (pipeline/run-event (assoc-in s0 [:chains :shows u :items 0 :effects 0 :params :y-scale] off)
                                   (merge clip-fx {:event/type :modulator/update-static-value :param-key :y-scale :value 3.0}))]
        (is (= [[2.0 0.8]] (get-in (marker-fx s1) [:automation :y-scale])))
        (is (= off (get-in (marker-fx s1) [:params :y-scale])))))
    (testing "typed text, and a reset"
      (is (= [[0.0 0.6] [2.0 0.7]]
             (get-in (marker-fx (pipeline/run-event s0 (merge clip-fx {:event/type :chain/update-param-from-text :param-key :x-scale
                                                                        :min -5.0 :max 5.0 :is-int? false :text "2"})))
                     [:automation :x-scale])))
      (is (= [[0.0 0.6] [2.0 0.5]]
             (get-in (marker-fx (pipeline/run-event s0 (merge clip-fx {:event/type :chain/reset-params :defaults-map {:x-scale 0.0}})))
                     [:automation :x-scale]))))
    (testing "a track's effect, in show beats"
      (let [s1 (-> (marker-state 3.0 false)
                   (pipeline/run-event {:event/type :timeline/toggle-write-curves :show-id u :effect-instance-id pa-e7})
                   (pipeline/run-event {:event/type :chain/update-param :domain :timeline-tracks :entity-key [:show u] :effect-path [0 :effects 0]
                                        :effect-instance-id pa-e7 :owner-id pa-t1 :param-key :x-scale :value 0.0}))]
        (is (= [[0.0 0.7] [3.0 0.5]] (get-in (show-of s1) [:tracks 0 :effects 0 :automation :x-scale])))))))

(deftest an-edit-overrides-without-write-curves-or-while-playing-test
  (let [edit (merge clip-fx {:event/type :chain/update-param :param-key :x-scale :value 2.0})]
    (doseq [[why s0] [["◆ on, then off" (pipeline/run-event (marker-state 2.0 true) {:event/type :timeline/toggle-write-curves :show-id u :effect-instance-id pa-e1})]
                      ["playing" (update (marker-state 2.0 true) :playback assoc :playing? true :active-cues {[:show u] {:paused? false}})]]]
      (let [s1 (pipeline/run-event s0 edit)]
        (is (= #{[pa-e1 :x-scale]} (off-keys s1)) why)
        (is (= [[0.0 0.6]] (get-in (marker-fx s1) [:automation :x-scale])) why)
        (is (= 2.0 (get-in (marker-fx s1) [:params :x-scale])) why)))))

(deftest a-point-is-selected-and-deleted-test
  (let [lane [:envelope pa-c1 pa-e1 :x-scale]
        start (double (get-in (show-of (automated-state)) [:items 0 :timeline/start]))
        s1 (pipeline/run-event (pipeline/run-event (automated-state) {:event/type :timeline/edit-envelope :show-id u :clip-id pa-c1
                                                                      :effect-instance-id pa-e1 :param-key :x-scale})
                               {:event/type :timeline/select-point :show-id u :lane lane :beat start :index 0})
        view #(get-in % [:ui :timeline-editor u])]
    (is (= {:lane lane :beat 0.0 :index 0} (:auto-point (view s1))))
    (is (= start (:cursor-beat (view s1))) "the marker goes to it")
    (doseq [event [{:event/type :timeline/set-cursor-beat :beat 6.0} {:event/type :timeline/seek :beat 6.0}
                   {:event/type :timeline/select-items :ids [pa-c1] :mode :replace} {:event/type :timeline/select-track :track-id pa-t1}
                   {:event/type :timeline/toggle-clip-effects :clip-id pa-c1}
                   {:event/type :timeline/hide-lane :owner-id pa-c1 :effect-id pa-e1 :param-key :x-scale}
                   {:event/type :timeline/select-automation :lanes [lane] :start start :end (+ start 2.0)}]]
      (is (nil? (:auto-point (view (pipeline/run-event s1 (assoc event :show-id u))))) (str event)))
    (is (= [8.0 {:lane lane :beat 8.0 :index 1}]
           ((juxt #(- (:cursor-beat %) start) :auto-point)
            (view (-> s1 (assoc-in [:chains :shows u :items 0 :effects 0 :automation :x-scale] [[0.0 0.6] [8.0 0.5]])
                      (pipeline/run-event {:event/type :timeline/select-point :show-id u :lane lane :beat (+ start 9.0)})))))
        "dragged past the clip's end: where it was held")
    (is (nil? (:automation (marker-fx (pipeline/run-event s1 {:event/type :timeline/delete-point :show-id u})))))))

(deftest a-shape-is-of-the-selection-or-of-the-segment-test
  (let [start (double (get-in (show-of (automated-state)) [:items 0 :timeline/start]))
        pts [[0.0 0.1] [1.0 0.5] [2.0 0.9]]
        s0 (-> (automated-state)
               (assoc-in [:chains :shows u :items 0 :effects 0 :automation] {:x-scale pts :y-scale pts}))
        [x y :as lanes] (mapv #(vector :envelope pa-c1 pa-e1 %) [:x-scale :y-scale])
        shapes (fn [s k] (mapv #(nth % 2 nil) (get-in (marker-fx s) [:automation k])))
        shape {:event/type :timeline/shape-automation :show-id u :lane x :shape :exp-grow}
        selected (assoc-in s0 [:ui :timeline-editor u :auto-selection] {:lanes lanes :start start :end (+ start 2.0)})]
    (is (= [[nil :exp-grow nil] [nil nil nil]]
           (mapv #(shapes (pipeline/run-event (assoc-in selected [:ui :timeline-editor u :auto-selection :end] (+ start 1.0)) (assoc shape :beat (+ start 1.5))) %)
                 [:x-scale :y-scale]))
        "beside the selection: only the segment clicked")
    (is (= [[nil :exp-grow nil] [nil nil nil]] (mapv #(shapes (pipeline/run-event s0 (assoc shape :beat (+ start 1.5))) %) [:x-scale :y-scale])))
    (let [s1 (pipeline/run-event selected (assoc shape :beat (+ start 0.5) :lane y))]
      (is (= [[:exp-grow :exp-grow nil] [:exp-grow :exp-grow nil]] (mapv #(shapes s1 %) [:x-scale :y-scale])))
      (is (= 1 (steps s1))))
    (testing "Insert Sine: over the time selected, on its lane only"
      (let [s1 (pipeline/run-event selected {:event/type :timeline/insert-shape :show-id u :lane x :shape :sine :cycles 1})
            points (get-in (marker-fx s1) [:automation :x-scale])
            at (fn [beat] (some (fn [[b v]] (when (< (abs (- beat (double b))) 1e-9) (/ (Math/round (* 1e6 (double v))) 1e6))) points))]
        (is (= [0.5 1.0 0.5] (map at [0.5 1.0 1.5])))
        (is (= pts (get-in (marker-fx s1) [:automation :y-scale])))
        (is (= 1 (steps s1)))))))

(deftest a-recorded-effect-is-not-overridden-test
  (let [recording (fn [s arm?] (-> s
                                   (assoc-in [:recording :settings :automation-arm?] arm?)
                                   (assoc-in [:recording :session] {:id (random-uuid) :show-id u :key [:show u] :routes {}})))
        drag (merge clip-fx {:event/type :chain/update-param :param-key :x-scale :value 1.5})
        track-drag {:event/type :chain/update-param :domain :timeline-tracks :entity-key [:show u] :effect-path [0 :effects 0]
                    :effect-instance-id pa-e7 :owner-id pa-t1 :param-key :x-scale :value 1.5}]
    (testing "Automation Arm on, the show recording: a hand edit records, so nothing is overridden (C-4.6)"
      (let [s1 (pipeline/run-event (recording (automated-state) true) drag)
            s2 (pipeline/run-event (recording (automated-state) true) track-drag)]
        (is (= 1.5 (get-in (show-of s1) [:items 0 :effects 0 :params :x-scale])) "the value is written")
        (is (= #{} (off-keys s1)) "a clip effect's envelope stays on")
        (is (= #{} (off-keys s2)) "and a track effect's curve")))
    (testing "the arm off while recording: the edit overrides, as P2.5's"
      (is (= #{[pa-e1 :x-scale]} (off-keys (pipeline/run-event (recording (automated-state) false) drag)))))
    (testing "a session stopping overrides again"
      (is (= #{[pa-e1 :x-scale]} (off-keys (pipeline/run-event (assoc-in (recording (automated-state) true) [:recording :session :stop] {:t 0})
                                                     drag)))))))

(deftest grid-edits-never-override-test
  (let [fx {:id pa-e1 :effect-id :scale :enabled? true :params {:x-scale 1.0}
            :automation {:x-scale [[0.0 0.6]]}}
        s0 (-> (automated-state) (tg/assoc-fx-in [0 0] [:items] [fx]))
        s1 (pipeline/run-event s0 {:event/type :chain/update-param :domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                         :effect-instance-id pa-e1 :param-key :x-scale :value 2.0})]
    (is (= 2.0 (get-in s1 (tg/fx-path s1 [0 0] :items 0 :params :x-scale))) "the value is written")
    (is (nil? (get-in s1 (tg/fx-path s1 [0 0] :items 0 :automation-off))) "never an override on the grid")
    (is (= #{} (off-keys s1)) "nor on the show that shares its id"))
  (testing "a grid cell's timeline cue, edited in the timeline's domain, is no show: no override"
    (let [cue (show-of (automated-state))
          s0 (-> (automated-state) (tg/with-cue [1 1] cue))
          s1 (pipeline/run-event s0 (assoc clip-fx :entity-key (tg/ck 1 1) :event/type :chain/update-param :param-key :x-scale :value 2.0))]
      (is (= 2.0 (get-in s1 (tg/cue-path s1 [1 1] :items 0 :effects 0 :params :x-scale))))
      (is (= #{} (automation/off-keys (get-in s1 (tg/cue-path s1 [1 1]))))))))

(deftest a-keyframe-edit-of-an-automated-param-overrides-it-test
  (let [kfs {:enabled? true
             :keyframes [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.0} :interpolation :linear}
                         {:position 0.5 :params {:x-scale 1.5 :y-scale 1.0} :interpolation :linear}]}
        s0 (update-in (automated-state) [:chains :shows u :items 0 :effects 0] assoc :keyframe-modulator kfs)
        kf-edit (merge clip-fx {:event/type :keyframe/update-param :keyframe-idx 1 :param-key :x-scale :value 2.0})
        s1 (pipeline/run-event s0 kf-edit)
        back (pipeline/run-event s1 {:event/type :edit/undo})]
    (is (= 2.0 (get-in (show-of s1) [:items 0 :effects 0 :keyframe-modulator :keyframes 1 :params :x-scale])))
    (is (= #{[pa-e1 :x-scale]} (off-keys s1)) "a keyframe's value is a hand edit too")
    (is (= 1 (steps s1)))
    (is (= #{} (off-keys back)))
    (testing "a keyframe value of a key with no automation: no override"
      (is (= #{} (off-keys (pipeline/run-event s0 (assoc kf-edit :param-key :y-scale :value 1.5))))))
    (testing "selecting a keyframe is no edit of a value"
      (is (= #{} (off-keys (pipeline/run-event s0 (merge clip-fx {:event/type :keyframe/select :keyframe-idx 1}))))))))

(deftest a-reordering-value-drag-overrides-only-its-parameter-test
  (let [kfs (mapv (fn [[p x y]] {:position p :params {:x-scale x :y-scale y} :interpolation :linear})
                  [[0.0 1.0 1.0] [0.5 1.5 2.0] [1.0 2.0 3.0]])
        s0 (update-in (automated-state) [:chains :shows u :items 0 :effects 0] merge
                      {:keyframe-modulator {:enabled? true :keyframes kfs}
                       :automation {:x-scale [[0.0 0.5]] :y-scale [[0.0 0.5]]}})
        move (merge clip-fx {:event/type :keyframe/move :keyframe (first kfs) :new-position 0.75})
        s1 (pipeline/run-event s0 (assoc move :param-key :x-scale :value 2.5))]
    (is (= [[0.5 1.5] [0.75 2.5] [1.0 2.0]]
           (mapv (juxt :position (comp :x-scale :params)) (get-in (show-of s1) [:items 0 :effects 0 :keyframe-modulator :keyframes]))))
    (is (= #{[pa-e1 :x-scale]} (off-keys s1)))
    (is (= 1 (steps s1)))
    (is (= #{} (off-keys (pipeline/run-event s0 move))) "moved in time only: no value edited")))

(deftest nudge-moves-one-grid-step-test
  (let [s0 (-> (show-state (pa-show))
               (assoc-in [:ui :timeline-prefs :snap] {:enabled? true :value 4.0})
               (assoc-in [:ui :timeline-editor u :selection] #{pa-c1}))
        s1 (:state (run s0 {:event/type :timeline/nudge-selection :direction :right :extend? false}))
        moved (some #(when (= pa-c1 (:id %)) %) (:items (show-of s1)))]
    (is (= 12.0 (:timeline/start moved)) "moved a full 1-bar (4.0 beat) grid step without snapping back")))

(deftest duplicate-advances-selection-and-time-selection-test
  (let [s0 (-> (show-state (pa-show))
               (assoc-in [:ui :timeline-editor u :time-selection] {:from 8.0 :to 16.0 :lanes [{:track pa-t1}]})
               (assoc-in [:ui :timeline-editor u :selection] #{}))
        r1 (run s0 {:event/type :timeline/duplicate-region})
        s1 (:state r1)
        ts1 (get-in s1 [:ui :timeline-editor u :time-selection])]
    (is (= {:from 16.0 :to 24.0 :lanes [{:track pa-t1 :take nil}]} ts1))
    (is (= 1 (count (get-in s1 [:ui :timeline-editor u :selection]))))
    (is (not= #{pa-c1} (get-in s1 [:ui :timeline-editor u :selection])) "selection moved to copy")))

(deftest cut-copy-paste-region-round-trip-test
  (let [s0 (-> (show-state (pa-show))
               (assoc-in [:ui :timeline-editor u :time-selection] {:from 8.0 :to 16.0 :lanes [{:track pa-t1}]})
               (assoc-in [:ui :timeline-editor u :cursor-beat] 0.0))
        cut-res (run s0 {:event/type :timeline/cut-region})
        s1 (:state cut-res)
        paste-res (run (-> s1
                           (assoc-in [:ui :timeline-editor u :cursor-beat] 2.0)
                           (update-in [:ui :timeline-editor u] dissoc :time-selection))
                       {:event/type :timeline/paste-region})
        pasted (filter #(= pa-t1 (:track-id %)) (:items (show-of (:state paste-res))))]
    (is (some? (:clipboard/write cut-res)))
    (is (= [[0.0 4.0]] (mapv (juxt :timeline/start :timeline/duration) (filter #(= pa-t1 (:track-id %)) (:items (show-of s1))))))
    (is (= [[0.0 2.0] [2.0 8.0]] (sort-by first (mapv (juxt :timeline/start :timeline/duration) pasted))))))

(def ^:private pa-t2 #uuid "00000000-0000-4000-8000-0000000f0002")

(defn- picked-state
  [middle]
  (let [clip (fn [id preset-id track from to]
               {:id id :type :preset :preset-id preset-id :track-id track :enabled? true :params {} :effects []
                :timeline/start from :timeline/duration (- to from)})]
    (-> (show-state (model/normalize-timeline-cue
                     {:editor-type :timeline
                      :tracks [{:id pa-t1 :type :track :name "Track 1"} {:id pa-t2 :type :track :name "Track 2"}]
                      :items [(clip :a :circle pa-t1 0.0 4.0)
                              (apply clip :m :square pa-t1 middle)
                              (clip :b :triangle pa-t1 8.0 12.0)
                              (clip :n :wave pa-t1 25.0 27.0)
                              (clip :x :star pa-t2 2.0 10.0)]}))
        (assoc-in [:ui :timeline-editor u :selection] #{:a :b})
        (assoc-in [:ui :timeline-editor u :cursor-beat] 20.0))))

(defn- clip-spans [s]
  (into #{} (map (fn [{:keys [preset-id type] :timeline/keys [start duration]}] [(or preset-id type) start (+ start duration)]))
        (:items (show-of s))))

(deftest clip-commands-take-the-picked-clips-alone-test
  (doseq [[layout middle] {"a clip between them" [5.0 7.0] "a clip over them both" [2.0 10.0]}
          :let [s0 (picked-state middle)
                do! (fn [s type & {:as more}] (:state (run s (merge {:event/type type} more))))
                all (clip-spans s0)
                picked #{[:circle 0.0 4.0] [:triangle 8.0 12.0]}
                rest-of (set/difference all picked)
                pasted (-> s0 (do! :timeline/copy-region) (do! :timeline/paste-region))
                at-20 (into all [[:circle 20.0 24.0] [:triangle 28.0 32.0]])]]
    (testing layout
      (is (= rest-of (clip-spans (do! s0 :timeline/cut-region))) "Cut leaves the others whole")
      (is (= at-20 (clip-spans pasted)) "Copy, then Paste: the two, as far apart")
      (is (= all (clip-spans (do! pasted :timeline/cut-region))) "what was pasted is picked, not the time it spans")
      (is (= (into all [[:circle 12.0 16.0] [:triangle 20.0 24.0]]) (clip-spans (do! s0 :timeline/duplicate-region))) "Duplicate")
      (is (= at-20 (clip-spans (do! s0 :timeline/copy-move-clips :clip-ids #{:a :b} :delta 20.0))) "Alt-drag")))
  (let [s0 (picked-state [5.0 7.0])
        others #{[:star 2.0 10.0] [:wave 25.0 27.0]}]
    (is (= (conj others [:group 0.0 12.0]) (clip-spans (:state (run s0 {:event/type :timeline/consolidate}))))
        "Consolidate merges the whole stretch")
    (is (= others (clip-spans (:state (run (-> (assoc-in s0 [:ui :timeline-editor u :selection] #{})
                                               (assoc-in [:ui :timeline-editor u :time-selection] {:from 0.0 :to 12.0 :lanes [{:track pa-t1}]}))
                                           {:event/type :timeline/cut-region}))))
        "Cut of a time selection takes all in it"))
  (testing "a recorded clip's press goes with it, and adds no time where it outlasts the clip"
    (let [recorded {:session :rec-1 :pass 1}
          s0 (update-in (picked-state [5.0 7.0]) [:chains :shows u :items]
                        (fn [items]
                          (conj (mapv #(cond-> % (= :a (:id %)) (assoc :recorded (assoc recorded :role :hit))) items)
                                {:id :p :type :press :role :hit :press {:src :input} :track-id pa-t1 :recorded recorded
                                 :timeline/start 0.0 :timeline/duration 6.0})))
          s0 (assoc-in s0 [:chains :shows u :tracks 0 :effects]
                       [{:id pa-e7 :effect-id :scale :enabled? true :params {} :automation {:x-scale [[0.0 0.2] [5.0 0.8] [6.0 0.4]]}}])
          starts (fn [s] (sort-by (juxt first (comp str second))
                                  (keep #(when (or (= :press (:type %)) (= :circle (:preset-id %))) [(:timeline/start %) (:type %)]) (:items (show-of s)))))]
      (doseq [picked [#{:a} #{:a :p}]
              :let [do! (fn [s type] (:state (run s {:event/type type})))
                    s0 (assoc-in s0 [:ui :timeline-editor u :selection] picked)
                    cut (do! s0 :timeline/cut-region)
                    pasted (-> s0 (do! :timeline/copy-region) (do! :timeline/paste-region))]]
        (testing (pr-str picked)
          (is (= [] (starts cut)))
          (is (some #{[5.0 0.8]} (get-in (show-of cut) [:tracks 0 :effects 0 :automation :x-scale])) "automation after the clip stays")
          (is (= [[0.0 :preset] [0.0 :press] [4.0 :preset] [4.0 :press]] (starts (do! s0 :timeline/duplicate-region))))
          (is (= 24.0 (get-in pasted [:ui :timeline-editor u :cursor-beat])) "Paste ends where the clip does"))))))

(deftest deactivate-toggles-clip-muted-test
  (let [s0 (assoc-in (show-state (pa-show)) [:ui :timeline-editor u :selection] #{pa-c1})
        s1 (:state (run s0 {:event/type :timeline/toggle-deactivate}))
        s2 (:state (run s1 {:event/type :timeline/toggle-deactivate}))
        c1-of (fn [s] (some #(when (= pa-c1 (:id %)) %) (:items (show-of s))))]
    (is (true? (:muted? (c1-of s1))))
    (is (not (:muted? (c1-of s2))))))

(deftest split-at-selection-edges-test
  (let [s0 (assoc-in (show-state (pa-show)) [:ui :timeline-editor u :time-selection] {:from 10.0 :to 14.0 :lanes [{:track pa-t1}]})
        s1 (:state (run s0 {:event/type :timeline/split-region}))
        t1-spans (->> (:items (show-of s1))
                      (filter #(= pa-t1 (:track-id %)))
                      (sort-by :timeline/start)
                      (mapv (juxt :timeline/start #(+ (double (:timeline/start %)) (double (:timeline/duration %))))))]
    (is (= [[0.0 4.0] [8.0 10.0] [10.0 14.0] [14.0 16.0]] t1-spans))))

(deftest space-restarts-from-the-insert-marker-test
  (let [s0 (assoc-in (show-state (pa-show)) [:ui :timeline-editor u :cursor-beat] 6.0)
        s1 (:state (run s0 {:event/type :timeline/play-from-cursor}))
        play-k (shows/play-key u)
        active (get-in s1 [:playback :active-cues play-k])]
    (is (some? active) "starts playing")
    (is (= 6.0 (:start-beat active)) "starts at insert marker")
    (let [s2 (:state (run s1 {:event/type :timeline/play-from-cursor}))]
      (is (nil? (get-in s2 [:playback :active-cues play-k])) "second press stops (not pauses)"))))

(deftest grid-shortcuts-update-snap-test
  (let [s0 (assoc-in (show-state (pa-show)) [:ui :timeline-prefs :snap] {:enabled? true :value 0.5})
        s1 (:state (run s0 {:event/type :timeline/set-grid :action :narrow}))
        s2 (:state (run s1 {:event/type :timeline/set-grid :action :widen}))
        s3 (:state (run s2 {:event/type :timeline/set-grid :action :toggle-triplet}))
        s4 (:state (run s3 {:event/type :timeline/set-grid :action :toggle-triplet}))
        s5 (:state (run s4 {:event/type :timeline/set-grid :action :toggle-snap}))
        s6 (:state (run s5 {:event/type :timeline/set-grid :action :toggle-adaptive}))]
    (is (= 0.25 (get-in s1 [:ui :timeline-prefs :snap :value])))
    (is (= 0.5 (get-in s2 [:ui :timeline-prefs :snap :value])))
    (is (true? (get-in s3 [:ui :timeline-prefs :snap :triplet?])))
    (is (false? (get-in s4 [:ui :timeline-prefs :snap :triplet?])))
    (is (false? (get-in s5 [:ui :timeline-prefs :snap :enabled?])))
    (is (true? (get-in s6 [:ui :timeline-prefs :snap :adaptive?])))))

(deftest loop-selection-and-select-loop-test
  (let [s0 (assoc-in (show-state (pa-show)) [:ui :timeline-editor u :time-selection]
                     {:from 8.0 :to 16.0 :lanes [{:track pa-t1}]})
        s1 (:state (run s0 {:event/type :timeline/loop-selection}))
        lp (get (show-of s1) :loop)
        s2 (:state (run (update-in s1 [:ui :timeline-editor u] dissoc :time-selection)
                        {:event/type :timeline/select-loop}))]
    (is (= {:enabled? true :start 8.0 :duration 8.0} lp))
    (is (= 8.0 (get-in s2 [:ui :timeline-editor u :time-selection :from])))
    (is (= 16.0 (get-in s2 [:ui :timeline-editor u :time-selection :to])))))

(deftest solo-and-group-ungroup-test
  (let [s0 (show-state (pa-show))
        toggled (fn [s] (:state (run s {:event/type :timeline/toggle-solo :track-id pa-t1})))]
    (is (= [#{pa-t1} #{}] (map #(set (get-in % [:ui :timeline-editor u :soloed])) (take 2 (rest (iterate toggled s0)))))
        "toggle-solo sets it and clears it")
    (is (= [[pa-t1]] (->> (:state (run s0 {:event/type :timeline/group-selected-tracks :track-id pa-t1}))
                          show-of :tracks (filter model/track-group?) (mapv #(mapv :id (:items %)))))
        "Group names its track, with none selected")
    (let [s2 (assoc-in s0 [:list-ui [:timeline-tracks u] :selected-ids] #{pa-t1})
          s3 (:state (run s2 {:event/type :timeline/group-selected-tracks}))
          folder (first (filter model/track-group? (:tracks (show-of s3))))]
      (is (some? folder))
      (is (= [pa-t1] (mapv :id (:items folder))))
      (let [s4 (:state (run (assoc-in s3 [:list-ui [:timeline-tracks u] :selected-ids] #{(:id folder)})
                            {:event/type :timeline/ungroup-selected-track}))]
        (is (empty? (filter model/track-group? (:tracks (show-of s4)))))))))

(deftest browser-search-fx-event-and-focus-token-test
  (let [s0 (show-state (pa-show))
        s1 (:state (run s0 {:event/type :timeline/set-browser-search :fx/event "hue"}))
        s2 (:state (run s1 {:event/type :timeline/open-browser-search}))]
    (is (= "hue" (get-in s1 [:ui :timeline-prefs :add-panel :search])))
    (is (false? (get-in s2 [:config :window :panels :timeline/browser :hidden?])))
    (is (pos? (get-in s2 [:ui :timeline-prefs :add-panel :search-focus-n])))))

(deftest the-cursor-leads-until-a-clip-is-selected-test
  (let [led #(boolean (get-in % [:ui :timeline-editor u :cursor-led?]))
        s0 (show-state (pa-show))
        select {:event/type :timeline/select-items :ids [pa-c1] :mode :replace}]
    (doseq [move [{:event/type :timeline/seek :beat 5.0} {:event/type :timeline/set-cursor-beat :beat 5.0}]]
      (let [moved (:state (run (:state (run s0 select)) move))]
        (is (= [false true false] (mapv led [s0 moved (:state (run moved select))])) (str (:event/type move)))))))

(deftest set-cursor-beat-respects-snap-false-test
  (let [s0 (show-state (pa-show))
        s1 (:state (run s0 {:event/type :timeline/set-cursor-beat :beat 1.13 :snap? false}))]
    (is (= 1.13 (get-in s1 [:ui :timeline-editor u :cursor-beat])))))

(deftest add-grid-cue-copies-items-to-timeline-test
  (let [gid (java.util.UUID/fromString "00000000-0000-4000-8000-000000000999")
        s0 (assoc-in (show-state (pa-show)) [:chains :cue-chains gid]
                     {:name "My Grid Cue"
                      :items [{:id (random-uuid) :type :preset :preset-id :triangle :enabled? true :effects []}]})
        before (count (:items (show-of s0)))
        res (run s0 {:event/type :timeline/add-grid-cue-to-track :item-id gid :track-id pa-t1 :start 4.0})
        added (last (:items (show-of (:state res))))]
    (is (= (inc before) (count (:items (show-of (:state res))))))
    (is (= :group (:type added)))
    (is (= "My Grid Cue" (:name added)))
    (is (= :triangle (get-in added [:items 0 :preset-id])))))

(deftest content-dropped-under-the-tracks-lands-on-a-new-track-test
  (let [gid #uuid "00000000-0000-4000-8000-000000000997"
        s0 (assoc-in (show-state (pa-show)) [:chains :cue-chains gid]
                     {:items [{:id (random-uuid) :type :preset :preset-id :triangle :enabled? true :effects []}]})
        source (first (:items (show-of s0)))
        n-tracks (count (:tracks (show-of s0)))]
    (doseq [event [{:event/type :timeline/add-preset-to-track :item-id :square :new-track? true :start 4.0}
                   {:event/type :timeline/add-grid-cue-to-track :item-id gid :new-track? true :start 4.0}
                   {:event/type :timeline/copy-move-clips :clip-ids #{(:id source)} :delta 0.0
                    :to-track (random-uuid) :new-track? true}]
            :let [after (show-of (:state (run s0 event)))
                  added (last (:tracks after))]]
      (is (= (inc n-tracks) (count (:tracks after))) (pr-str event))
      (is (= 1 (count (filter #(= (:id added) (:track-id %)) (:items after)))) (pr-str event))
      (is (= (inc (count (:items (show-of s0)))) (count (:items after))) (pr-str event)))
    (testing "nothing to add: no empty track"
      (is (= s0 (:state (run s0 {:event/type :timeline/add-grid-cue-to-track :item-id (random-uuid) :new-track? true})))))))

(def ^:private pose-lane [:poses pa-c1 pa-e1])

(defn- posed-state []
  (assoc (show-state (assoc-in (pa-show) [:items 0 :effects 0]
                               {:id pa-e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
                                :keyframe-modulator (merge kf/default-config
                                                           {:enabled? true :loop-mode :once :period 4.0
                                                            :keyframes (mapv (fn [p v] {:position p :params {:x-scale v :y-scale v} :interpolation :linear})
                                                                             [0.0 0.5 1.0] [1.0 2.0 3.0])})}))
         :history {:undo-stack [] :redo-stack [] :transaction nil}))

(defn- pose-beats [s] (poses/beats (get-in (show-of s) [:items 0 :effects 0])))

(defn- pose-picks [s]
  (let [ui (get-in s [:ui :dialogs :timeline-cue-editor :effect-ui :items])]
    (poses/picked (get-in (show-of s) [:items 0 :effects 0]) (get-in ui [:selected-keyframes pa-e1]) (get-in ui [:marked-keyframes pa-e1]))))

(defn- pose-run
  [s & events]
  (reduce (fn [s e] (pipeline/run-event s (assoc e :show-id u))) s events))

(deftest picking-and-editing-poses-test
  (let [s0 (posed-state)
        start (double (get-in (show-of s0) [:items 0 :timeline/start]))
        select (fn [i & more] (merge {:event/type :timeline/select-poses :lane pose-lane :idxs #{i} :edited i} (apply hash-map more)))
        op (fn [o] {:event/type :timeline/edit-poses :op (merge {:op :edit-poses :clip-id pa-c1 :effect-instance-id pa-e1} o)})
        view (fn [s k] (get-in s [:ui :timeline-editor u k]))
        opened (pose-run s0 {:event/type :timeline/toggle-clip-effects :clip-id pa-c1} {:event/type :timeline/toggle-effect-row :node-id pa-e1})]
    (testing "a click selects the clip too, so its card edits the pose, and puts the marker there"
      (let [s1 (pose-run opened (select 1))]
        (is (= [#{1} #{pa-c1} (+ start 2.0)] [(pose-picks s1) (view s1 :selection) (view s1 :cursor-beat)]))
        (is (= #{pa-e1} (view (pose-run opened {:event/type :timeline/fold-cards :effect-ids [pa-e1] :fold? true} (select 1)) :folded-cards))
            "its card stays folded")
        (is (= (show-of s0) (show-of s1)))
        (is (= 9.0 (get-in (show-of (pose-run s1 (merge clip-fx {:event/type :keyframe/update-param :keyframe-idx 1 :param-key :x-scale :value 9.0})))
                           [:items 0 :effects 0 :keyframe-modulator :keyframes 1 :params :x-scale])))
        (is (= #{1 2} (pose-picks (pose-run s1 (select 2 :toggle? true)))))
        (is (= #{2} (pose-picks (pose-run s1 (select 2 :toggle? true) (select 1 :toggle? true)))))))
    (testing "Delete, arrows, copy and paste act on those picked, each one undo step"
      (let [picked (pose-run opened (select 1) (select 2 :toggle? true))
            deleted (pose-run picked {:event/type :timeline/delete-poses})
            nudged (pose-run picked {:event/type :timeline/nudge-poses :direction :right})
            pasted (pose-run picked {:event/type :timeline/copy-poses} {:event/type :timeline/set-cursor-beat :beat (+ start 5.0)}
                             {:event/type :timeline/paste-poses :lane pose-lane})]
        (is (= [[0.0] 1] [(pose-beats deleted) (steps deleted)]))
        (is (= (pose-beats deleted) (pose-beats (pose-run deleted {:event/type :timeline/delete-poses}))) "a second Delete takes nothing, nor the clip")
        (is (= [[0.0 2.25 4.25] #{1 2}] [(pose-beats nudged) (pose-picks nudged)]))
        (is (= [[0.0 2.0 4.0 5.0 7.0] #{3 4} 1] [(pose-beats pasted) (pose-picks pasted) (steps pasted)]))
        (is (= (show-of s0) (show-of (pose-run pasted {:event/type :edit/undo}))))
        (is (= (pose-beats pasted)
               (pose-beats (pose-run picked {:event/type :timeline/copy-poses} {:event/type :timeline/paste-poses :lane pose-lane :beat (+ start 5.0)})))
            "from the lane's menu: where it was asked for, not at the marker")))
    (testing "a time or automation selection from before is let go, so Delete means the pose"
      (let [s1 (pose-run (update-in opened [:ui :timeline-editor u] assoc :time-selection {:from 0.0 :to 2.0 :lanes [{:track pa-t1}]} :auto-selection {:lanes [] :start 0.0 :end 1.0}))]
        (doseq [e [(select 1) {:event/type :timeline/focus-poses :lane pose-lane :beat start} (op {:edit :add :beat 1.0})]]
          (is (= [nil nil] ((juxt :time-selection :auto-selection) (get-in (pose-run s1 e) [:ui :timeline-editor u]))) (str (:event/type e))))))
    (testing "a Shift-click after one on empty lane starts from none"
      (is (= #{2} (pose-picks (pose-run opened (select 0) {:event/type :timeline/focus-poses :lane pose-lane :beat start} (select 2 :toggle? true))))))
    (testing "a moved pose stays the one picked, held in the clip"
      (let [s1 (pose-run opened (select 1) (op {:edit :move :idxs #{1} :by [99.0 0.0]}))]
        (is (= #{2} (pose-picks s1)))
        (is (= (- (view s1 :cursor-beat) start) (peek (pose-beats s1))))))
    (testing "a shape leaves the marker where it is"
      (let [s1 (pose-run opened (select 0) {:event/type :timeline/set-cursor-beat :beat (+ start 3.0)} (op {:edit :shape :idxs #{0 1} :shape :step}))]
        (is (= [:step :step :linear] (mapv :interpolation (get-in (show-of s1) [:items 0 :effects 0 :keyframe-modulator :keyframes]))))
        (is (= (+ start 3.0) (view s1 :cursor-beat)))))
    (testing "split into curves: a curve each, no poses"
      (let [s1 (pose-run opened {:event/type :timeline/split-poses :clip-id pa-c1 :effect-instance-id pa-e1})
            fx (get-in (show-of s1) [:items 0 :effects 0])]
        (is (= #{:x-scale :y-scale} (set (keys (:automation fx)))))
        (is (nil? (:keyframe-modulator fx)))))
    (testing "poses once closed or their clip deselected aren't what Delete means"
      (is (nil? (view (pose-run opened (select 1) {:event/type :timeline/toggle-effect-row :node-id pa-e1}) :auto-point))))))

(deftest add-pose-at-the-marker-test
  (let [s0 (assoc-in (assoc (show-state (pa-show)) :history {:undo-stack [] :redo-stack [] :transaction nil}) [:ui :timeline-editor u :cursor-beat] 0.0)
        start (double (get-in (show-of s0) [:items 0 :timeline/start]))
        add {:event/type :timeline/add-pose :clip-id pa-c1 :effect-instance-id pa-e1}
        s1 (pose-run s0 add)
        s2 (pose-run s1 {:event/type :timeline/set-cursor-beat :beat (+ start 3.0)} add)]
    (is (= [0.0] (pose-beats s1)) "a marker before the clip: its start")
    (is (= #{pa-e1} (get-in s1 [:ui :timeline-editor u :open-effects])) "its lane opens")
    (is (= [[0.0 3.0] #{1}] [(pose-beats s2) (pose-picks s2)]))
    (is (= [0.0 3.0] (pose-beats (pose-run s2 add))) "one there already: picked")
    (testing "its card's Keyframes tick: once over the clip, whose 8 beats aren't the default 4; a track's loops them"
      (let [ticked (pose-run s0 (assoc clip-fx :event/type :keyframe/toggle-enabled :enabled? true))
            on-track (pose-run s0 {:event/type :keyframe/toggle-enabled :enabled? true :domain :timeline-tracks :entity-key [:show u]
                                   :effect-path [0 :effects 0] :effect-instance-id pa-e7 :owner-id pa-t1})
            settings (juxt :enabled? :loop-mode :period)]
        (is (= [[0.0 8.0] #{0} 1] [(pose-beats ticked) (pose-picks ticked) (steps ticked)]))
        (is (= [true :once 8.0] (settings (get-in (show-of ticked) [:items 0 :effects 0 :keyframe-modulator]))))
        (is (= [true :loop 4.0] (settings (get-in (show-of on-track) [:tracks 0 :effects 0 :keyframe-modulator]))))))))

(deftest a-wave-from-the-timeline-test
  (let [s0 (assoc (show-state (pa-show)) :history {:undo-stack [] :redo-stack [] :transaction nil})
        wave (fn [on?] {:event/type :timeline/set-wave :clip-id pa-c1 :owner-id pa-c1 :effect-instance-id pa-e1 :param-key :x-scale :on? on?})
        x-scale (fn [s] (get-in (show-of s) [:items 0 :effects 0 :params :x-scale]))
        s1 (pose-run s0 (wave true))]
    (is (= [:sine true] ((juxt :type :active?) (x-scale s1))) "as its card's ∿ makes it")
    (is (= [#{pa-e1} #{pa-c1} 1] [(get-in s1 [:ui :timeline-editor u :open-effects]) (get-in s1 [:ui :timeline-editor u :selection]) (steps s1)]))
    (is (false? (:active? (x-scale (pose-run s1 (wave false))))))
    (is (= (show-of s0) (show-of (pose-run s0 (assoc (wave true) :effect-instance-id (random-uuid))))) "its effect gone")
    (testing "in a group clip, an effect of its child: found by the item that holds it, as its row says"
      (let [child (random-uuid)
            grouped (-> s0 (update-in [:chains :shows u :items] (partial mapv #(if (= pa-c1 (:id %)) (-> (assoc % :type :group :items [{:id child :type :preset :preset-id :circle :effects (:effects %)}]) (dissoc :effects :preset-id)) %)))
                        (assoc-in [:ui :timeline-editor u :open-clips] {pa-t1 pa-c1}))
            {:keys [owner-id]} (some #(when (= pa-e1 (:node-id %)) %) (layout/shown-rows (show-of grouped) (editor-defaults/view (get-in grouped [:ui :timeline-editor u]))))
            s1 (pose-run grouped (assoc (wave true) :owner-id owner-id))]
        (is (= child owner-id))
        (is (= :sine (get-in (show-of s1) [:items 0 :items 0 :effects 0 :params :x-scale :type])))))))

(deftest add-grid-cue-converts-keyframes-test
  (let [gid #uuid "00000000-0000-4000-8000-000000000998"
        added (fn [km]
                (let [s0 (assoc-in (show-state (pa-show)) [:chains :cue-chains gid]
                                   {:items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true
                                             :effects [{:id (random-uuid) :effect-id :rotation :enabled? true :params {}
                                                        :keyframe-modulator
                                                        (merge kf/default-config
                                                               {:enabled? true
                                                                :keyframes [{:position 0.0 :params {:angle 0.0}}
                                                                            {:position 1.0 :params {:angle 90.0}}]}
                                                               km)}]}]})
                      res (run s0 {:event/type :timeline/add-grid-cue-to-track :item-id gid :track-id pa-t1 :start 4.0})]
                  {:res res :fx (get-in (last (:items (show-of (:state res)))) [:items 0 :effects 0])}))]
    (let [{:keys [res fx]} (added {})]
      (is (= [0.0 4.0] (mapv first (get-in fx [:automation :angle]))))
      (is (not (contains? fx :keyframe-modulator)))
      (is (= "Add Grid Cue" (:history/description res)))
      (is (nil? (get-in res [:state :ui :notice]))))
    (let [{:keys [res fx]} (added {:restart-on :hit})]
      (is (some? (:keyframe-modulator fx)))
      (is (some? (get-in res [:state :ui :notice])))
      (is (= :ui/clear-notice (get-in res [:dispatch-later :event :event/type]))))))
