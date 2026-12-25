(ns laser-show.views.tabs.vibes
  "The Vibes tab, setting up vibe mode: the checklist while a step is left, the vibes
   list on the left, the vibe edited on the right (name, colour,
   audience, a tab per pad with its options and tap reactions, the picker), then the
   lint while it has rows. Every control dispatches an event; the view keeps only the
   name being typed."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.subs :as subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.vibes.groups :as groups]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.vibe-picker :as vibe-picker]))

(defn- checklist [{:keys [fx/context]}]
  (let [steps (fx/sub-ctx context vibe-subs/vibe-checklist)
        todo? (not-every? :done? steps)]
    {:fx/type :h-box
     :id "vibe-checklist"
     :spacing 20
     :visible todo?
     :managed todo?
     :children (mapv (fn [{:keys [step text done?]}]
                       {:fx/type :label
                        :id (str "vibe-check-" (name step))
                        :style-class (cond-> ["vibe-check"] done? (conj "vibe-check-done"))
                        :text (str (if done? "✓ " "○ ") text)})
                     steps)}))

(defn- card-menu
  [id i n]
  (let [item (fn [part text event]
               {:fx/type :menu-item :id (str "vibe-card-" (name id) "-" part) :text text :on-action event})]
    {:fx/type :context-menu
     :items [(item "duplicate" "Duplicate" {:event/type :vibe/duplicate :vibe id})
             (assoc (item "up" "Move up" {:event/type :vibe/move :vibe id :to (dec i)}) :disable (zero? i))
             (assoc (item "down" "Move down" {:event/type :vibe/move :vibe id :to (inc i)}) :disable (= i (dec n)))
             (item "delete" "Delete" {:event/type :vibe/remove :vibe id})]}))

(defn- vibe-card [i n {:keys [id color selected? current? auto?] vibe-name :name}]
  {:fx/type :button
   :fx/key id
   :id (str "vibe-card-" (name id))
   :style-class (cond-> ["button" "row"] selected? (conj "selected"))
   :focus-traversable true
   :max-width Double/MAX_VALUE
   :alignment :center-left
   :graphic {:fx/type :region
             :style-class "vibe-swatch"
             :style (when color (str "-fx-background-color: " color ";"))
             :min-width 14 :min-height 14 :max-width 14 :max-height 14}
   :text (str vibe-name (when auto? "  · auto") (when current? "  · now"))
   :context-menu (card-menu id i n)
   :on-action {:event/type :vibe/select-for-edit :vibe id}})

(defn- vibe-list
  [{:keys [fx/context]}]
  (let [vibes (fx/sub-ctx context vibe-subs/vibe-list)]
    {:fx/type :v-box
     :id "vibe-list"
     :spacing 6
     :padding {:right 8}
     :children [{:fx/type :label :style-class "section-title" :text "VIBES"}
                {:fx/type :split-menu-button
                 :id "vibe-add"
                 :style-class ["split-menu-button" "primary"]
                 :text "New vibe"
                 :on-action {:event/type :vibe/add}
                 :items [{:fx/type :menu-item
                          :id "vibe-make-from-groups"
                          :text "One vibe per group"
                          :on-action {:event/type :vibe/make-from-groups}}]}
                {:fx/type :v-box
                 :spacing 4
                 :children (if (seq vibes)
                             (u/mapv-indexed #(vibe-card %1 (count vibes) %2) vibes)
                             [{:fx/type :label :style-class "hint" :text "No vibes yet"}])}]}))

(defn- name-field
  [{:keys [vibe text]}]
  {:fx/type commit-field/commit-field
   :id "vibe-name-field"
   :text (or text "")
   :pref-width 200
   :on-commit (fn [typed]
                (when-not (str/blank? typed)
                  {:event/type :vibe/rename :vibe vibe :name typed}))})

(defn- color-swatches [{:keys [vibe color]}]
  {:fx/type :h-box
   :spacing 4
   :alignment :center-left
   :children (u/mapv-indexed (fn [i c]
                                 {:fx/type :button
                                  :id (str "vibe-color-" i)
                                  :style-class (cond-> ["button" "vibe-swatch"] (= c color) (conj "vibe-swatch-selected"))
                                  :style (str "-fx-background-color: " c ";")
                                  :focus-traversable false
                                  :min-width 18 :min-height 18 :max-width 18 :max-height 18
                                  :on-action {:event/type :vibe/set-color :vibe vibe :color c}})
                               library/palette)})

(defn tap-menu-section
  "{:header :entries} of the Tap reactions menu for role (:any: the templates that
   follow any of HIT, ACCENT, FLASH), each {:kind :text}."
  [role]
  {:header (library/role-names role)
   :entries (for [{:keys [kind menu] :as template} reactions/templates
                  :when (= role (:role template))]
              {:kind kind :text menu})})

(defn- tap-menu
  [vibe menu-id roles auto?]
  {:fx/type :menu-button
   :id menu-id
   :disable auto?
   :style-class ["menu-button" "compact"]
   :focus-traversable false
   :text "Tap reactions"
   :items (into []
                (comp (map-indexed (fn [i role]
                                     (let [{:keys [header entries]} (tap-menu-section role)]
                                       (concat (when (pos? i) [{:fx/type :separator-menu-item}])
                                               [{:fx/type :menu-item :text header :disable true}]
                                               (for [{:keys [kind text]} entries]
                                                 {:fx/type :menu-item
                                                  :id (str "vibe-tap-" (name kind))
                                                  :text text
                                                  :on-action {:event/type :vibe/add-reaction :vibe vibe :kind kind}})))))
                      cat)
                roles)})

(defn- role-reactions
  [{:keys [fx/context vibe role roles auto?]}]
  (let [moves (get (fx/sub-ctx context vibe-subs/vibe-edited-reactions) role)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [(tap-menu vibe (str "vibe-tap-menu-" (name role)) roles auto?)
                {:fx/type :label
                 :id (str "vibe-reactions-" (name role))
                 :style-class (if (seq moves) "label-secondary" "hint")
                 :text (if (seq moves) (str/join " · " (map :name moves)) "none yet")}]}))

(def ^:private audience-tip
  "Cues and effects that can reach the crowd may play in this vibe")

(defn- editor-header [{:keys [fx/context]}]
  (let [{:keys [id color allow-audience?] vibe-name :name} (fx/sub-ctx context vibe-subs/vibe-editor)]
    {:fx/type :h-box
     :spacing 14
     :alignment :center-left
     :children [{:fx/type name-field :fx/key id :vibe id :text vibe-name}
                {:fx/type color-swatches :vibe id :color color}
                {:fx/type applied-value/applied-control
                 :fx/key id
                 :property :selected
                 :address [id :allow-audience?]
                 :value allow-audience?
                 :on-change (fn [on?] {:event/type :vibe/set-option :vibe id :key :allow-audience? :value on?})
                 :desc {:fx/type :check-box
                        :id "vibe-allow-audience"
                        :style-class ["check-box" "vibe-check-box"]
                        :text "Allow audience cues"
                        :tooltip {:fx/type :tooltip :text audience-tip}}}]}))

(def ^:private tabs [:hit :accent :flash :background])

(def ^:private slot-tab
  {:hit :hit :accent :accent :flash-cue :flash :flash-fx :flash :bed :background :fx :background})

(def ^:private tab-slots
  {:flash [:flash-cue :flash-fx] :background [:bed :fx]})

(defn- cue-and-fx
  [vibe tab]
  (let [[cue fx] (mapv #(library/slot-cells vibe %) (tab-slots tab))]
    [(first cue) fx]))

(defn tab-slot
  "The slot a click on tab edits, slot being the one edited now: HIT's and ACCENT's
   own; for FLASH and BACKGROUND slot if it is theirs, else their effects when they
   have effects but no cue, else their cue."
  [vibe tab slot]
  (if-let [[cue-slot fx-slot] (tab-slots tab)]
    (let [[cell fx] (cue-and-fx vibe tab)]
      (cond
        (= tab (slot-tab slot)) slot
        (and (nil? cell) (seq fx)) fx-slot
        :else cue-slot))
    tab))

(defn tab-text
  "A tab's text: its name, then what it holds: \"HIT 4\", \"FLASH A6 + 1 fx\",
   \"BACKGROUND –\", cell-name naming a cue key's cell (nil when it is nowhere)."
  [vibe tab cell-name]
  (str (str/upper-case (name tab)) " "
       (if (tab-slots tab)
         (let [[cell fx] (cue-and-fx vibe tab)
               place (some-> cell cell-name)
               parts (cond-> []
                       place (conj place)
                       (seq fx) (conj (str (count fx) " fx")))]
           (if (seq parts) (str/join " + " parts) "–"))
         (count (library/slot-cells vibe tab)))))

(defn- slot-tabs [{:keys [fx/context]}]
  (let [{:keys [slot] :as vibe} (fx/sub-ctx context vibe-subs/vibe-editor)]
    {:fx/type :h-box
     :id "vibe-slots"
     :spacing 2
     :children (mapv (fn [tab]
                       {:fx/type :button
                        :id (str "vibe-tab-" (name tab))
                        :style-class (cond-> ["tab-btn"] (= tab (slot-tab slot)) (conj "tab-btn-active"))
                        :focus-traversable false
                        :text (tab-text vibe tab #(some->> % (fx/sub-ctx context subs/key-slot) (apply u/cell-label)))
                        :on-action {:event/type :vibe/set-slot :slot (tab-slot vibe tab slot)}})
                     tabs)}))

(defn- slot-switch
  [slot]
  (let [[cue-slot fx-slot] (tab-slots (slot-tab slot))
        button (fn [s text]
                 {:fx/type :button
                  :id (str "vibe-slot-" (name s))
                  :style-class (cond-> ["button" "compact"] (= s slot) (conj "on"))
                  :focus-traversable false
                  :text text
                  :on-action {:event/type :vibe/set-slot :slot s}})]
    {:fx/type :h-box
     :spacing 2
     :children [(button cue-slot "A cue") (button fx-slot "Effects")]}))

(defn length-text
  "How long a HIT or ACCENT cue plays, for its Plays menu: \"for 1 beat\",
   \"for ½ beat\", \"for 2 beats\", \"while held\", \"until the next press\"."
  [{:keys [mode beats]}]
  (case mode
    :gate "while held"
    :sustain "until the next press"
    (cond
      (== 0.5 beats) "for ½ beat"
      (== 1 beats) "for 1 beat"
      (== beats (Math/rint beats)) (str "for " (long beats) " beats")
      :else (str "for " beats " beats"))))

(def ^:private lengths
  [[:decay 0.5 "half"] [:decay 1.0 "1"] [:decay 2.0 "2"] [:decay 4.0 "4"] [:decay 8.0 "8"]
   nil [:gate nil "gate"] [:sustain nil "sustain"]])

(defn- pool-options
  [{:keys [id role select] :as pool}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children [{:fx/type :label :style-class "label-secondary" :text "Plays"}
              {:fx/type :menu-button
               :id "vibe-length"
               :style-class ["menu-button" "compact"]
               :focus-traversable false
               :text (length-text pool)
               :items (mapv (fn [[mode beats part]]
                              (if mode
                                {:fx/type :menu-item
                                 :id (str "vibe-length-" part)
                                 :text (length-text {:mode mode :beats beats})
                                 :on-action {:event/type :vibe/set-length :vibe id :role role :mode mode :beats beats}}
                                {:fx/type :separator-menu-item}))
                            lengths)}
              {:fx/type applied-value/applied-control
               :fx/key [id role]
               :property :selected
               :address [id role :select]
               :value (= :sequence select)
               :on-change (fn [on?] {:event/type :vibe/set-option :vibe id :role role :key :select
                                     :value (if on? :sequence :shuffle)})
               :desc {:fx/type :check-box
                      :id "vibe-in-order"
                      :style-class ["check-box" "vibe-check-box"]
                      :text "In order"}}]})

(defn- slot-options [{:keys [fx/context]}]
  (let [{:keys [id slot from-group] :as vibe} (fx/sub-ctx context vibe-subs/vibe-editor)
        auto? (some? from-group)
        rows (fn [role roles & above]
               {:fx/type :v-box
                :spacing 8
                :children (conj (vec above) {:fx/type role-reactions :vibe id :role role :roles roles :auto? auto?})})]
    (case (slot-tab slot)
      (:hit :accent) (rows slot [slot :any] (assoc (get vibe slot) :fx/type pool-options :id id :role slot))
      :flash (rows :flash [:flash :any]
                   (slot-switch slot)
                   {:fx/type applied-value/applied-control
                    :fx/key id
                    :property :selected
                    :address [id :flash :solo?]
                    :value (get-in vibe [:flash :solo?])
                    :on-change (fn [on?] {:event/type :vibe/set-option :vibe id :role :flash
                                          :key :solo? :value on?})
                    :desc {:fx/type :check-box
                           :id "vibe-solo"
                           :disable auto?
                           :style-class ["check-box" "vibe-check-box"]
                           :text "Solo: HIT, ACCENT and the bed step aside while FLASH is held"}})
      :background (rows :vibe [:vibe] (slot-switch slot))
      nil)))

(defn- picks [{:keys [fx/context]}]
  (let [{:keys [id from-group]} (fx/sub-ctx context vibe-subs/vibe-editor)
        auto? (some? from-group)]
    {:fx/type :v-box
     :spacing 10
     :children [{:fx/type :h-box
                 :id "vibe-auto-row"
                 :spacing 14
                 :alignment :center-left
                 :visible auto?
                 :managed auto?
                 :children [{:fx/type :label
                             :id "vibe-auto"
                             :style-class "label-secondary"
                             :text (str "Auto · " (groups/group-names from-group))}
                            {:fx/type :button
                             :id "vibe-make-editable"
                             :style-class ["button" "compact"]
                             :focus-traversable false
                             :text "Make Editable"
                             :tooltip {:fx/type :tooltip :text "Keep today's picks and change them by hand"}
                             :on-action {:event/type :vibe/make-editable :vibe id}}]}
                {:fx/type :v-box
                 :disable auto?
                 :opacity (if auto? 0.5 1.0)
                 :children [{:fx/type vibe-picker/picker :auto? auto?}]}]}))

(def ^:private lint-marks {:error "✕" :warn "⚠" :info "ⓘ"})

(defn- lint [{:keys [fx/context]}]
  (let [rows (fx/sub-ctx context vibe-subs/vibe-lint)]
    {:fx/type :v-box
     :id "vibe-lint"
     :spacing 3
     :visible (boolean (seq rows))
     :managed (boolean (seq rows))
     :children (into [{:fx/type :label :style-class "section-title" :text "BEFORE THE SHOW"}]
                     (map (fn [{:keys [level text]}]
                            {:fx/type :label
                             :style-class ["vibe-lint-row" (str "vibe-lint-" (name level))]
                             :wrap-text true
                             :graphic {:fx/type :label
                                       :style-class ["vibe-lint-mark" (str "vibe-lint-" (name level))]
                                       :text (lint-marks level)}
                             :text text}))
                     rows)}))

(defn- no-vibes [_]
  {:fx/type :label
   :style-class "hint"
   :wrap-text true
   :text "No vibes yet. Click New vibe, or its arrow for one per group."})

(defn vibes-tab
  "The Vibes tab: the checklist above, the vibes on the left, the vibe edited
   and its picker on the right."
  [{:keys [fx/context]}]
  (let [vibe? (some? (fx/sub-ctx context vibe-subs/vibe-edited-id))]
    {:fx/type :v-box
     :id "vibes-content"
     :spacing 12
     :padding 16
     :children [{:fx/type checklist}
                {:fx/type :h-box
                 :spacing 20
                 :v-box/vgrow :always
                 :children [{:fx/type :scroll-pane
                             :style-class ["scroll-pane" "scroll-pane-dark"]
                             :fit-to-width true
                             :min-width 300
                             :pref-width 310
                             :max-width 340
                             :hbar-policy :never
                             :content {:fx/type vibe-list}}
                            {:fx/type :scroll-pane
                             :style-class ["scroll-pane" "scroll-pane-dark"]
                             :fit-to-width true
                             :h-box/hgrow :always
                             :content {:fx/type :v-box
                                       :id "vibe-editor"
                                       :spacing 10
                                       :padding {:right 8}
                                       :children (if vibe?
                                                   [{:fx/type editor-header}
                                                    {:fx/type slot-tabs}
                                                    {:fx/type slot-options}
                                                    {:fx/type picks}
                                                    {:fx/type lint}]
                                                   [{:fx/type no-vibes}
                                                    {:fx/type lint}])}}]}]}))
