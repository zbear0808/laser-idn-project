(ns laser-show.events.handlers.zone-groups
  "Event handlers for zone group management.
   
   Default groups: :graphics and :crowd. All and the automatic groups are
   built in (laser-show.routing.rig) and can't be deleted.
   Deleting a group asks first (the shared confirm dialog), and re-targets
   every cue, effect and preview reference to it (routing.refs)."
  (:require [clojure.string :as str]
            [laser-show.events.helpers :as h]
            [laser-show.routing.refs :as refs]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.state.grid :as grid]
            [laser-show.common.util :as u]))

(defn- handle-zone-groups-select
  [{:keys [group-id state]}]
  {:state (-> state
              (assoc-in [:zone-group-ui :selected-group] group-id)
              (assoc-in [:projector-ui :active-projector] nil)
              (assoc-in [:projector-ui :active-virtual-projector] nil))})

(defn- handle-zone-groups-show
  [{:keys [group-id state]}]
  {:state (-> state
              (assoc-in [:zone-group-ui :selected-group] group-id)
              (assoc-in [:ui :active-tab] :zones))})

(defn- handle-zone-groups-add
  [{:keys [state]}]
  {:state (-> state
              (update-in [:ui :dialogs :zone-group-editor] merge
                         {:open? true
                          :editing? false
                          :group-id nil
                          :name ""
                          :description ""
                          :color "#808080"}))})

(defn unique-group-id
  "A new group's id from its name: :group- and the name lower-cased, each run
   of non a-z0-9 one - (\"Stage Left\" → :group-stage-left; none: :group), then
   -2, -3 … while taken. Clear of the built-in ids, and time-free."
  [state group-name]
  (let [slug (-> (str/lower-case (or group-name ""))
                 (str/replace #"[^a-z0-9]+" "-")
                 (str/replace #"^-+|-+$" ""))
        base (if (str/blank? slug) "group" (str "group-" slug))
        taken? #(contains? (:zone-groups state) %)]
    (->> (cons (keyword base) (map #(keyword (str base "-" %)) (iterate inc 2)))
         (remove taken?)
         first)))

(defn- handle-zone-groups-create-new
  [{:keys [name description color state]
    :or {description "" color "#808080"}}]
  (let [group-id (unique-group-id state name)
        new-group {:id group-id
                   :name name
                   :description description
                   :color color}]
    {:state (-> state
                (assoc-in [:zone-groups group-id] new-group)
                (assoc-in [:zone-group-ui :selected-group] group-id)
                (assoc-in [:ui :dialogs :zone-group-editor :open?] false))}))

(defn- strip-membership
  [state group-id]
  (let [tag (rig/group-tag group-id)
        strip (fn [outputs]
                (reduce-kv (fn [m id output]
                             (assoc m id (if tag
                                           (rig/with-switch output tag false)
                                           (update output :zone-groups #(u/removev #{group-id} %)))))
                           {}
                           outputs))]
    (-> state
        (update :projectors strip)
        (update :virtual-projectors strip))))

(defn- plural [n one many]
  (str n " " (if (= 1 n) one many)))

(defn cue-list-text
  "The cues as their cells and names, \"A1 Intro · C2 Drop\": at most six, then
   \"and n more\"."
  [state cells]
  (let [shown (take 6 cells)
        label (fn [[col row :as cell]]
                (let [cue-name (:name (grid/chain-at state :cues cell))]
                  (str (u/cell-label col row) (when-not (str/blank? cue-name) (str " " cue-name)))))
        more (- (count cells) (count shown))]
    (str/join " · " (cond-> (mapv label shown)
                      (pos? more) (conj (str "and " more " more"))))))

(defn- retarget-options
  [state ref]
  (-> (cond-> [] (rig/laser-of ref) (conj {:value :keep :text "Leave them pinned (they draw nowhere)"}))
      (into (comp (remove #(= ref (:id %)))
                  (map (fn [g] {:value (:id g) :text (:name g)})))
            (rig/target-groups state))
      (conj {:value :inherit :text "Clear references"})))

(defn retarget-choice
  "The confirm's choice of where the references to ref go, when a group or
   a laser goes: retarget-options (a laser's first: leave them pinned), kept
   in :retarget-to."
  [state ref]
  {:key :retarget-to
   :label "Replace references with:"
   :options (retarget-options state ref)})

(defn owners-text
  "\"2 cues\", \"1 effect cell\", \"2 cues and 1 effect cell\", \"2 cues, 1
   effect cell and 1 show\": the cues, the effect cells and the shows that
   store a reference; nil for none."
  ([cue-count cell-count]
   (owners-text cue-count cell-count 0))
  ([cue-count cell-count show-count]
   (let [parts (cond-> []
                 (pos? cue-count) (conj (plural cue-count "cue" "cues"))
                 (pos? cell-count) (conj (plural cell-count "effect cell" "effect cells"))
                 (pos? show-count) (conj (plural show-count "show" "shows")))]
     (when (seq parts)
       (u/and-list parts)))))

(defn ref-users
  "[cues cells shows]: the sorted sets of grid cells, effect cells and show
   ids whose content names ref (routing.refs' cues-using and the rest)."
  [state ref]
  [(refs/cues-using (get-in state [:chains :cue-chains]) (grid/layout state :cues) ref)
   (refs/effect-cells-using (get-in state [:chains :effect-chains]) (grid/layout state :effects) ref)
   (refs/shows-using (get-in state [:chains :shows]) ref)])

(defn pinned-text
  "What removing or forgetting a laser says pins to it: \"2 cues are pinned
   to it.\", with effect cells \"2 cues and 1 effect cell refer to it.\"; nil for
   none."
  ([cue-count cell-count]
   (pinned-text cue-count cell-count 0))
  ([cue-count cell-count show-count]
   (let [n (+ cue-count cell-count show-count)]
     (cond
       (pos? cell-count) (str (owners-text cue-count cell-count show-count) (if (= 1 n) " refers" " refer") " to it.")
       (pos? n) (str (owners-text cue-count 0 show-count) (if (= 1 n) " is" " are") " pinned to it.")))))

(defn replaced-text
  "What a notice says became of the references owners had to a group or
   laser that went: \"references in 2 cues now name Graphics\", for :keep
   \"… stay pinned to it: they draw nowhere\", for nil \"… cleared\"."
  [state owners target]
  (case target
    nil (str "references in " owners " cleared: targets inherit, patterns drop it")
    :keep (str "references in " owners " stay pinned to it: they draw nowhere")
    (str "references in " owners " now name " (rig/ref-name state target))))

(defn- columns-using
  [state ref]
  (sort (keep (fn [[col t]] (when (some #{ref} (targets/target-refs t)) col))
              (get-in state [:grid :column-targets]))))

(defn- uses-text
  [cue-count cell-count show-count cols default? outputs]
  (let [parts (cond-> []
                (pos? cue-count) (conj (plural cue-count "cue" "cues"))
                (pos? cell-count) (conj (plural cell-count "effect cell" "effect cells"))
                (pos? show-count) (conj (plural show-count "show" "shows"))
                (seq cols) (conj (if (next cols)
                                   (str "columns " (u/and-list (map #(str (inc %)) cols)))
                                   (str "column " (inc (first cols)))))
                default? (conj "the show default")
                (pos? outputs) (conj (plural outputs "projector" "projectors")))
        one? (and (= 1 (count parts))
                  (or (= 1 cue-count) (= 1 cell-count) (= 1 show-count) (= 1 (count cols)) default? (= 1 outputs)))]
    (if (empty? parts)
      "Nothing uses it."
      (let [text (u/and-list parts)]
        (str (str/upper-case (subs text 0 1)) (subs text 1) (if one? " uses it." " use it."))))))

(def built-in-groups
  "The groups that can't be deleted: All, and Crowd Scanning, the Scans the
   audience switch's group."
  #{:all :crowd})

(defn- handle-zone-groups-request-remove
  [{:keys [group-id state]}]
  (if (or (contains? built-in-groups group-id) (not (contains? (:zone-groups state) group-id)))
    {:state state}
    (let [[cues cells shows] (ref-users state group-id)
          cols (columns-using state group-id)
          default? (boolean (some #{group-id} (targets/target-refs (get-in state [:config :default-target]))))
          outputs (count (filter #(some #{group-id} (:zone-groups %))
                                 (concat (vals (:projectors state)) (vals (:virtual-projectors state)))))
          message (uses-text (count cues) (count cells) (count shows) cols default? outputs)]
      {:state (assoc-in state [:ui :dialogs :confirm]
                        (cond-> {:open? true
                                 :title (str "Delete \"" (rig/ref-name state group-id) "\"?")
                                 :message message
                                 :confirm-label "Delete group"
                                 :danger? true
                                 :confirm-event {:event/type :zone-groups/remove :group-id group-id}}
                          (seq cues) (assoc :details (cue-list-text state cues))
                          (or (seq cues) (seq cells) (seq shows) (seq cols) default?)
                          (assoc :choice (retarget-choice state group-id)
                                 :choice-value :all)))})))

(defn retarget-value
  "Where the references to ref (a group or laser that goes) go: :retarget-to
   (All when absent, or when it is ref or no known ref), :keep (a laser's
   only: left pinned), or nil (cleared) for :inherit or an explicit nil."
  [state ref event]
  (let [target (get event :retarget-to :all)]
    (cond
      (or (nil? target) (= :inherit target)) nil
      (and (= :keep target) (rig/laser-of ref)) :keep
      (or (= target ref) (not (rig/known-ref? state target))) :all
      :else target)))

(defn- handle-zone-groups-remove
  [{:keys [group-id state] :as event}]
  (if (or (contains? built-in-groups group-id) (not (contains? (:zone-groups state) group-id)))
    {:state state}
    (let [target (retarget-value state group-id event)
          owners (apply owners-text (map count (ref-users state group-id)))
          deleted-name (rig/ref-name state group-id)
          selected (get-in state [:zone-group-ui :selected-group])
          new-state (-> state
                        (strip-membership group-id)
                        (refs/replace-refs {group-id target})
                        (update :zone-groups dissoc group-id)
                        (assoc-in [:zone-group-ui :selected-group] (when-not (= selected group-id) selected)))
          notice (str "Deleted " deleted-name
                      (when owners (str " · " (replaced-text state owners target))))]
      (h/show-notice new-state notice :info))))

(defn- handle-zone-groups-edit
  [{:keys [group-id state]}]
  (if (rig/derived-ref? group-id)
    {:state state}
    (let [group (get-in state [:zone-groups group-id])]
      {:state (-> state
                  (update-in [:ui :dialogs :zone-group-editor] merge
                             {:open? true
                              :editing? true
                              :group-id group-id
                              :name (:name group "")
                              :description (:description group "")
                              :color (:color group "#808080")}))})))

(defn- handle-zone-groups-save-edit
  [{:keys [group-id name description color state]}]
  (if (rig/derived-ref? group-id)
    {:state state}
    {:state (-> state
                (update-in [:zone-groups group-id] merge
                           {:name name
                            :description description
                            :color color})
                (assoc-in [:ui :dialogs :zone-group-editor :open?] false))}))

(defn- handle-zone-groups-set-editor-color
  [{:keys [color state]}]
  {:state (assoc-in state [:ui :dialogs :zone-group-editor :color] color)})

(defn- handle-set-default-target
  [{:keys [state] :as event}]
  {:state (assoc-in state [:config :default-target] (h/chosen-target event))})

(defn handle
  "Dispatch zone-group events to their handlers.
   
   Accepts events with :event/type in the :zone-groups/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :zone-groups/select (handle-zone-groups-select event)
    :zone-groups/show (handle-zone-groups-show event)
    :zone-groups/add (handle-zone-groups-add event)
    :zone-groups/create-new (handle-zone-groups-create-new event)
    :zone-groups/request-remove (handle-zone-groups-request-remove event)
    :zone-groups/remove (handle-zone-groups-remove event)
    :zone-groups/edit (handle-zone-groups-edit event)
    :zone-groups/save-edit (handle-zone-groups-save-edit event)
    :zone-groups/set-editor-color (handle-zone-groups-set-editor-color event)
    :zone-groups/set-default-target (handle-set-default-target event)
    {}))
