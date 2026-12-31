(ns laser-show.events.effects-handlers-test
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.shape]
   [laser-show.events.handlers.effects :as effects-handlers]
   [laser-show.events.show-lock :as show-lock]
   [laser-show.state.domains :refer [build-initial-state]]
   [laser-show.state.history :as history]
   [laser-show.vibes.faders :as faders]))

(defn make-effect
  "Create a test effect with an ID."
  [id-suffix effect-id]
  {:id (java.util.UUID/fromString (str "00000000-0000-0000-0000-00000000000" id-suffix))
   :effect-id effect-id
   :enabled? true
   :params {}})

(def sample-effects
  [(make-effect "1" :scale)
   (make-effect "2" :rotate)
   (make-effect "3" :intensity)])

(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def sample-state
  "State with effect chain for testing."
  (-> base-state
      (tg/with-fx [0 0] {:items sample-effects :active? true})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-effect-indices] #{})
      (assoc-in [:ui :dialogs :effect-chain-editor :selected-paths] #{})))

(deftest handle-effects-toggle-cell-test
  (testing "Toggle cell on an empty cell is a no-op (nothing to switch on)"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 1
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (nil? (get-in (:state result) (tg/fx-path (:state result) [0 1]))))
      (is (= [0 1] (get-in result [:state :effects :selected-cell])))))
  
  (testing "Toggle cell disables active cell"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (false? (get-in (:state result) (tg/fx-path (:state result) [0 0] :active?))))))
  
  (testing "With :fx/event true, sets cell active regardless of current state"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :fx/event true
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (true? (get-in (:state result) (tg/fx-path (:state result) [0 0] :active?))))))
  
  (testing "With :fx/event false, sets cell inactive regardless of current state"
    (let [event {:event/type :effects/toggle-cell
                 :col 0 :row 0
                 :fx/event false
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (false? (get-in (:state result) (tg/fx-path (:state result) [0 0] :active?)))))))

(deftest a-click-leaves-the-master-on-test
  (let [run (fn [state event] (:state (effects-handlers/handle (merge {:event/type :effects/toggle-cell :col 1 :row 0 :state state} event))))
        on? #(get-in % (tg/fx-path % [1 0] :active?))
        master (faders/master-cell)
        s0 (tg/with-fx sample-state [1 0] master)]
    (is (true? (on? (run s0 {}))) "a click")
    (is (= [1 0] (get-in (run s0 {}) [:effects :selected-cell])) "selects it all the same")
    (is (false? (on? (run s0 {:fx/event false}))) "the editor's Active box")
    (is (true? (on? (run (run s0 {:fx/event false}) {}))) "a click switches it on")
    (is (true? (on? (run (tg/with-fx sample-state [1 0] (update master :items conj (make-effect "4" :scale))) {})))
        "a cell with another effect beside the Master")
    (is (false? (on? (run (tg/with-fx sample-state [1 0] (assoc-in master [:items 0 :enabled?] false)) {})))
        "a disabled Master dims nothing: an ordinary cell")))

(deftest handle-effects-clear-cell-test
  (testing "Clear cell removes effects"
    (let [event {:event/type :effects/clear-cell
                 :col 0 :row 0
                 :state sample-state}
          result (effects-handlers/handle event)]
      (is (empty? (get-in (:state result) (tg/fx-path (:state result) [0 0] :items)))))))

(deftest new-reaction-fills-an-empty-cell-test
  (let [s0 (build-initial-state)
        new-reaction (fn [s col row kind]
                       (:state (effects-handlers/handle {:event/type :effects/new-reaction :col col :row row :kind kind :state s})))
        s1 (new-reaction s0 2 1 :step-colour)
        cell (get-in s1 (tg/fx-path s1 [2 1]))]
    (is (= "Step colour" (:name cell)))
    (is (true? (:active? cell)) "on: the Grid-tab way in, without vibes")
    (is (= [:hue-shift] (mapv :effect-id (:items cell))))
    (is (= :step (get-in cell [:items 0 :params :degrees :type])))
    (is (uuid? (get-in cell [:items 0 :id])))
    (is (= [2 1] (get-in s1 [:effects :selected-cell])))
    (testing "the Strobe, on only while FLASH is held, starts off"
      (let [strobe (new-reaction s0 0 0 :strobe)]
        (is (false? (get-in strobe (tg/fx-path strobe [0 0] :active?))))))
    (testing "a cell that has content, or no such kind: nothing"
      (is (= s1 (new-reaction s1 2 1 :flip)))
      (is (= s0 (new-reaction s0 2 1 :nope))))
    (testing "a cell with no effects left counts as empty; one with a disabled effect doesn't"
      (is (= "Flip" (get-in (new-reaction (tg/with-fx s0 [2 1] {:items [] :active? false :name "Old"}) 2 1 :flip) (tg/fx-path (new-reaction (tg/with-fx s0 [2 1] {:items [] :active? false :name "Old"}) 2 1 :flip) [2 1] :name))))
      (let [off (tg/with-fx s0 [2 1] {:items [{:effect-id :scale :enabled? false}] :active? false})]
        (is (= off (new-reaction off 2 1 :flip)))))))

(deftest add-effect-from-bank-reads-the-registry-test
  (let [scale (effects/get-effect :scale)
        there (tg/with-fx base-state [2 1] {:items [] :active? false})
        add (fn [event]
              (effects-handlers/handle (merge {:event/type :effect-chain/add-effect-from-bank :cell-key (tg/fk 2 1) :state there} event)))]
    (try
      (effects/register-effect! (assoc-in scale [:parameters 0 :default] 7.0))
      (let [{:keys [state dispatch]} (add {:item-id :scale :item scale})
            [added & more] (get-in state (tg/fx-path state [2 1] :items))]
        (is (= :scale (:effect-id added)))
        (is (= {:x-scale 7.0 :y-scale 1.0 :uniform? false :smart? false} (:params added))
            "the definition registered when the click is handled, not one the event carries")
        (is (nil? more))
        (is (uuid? (:id added)))
        (is (= {:event/type :list/select-item :component-id [:effect-chain 2 1] :item-id (:id added) :mode :single}
               dispatch)))
      (finally
        (effects/register-effect! scale)))
    (is (= {:state there} (add {:item-id :no-such-effect})) "an id no effect has: nothing")
    (is (= {:state there} (add {:item scale})) "no id: nothing, whatever definition the event carries")
    (testing "a cell that is gone, or a cue: nothing ({})"
      (doseq [k [(tg/fk 3 0) (tg/ck 0 0)]
              event [{:event/type :effect-chain/add-effect-from-bank :item-id :scale} {:event/type :effect-chain/set-name :name "Gone"}]]
        (is (= {} (effects-handlers/handle (assoc event :cell-key k :state (tg/with-cue there [0 0] {:items []})))))))))


(deftest move-onto-a-filled-cell-deletes-its-cell-test
  (let [pad-a {:source :midi :channel 0 :note 36}
        pad-b {:source :midi :channel 0 :note 37}
        before (-> base-state
                   (tg/set-fxs {[0 0] {:items [(make-effect "1" :scale)] :active? true}
                                [1 0] {:items [(make-effect "2" :rotation)] :active? false}})
                   (assoc-in [:config :input :trigger-map] {pad-a {:type :trigger-effect :target (tg/fk 0 0)}
                                                            pad-b {:type :trigger-effect :target (tg/fk 1 0)}})
                   (assoc-in [:config :vibes :library :v] {:id :v :fx [(tg/fk 0 0) (tg/fk 1 0)] :flash {:fx [(tg/fk 1 0)]}}))
        after (:state (effects-handlers/handle {:event/type :effects/move-cell :from-col 0 :from-row 0 :to-col 1 :to-row 0
                                                :state before}))]
    (is (= {[1 0] (tg/fid 0 0)} (get-in after [:grid :effects])) "the moved cell sits there, under its own id")
    (is (nil? (get-in after [:chains :effect-chains (tg/fid 1 0)])) "the cell that was there is gone")
    (is (= {pad-a {:type :trigger-effect :target (tg/fk 0 0)}} (get-in after [:config :input :trigger-map]))
        "its binding goes with it; the moved cell's stays as it was")
    (is (= [[(tg/fk 0 0)] []] [(get-in after [:config :vibes :library :v :fx]) (get-in after [:config :vibes :library :v :flash :fx])])
        "and so do the vibes' names of it")))

(def ^:private eh-doc-id #uuid "00000000-0000-4000-8000-0000000000e1")

(def ^:private eh-saved-show
  (-> sample-state
      (assoc-in [:project :current-file] "/shows/Club/Club.zip")
      (assoc-in [:project :document-id] eh-doc-id)))

(deftest save-effects-to-project-test
  (testing "a show with a file: the cell goes to its folder"
    (is (= {:kind :effect :folder "/shows/Club" :cell {:items sample-effects :active? true}
            :on-result {:event/type :browser/file-saved}}
           (:cell-file/write (effects-handlers/handle {:event/type :effects/save-to-project :col 0 :row 0 :state eh-saved-show})))))
  (testing "a show with no file: nothing written, a notice says why"
    (let [r (effects-handlers/handle {:event/type :effects/save-to-project :col 0 :row 0 :state sample-state})]
      (is (nil? (:cell-file/write r)))
      (is (re-find #"Save the show first" (get-in r [:state :ui :notice :text])))))
  (testing "an empty cell saves nothing"
    (is (nil? (:cell-file/write (effects-handlers/handle {:event/type :effects/save-to-project :col 4 :row 2 :state eh-saved-show})))))
  (testing "into a folder named by the event"
    (is (= "/elsewhere" (get-in (effects-handlers/handle {:event/type :effects/save-file :col 0 :row 0 :folder "/elsewhere" :state eh-saved-show})
                                [:cell-file/write :folder])))))

(deftest load-effect-file-replaces-undoably-and-off-test
  (let [asked (effects-handlers/handle {:event/type :effects/drop-file :kind :effect :path "/shows/Club/Red.edn" :col 2 :row 1 :state eh-saved-show})
        on-result (get-in asked [:cell-file/read :on-result])
        cell {:name "Red" :active? false :items [(make-effect "9" :scale)]}]
    (is (= {:kind :effect :path "/shows/Club/Red.edn"} (select-keys (:cell-file/read asked) [:kind :path])))
    (is (= {:event/type :effects/file-read :col 2 :row 1 :document-id eh-doc-id} on-result))
    (testing "read: it replaces the cell, with new ids, off, as one undoable edit"
      (let [after (:state (effects-handlers/handle (assoc on-result :cell (assoc cell :active? true) :name "Red" :state eh-saved-show)))
            loaded (tg/fx-at after [2 1])]
        (is (= ["Red" false :scale] [(:name loaded) (:active? loaded) (get-in loaded [:items 0 :effect-id])]))
        (is (not= (get-in cell [:items 0 :id]) (get-in loaded [:items 0 :id])) "fresh ids, as a paste")
        (is (true? (history/undoable-changed? (history/extract-document-state eh-saved-show) (history/extract-document-state after))))))
    (testing "the show was replaced while it read: nothing changes"
      (let [other (assoc-in eh-saved-show [:project :document-id] (random-uuid))]
        (is (= other (:state (effects-handlers/handle (assoc on-result :cell cell :state other)))))))
    (testing "a file that doesn't read: the cell stays, a notice says why"
      (let [r (effects-handlers/handle (assoc on-result :error "Red.edn holds a cue: drop it on the cue grid." :state eh-saved-show))]
        (is (= (get-in eh-saved-show [:chains :effect-chains]) (get-in r [:state :chains :effect-chains])))
        (is (= "Red.edn holds a cue: drop it on the cue grid." (get-in r [:state :ui :notice :text])))))
    (testing "a cue file's kind isn't read onto an effects cell"
      (is (nil? (:cell-file/read (effects-handlers/handle {:event/type :effects/drop-file :kind :cue :path "/a.edn" :col 0 :row 0 :state eh-saved-show})))))
    (testing "the show lock refuses both"
      (is (contains? show-lock/blocked-events :effects/drop-file))
      (is (contains? show-lock/blocked-events :effects/file-read)))))

(deftest drop-example-effect-copies-it-off-test
  (let [fx {:name "Red" :active? false :items [(make-effect "8" :scale)]}
        listed (assoc-in eh-saved-show [:ui :browser :listings "examples/effects/color-1/"]
                         {:entries [{:kind :example-effect :path "examples/effects/color-1/" :cell [0 0] :effects fx :name "Red"}]})
        drop #(effects-handlers/handle (merge {:event/type :effects/drop-file :kind :example-effect :path "examples/effects/color-1/"
                                               :example-cell [0 0] :col 3 :row 2 :state listed} %))
        loaded (tg/fx-at (:state (drop {})) [3 2])]
    (is (= ["Red" false] [(:name loaded) (:active? loaded)]))
    (is (not= (get-in fx [:items 0 :id]) (get-in loaded [:items 0 :id])))
    (testing "one its listing doesn't hold: nothing changes"
      (is (= listed (:state (drop {:example-cell [5 5]})))))))
