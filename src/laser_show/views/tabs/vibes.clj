(ns laser-show.views.tabs.vibes
  "The Vibes tab, setting up vibe mode: the to-do, the vibes list and the Controls panel
   on the left, the vibe edited on the right (name, colour, audience, slots, tap
   reactions, the picker), then the lint. Every control dispatches an event; the view
   keeps only the name being typed and whether the rules are open."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.vibe-controls :as vibe-controls]
            [laser-show.views.components.vibe-picker :as vibe-picker]))

(defn- checklist [{:keys [fx/context]}]
  {:fx/type :h-box
   :id "vibe-checklist"
   :spacing 20
   :children (mapv (fn [{:keys [step text done?]}]
                     {:fx/type :label
                      :id (str "vibe-check-" (name step))
                      :style-class (cond-> ["vibe-check"] done? (conj "vibe-check-done"))
                      :text (str (if done? "✓ " "○ ") text)})
                   (fx/sub-ctx context vibe-subs/vibe-checklist))})

(defn- card-menu
  [id i n]
  (let [item (fn [part text event]
               {:fx/type :menu-item :id (str "vibe-card-" (name id) "-" part) :text text :on-action event})]
    {:fx/type :context-menu
     :items [(item "duplicate" "Duplicate" {:event/type :vibe/duplicate :vibe id})
             (assoc (item "up" "Move up" {:event/type :vibe/move :vibe id :to (dec i)}) :disable (zero? i))
             (assoc (item "down" "Move down" {:event/type :vibe/move :vibe id :to (inc i)}) :disable (= i (dec n)))
             (item "delete" "Delete" {:event/type :vibe/remove :vibe id})]}))

(defn- vibe-card [i n {:keys [id color selected? current?] vibe-name :name}]
  {:fx/type :button
   :fx/key id
   :id (str "vibe-card-" (name id))
   :style-class (cond-> ["vibe-card"] selected? (conj "vibe-card-selected"))
   :focus-traversable true
   :max-width Double/MAX_VALUE
   :alignment :center-left
   :graphic {:fx/type :region
             :style-class "vibe-swatch"
             :style (when color (str "-fx-background-color: " color ";"))
             :min-width 14 :min-height 14 :max-width 14 :max-height 14}
   :text (str vibe-name (when current? "  · now"))
   :context-menu (card-menu id i n)
   :on-action {:event/type :vibe/select-for-edit :vibe id}})

(defn- vibe-list
  [{:keys [fx/context]}]
  (let [vibes (fx/sub-ctx context vibe-subs/vibe-list)]
    {:fx/type :v-box
     :id "vibe-list"
     :spacing 6
     :children [{:fx/type :label :style-class "vibe-section-title" :text "VIBES"}
                {:fx/type :split-menu-button
                 :id "vibe-add"
                 :style-class ["split-menu-button" "vibe-add"]
                 :text "New vibe"
                 :on-action {:event/type :vibe/add}
                 :items [{:fx/type :menu-item
                          :id "vibe-make-from-rows"
                          :text "One vibe per grid row"
                          :on-action {:event/type :vibe/make-from-rows}}]}
                {:fx/type :v-box
                 :spacing 4
                 :children (if (seq vibes)
                             (u/mapv-indexed #(vibe-card %1 (count vibes) %2) vibes)
                             [{:fx/type :label :style-class "label-hint" :text "No vibes yet"}])}]}))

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
                                  :style-class (cond-> ["vibe-swatch"] (= c color) (conj "vibe-swatch-selected"))
                                  :style (str "-fx-background-color: " c ";")
                                  :focus-traversable false
                                  :min-width 18 :min-height 18 :max-width 18 :max-height 18
                                  :on-action {:event/type :vibe/set-color :vibe vibe :color c}})
                               library/palette)})

(def ^:private role-names
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :any "HIT, ACCENT or FLASH"})

(defn tap-menu-section
  "{:header :entries} of the Tap reactions menu for role (:any: the templates that
   follow any of HIT, ACCENT, FLASH), each {:kind :text :hint}; an entry with a hint is
   greyed out."
  [role hints]
  {:header (role-names role)
   :entries (for [{:keys [kind menu] :as template} reactions/templates
                  :when (= role (:role template))
                  :let [hint (get hints kind)]]
              {:kind kind :text (if hint (str menu " — " hint) menu) :hint hint})})

(defn- tap-menu
  [vibe menu-id roles hints]
  {:fx/type :menu-button
   :id menu-id
   :style-class ["menu-button" "vibe-option"]
   :focus-traversable false
   :text "Tap reactions"
   :items (into []
                (comp (map-indexed (fn [i role]
                                     (let [{:keys [header entries]} (tap-menu-section role hints)]
                                       (concat (when (pos? i) [{:fx/type :separator-menu-item}])
                                               [{:fx/type :menu-item :text header :disable true}]
                                               (for [{:keys [kind text hint]} entries]
                                                 {:fx/type :menu-item
                                                  :id (str "vibe-tap-" (name kind))
                                                  :text text
                                                  :disable (some? hint)
                                                  :on-action {:event/type :vibe/add-reaction :vibe vibe :kind kind}})))))
                      cat)
                roles)})

(defn- role-reactions
  [{:keys [fx/context vibe role roles]}]
  (let [moves (get (fx/sub-ctx context vibe-subs/vibe-edited-reactions) role)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [(tap-menu vibe (str "vibe-tap-menu-" (name role)) roles (fx/sub-ctx context vibe-subs/vibe-tap-hints))
                {:fx/type :label
                 :id (str "vibe-reactions-" (name role))
                 :style-class (if (seq moves) "label-secondary" "label-hint")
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

(defn- one-and-fx
  [vibe tab]
  (case tab
    :flash [(get-in vibe [:flash :cue]) (get-in vibe [:flash :fx])]
    :background [(:bed vibe) (:fx vibe)]))

(defn tab-slot
  "The slot a click on tab (:hit :accent :flash :background) edits, slot
   being the one edited now: HIT and ACCENT their own; FLASH and BACKGROUND
   the slot of theirs edited now, else their effects when they have effects
   but no cue, else their cue."
  [vibe tab slot]
  (if-let [[cue-slot fx-slot] (tab-slots tab)]
    (let [[cell fx] (one-and-fx vibe tab)]
      (cond
        (= tab (slot-tab slot)) slot
        (and (nil? cell) (seq fx)) fx-slot
        :else cue-slot))
    tab))

(defn tab-text
  "A tab's text: its name, then what it holds: \"HIT 4\", \"FLASH A6 + 1 fx\",
   \"BACKGROUND –\"."
  [vibe tab]
  (str (str/upper-case (name tab)) " "
       (if (tab-slots tab)
         (let [[[col row :as cell] fx] (one-and-fx vibe tab)
               parts (cond-> []
                       cell (conj (u/cell-label col row))
                       (seq fx) (conj (str (count fx) " fx")))]
           (if (seq parts) (str/join " + " parts) "–"))
         (count (get-in vibe [tab :cells])))))

(defn- slot-tabs [{:keys [fx/context]}]
  (let [{:keys [slot] :as vibe} (fx/sub-ctx context vibe-subs/vibe-editor)]
    {:fx/type :h-box
     :id "vibe-slots"
     :spacing 2
     :children (mapv (fn [tab]
                       {:fx/type :button
                        :id (str "vibe-tab-" (name tab))
                        :style-class (cond-> ["vibe-slot"] (= tab (slot-tab slot)) (conj "vibe-slot-active"))
                        :focus-traversable false
                        :text (tab-text vibe tab)
                        :on-action {:event/type :vibe/set-slot :slot (tab-slot vibe tab slot)}})
                     tabs)}))

(defn- slot-switch
  [slot]
  (let [[cue-slot fx-slot] (tab-slots (slot-tab slot))
        button (fn [s text]
                 {:fx/type :button
                  :id (str "vibe-slot-" (name s))
                  :style-class (cond-> ["vibe-option"] (= s slot) (conj "vibe-option-active"))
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
  [[:decay 0.5 "0.5"] [:decay 1.0 "1"] [:decay 2.0 "2"] [:decay 4.0 "4"] [:decay 8.0 "8"]
   nil [:gate nil "gate"] [:sustain nil "sustain"]])

(defn- pool-options
  [{:keys [id role select] :as pool}]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children [{:fx/type :label :style-class "label-secondary" :text "Plays"}
              {:fx/type :menu-button
               :id "vibe-length"
               :style-class ["menu-button" "vibe-option"]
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
  (let [{:keys [id slot] :as vibe} (fx/sub-ctx context vibe-subs/vibe-editor)
        rows (fn [role roles & above]
               {:fx/type :v-box
                :spacing 8
                :children (conj (vec above) {:fx/type role-reactions :vibe id :role role :roles roles})})]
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
                           :style-class ["check-box" "vibe-check-box"]
                           :text "Solo: HIT, ACCENT and the bed step aside while FLASH is held"}})
      :background (rows :vibe [:vibe] (slot-switch slot)))))

(def ^:private lint-marks {:error "✕" :warn "⚠" :info "ⓘ"})

(defn- lint [{:keys [fx/context]}]
  (let [rows (fx/sub-ctx context vibe-subs/vibe-lint)]
    {:fx/type :v-box
     :id "vibe-lint"
     :spacing 3
     :children (into [{:fx/type :label :style-class "vibe-section-title" :text "BEFORE THE SHOW"}]
                     (if (seq rows)
                       (map (fn [{:keys [level text]}]
                              {:fx/type :label
                               :style-class ["vibe-lint-row" (str "vibe-lint-" (name level))]
                               :wrap-text true
                               :graphic {:fx/type :label
                                         :style-class ["vibe-lint-mark" (str "vibe-lint-" (name level))]
                                         :text (lint-marks level)}
                               :text text})
                            rows)
                       [{:fx/type :label :style-class "label-hint" :text "Nothing to fix"}]))}))

(def ^:private rules
  ["One feel per vibe: the same colours and energy; the shapes may differ."
   "3 to 6 cues in HIT. Two repeat too visibly, and ten hide what you could cut."
   "ACCENT: one to three bigger or rarer cues."
   "FLASH: one dramatic cue, or a set of effects, not both."
   "Keep cues that reach the audience out of the pools."
   "4 to 6 vibes in a set, from low energy to high. Name them by feel, not by shape."
   (str "One or two tap reactions per role: a Punch or a Step on HIT, a Flip or a Scatter on ACCENT, a Swell or a "
        "Strobe on FLASH, a Fade in on VIBE. More blur together. To combine two on one parameter, stack two effects "
        "(two Scales multiply).")])

(defn- rules-of-thumb [_]
  {:fx/type :titled-pane
   :id "vibe-rules"
   :style-class ["titled-pane" "vibe-rules"]
   :text "Rules of thumb"
   :expanded false
   :animated false
   :content {:fx/type :v-box
             :spacing 4
             :padding 8
             :children (mapv (fn [rule] {:fx/type :label :style-class "vibe-rule" :wrap-text true :text (str "• " rule)})
                             rules)}})

(defn- no-vibes [_]
  {:fx/type :label
   :style-class "label-hint"
   :wrap-text true
   :text "No vibes yet. Click New vibe, or its arrow for one per grid row."})

(defn vibes-tab
  "The Vibes tab: the checklist above, the vibes and the controls on the
   left, the vibe edited and its picker on the right."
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
                             :content {:fx/type :v-box
                                       :spacing 18
                                       :padding {:right 8}
                                       :children [{:fx/type vibe-list}
                                                  {:fx/type vibe-controls/controls-panel}]}}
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
                                                    {:fx/type vibe-picker/picker}
                                                    {:fx/type lint}
                                                    {:fx/type rules-of-thumb}]
                                                   [{:fx/type no-vibes}
                                                    {:fx/type lint}
                                                    {:fx/type rules-of-thumb}])}}]}]}))
