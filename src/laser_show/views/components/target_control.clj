(ns laser-show.views.components.target-control
  "One Target control for every place a target is set (zones plan Z4, 06
   §4.5, §7.1): an item, a group, a track or folder, a clip, the cue, a grid
   column, the show, a preview cell.

   menu-model is the menu as data (pure): Inherit (what the level would
   inherit, and from where), All, the groups, then Combine (several refs as
   one target). menu-items makes it menu items, a click continuing an event
   template with the row's :target; target-chip is the chip that opens it,
   and target-field the chip with \"Target:\" before it and where an
   inherited target comes from after it. A grid column's number is one too
   (column-target-header)."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.routing.targets :as targets]
            [laser-show.subs :as subs]
            [laser-show.views.components.applied-value :as applied-value]))

(def ^:private every-row-scopes #{:item :group :track :clip :cue :column :show})

(defn- inherit-text [names inherited]
  (if-let [t (:target inherited)]
    (str "Inherit (" (targets/target-text names t)
         (when-let [from (targets/from-text inherited)] (str " · " from))
         ")")
    "Inherit"))

(defn- ordered-groups
  [names]
  (into [] (comp (keep #(get-in names [:groups %])) (remove #(= :all (:id %)))) (:order names)))

(defn menu-model
  "The Target menu's rows for ctx, as data: each {:kind :text :checked?
   :target} (:target is what a click sets), :kind one of :inherit :master
   :ref (All) :header :group :separator :combine (its :rows, each a ref
   ticked or not, :target the own target with it toggled). ctx: {:scope
   :own (the level's own target; nil: it inherits) :inherited (the
   resolution it would inherit, for Inherit's text) :names (targets/names)
   :audience (the refs that reach the crowd)}. Scopes: :item :group :track
   :clip :cue :column, every row; :show, no Inherit (nothing set is All);
   :preview, Master (everything) for Inherit, no Combine; :pattern (a zone
   pattern's places, zones plan Z5), Every laser first, then All and the
   groups, ticked when ctx's :lane has them, no Inherit or Combine."
  [{:keys [scope own inherited names audience lane]}]
  (let [own (targets/normalize-target own)
        pattern? (= :pattern scope)
        in-lane (set lane)
        checked? (fn [ref] (if pattern? (contains? in-lane ref) (= own ref)))
        groups (for [g (ordered-groups names)]
                 {:kind :group :ref (:id g) :text (:name g) :checked? (checked? (:id g))
                  :audience? (contains? audience (:id g)) :target (:id g)})
        known (:groups names)
        missing (for [ref (targets/target-refs own)
                      :when (not (or (= :all ref) (contains? known ref)))]
                  {:kind :group :ref ref :text (str "⚠ " (targets/ref-name names ref)) :missing? true
                   :checked? true :target ref})]
    (vec
     (concat
      (cond
        (contains? (disj every-row-scopes :show) scope)
        [{:kind :inherit :text (inherit-text names inherited) :checked? (nil? own) :target nil}]
        (= :preview scope)
        [{:kind :master :text "Master (everything)" :checked? (nil? own) :target nil}]
        pattern?
        [{:kind :ref :ref :lane/lasers :text "Every laser, left to right" :checked? (checked? :lane/lasers) :target :lane/lasers}])
      [{:kind :ref :ref :all :text "All" :target :all
        :checked? (if (= :show scope) (or (nil? own) (= :all own)) (checked? :all))}]
      [{:kind :header :text "GROUPS"}]
      missing
      groups
      (when (contains? every-row-scopes scope)
        [{:kind :separator}
         {:kind :combine :text "Combine"
          :rows (vec (for [ref (map :id (ordered-groups names))]
                       {:ref ref
                        :text (targets/ref-name names ref)
                        :checked? (boolean (some #{ref} (targets/target-refs own)))
                        :target (targets/toggle own ref)}))}])))))

(defn- check [checked? text]
  (str (if checked? "✓ " "   ") text))

(defn menu-items
  "menu-model's rows as menu items; a click continues on-set (an event map)
   with the row's :target. Combine is a submenu of check boxes that stays
   open, so several refs can be ticked in a row; a tick the app refused (the
   show lock) goes again (applied-value)."
  [rows on-set]
  (into []
        (keep (fn [{:keys [kind text checked? target audience? rows]}]
                (case kind
                  :header {:fx/type :menu-item :text text :disable true :style-class ["menu-item" "target-menu-header"]}
                  :separator {:fx/type :separator-menu-item}
                  :combine {:fx/type :menu
                            :text text
                            :items (mapv (fn [{:keys [ref text checked? target]}]
                                           {:fx/type :custom-menu-item
                                            :hide-on-click false
                                            :content {:fx/type applied-value/applied-control
                                                      :property :selected
                                                      :address [on-set ref]
                                                      :value checked?
                                                      :on-change (fn [_] (assoc on-set :target target))
                                                      :desc {:fx/type :check-box
                                                             :text text}}})
                                         rows)}
                  :group (cond-> {:fx/type :menu-item
                                  :text (check checked? (cond-> text audience? (str " · audience")))
                                  :on-action (assoc on-set :target target)}
                           audience? (assoc :style-class ["menu-item" "target-menu-audience"]))
                  {:fx/type :menu-item
                   :text (check checked? text)
                   :on-action (assoc on-set :target target)})))
        rows))

(defn chip-text
  "What a chip says: the target the level ends up with (its own, else the
   inherited one, in brackets); compact? (the timeline's rows) just the
   names."
  [names own inherited compact?]
  (let [t (or (targets/normalize-target own) (:target inherited))
        text (if compact?
               (str/join " + " (map #(targets/ref-name names %) (targets/target-refs t)))
               (targets/target-text names t))
        text (if (str/blank? text) "All" text)]
    (if (some? (targets/normalize-target own)) text (str "(" text ")"))))

(defn menu-context
  "What menu-model reads besides the level (:names :audience), from the
   subs."
  [context]
  {:names (fx/sub-ctx context subs/names-ctx)
   :audience (fx/sub-ctx context subs/vibe-audience-groups)})

(defn target-chip
  "The Target chip (06 §4.5): a menu button shaped like the timeline's zone
   chip, saying what the target ends up as (dim, in brackets, when it is
   inherited), its menu menu-items of the scope's rows. Props: :id :scope
   :own (the level's own target) :inherited (what it would inherit, a
   resolution) :on-set (an event map; a choice adds :target) :tooltip
   :compact? (the timeline's rows: the groups' names, and a width it keeps
   to)."
  [{:keys [fx/context id scope own inherited on-set tooltip compact?]}]
  (let [{:keys [names] :as ctx} (menu-context context)
        rows (menu-model (assoc ctx :scope scope :own own :inherited inherited))
        own (targets/normalize-target own)]
    (cond-> {:fx/type :menu-button
             :text (if (and (nil? own) (= :show scope))
                     "All"
                     (chip-text names own inherited compact?))
             :style-class (cond-> ["menu-button" "target-chip"]
                            compact? (conj "target-chip-compact")
                            (and (nil? own) (not= :show scope)) (conj "target-chip-inherited")
                            (some :missing? rows) (conj "target-chip-missing"))
             :focus-traversable false
             :min-width :use-pref-size
             :items (menu-items rows on-set)}
      compact? (assoc :max-width 96)
      id (assoc :id id)
      tooltip (assoc :tooltip {:fx/type :tooltip :text tooltip}))))

(defn target-field
  "\"Target:\", the chip, then, dim, where an inherited target comes from
   (\"from column 3\"). Props: target-chip's, and :from-id. The chip gets
   them without the context cljfx gave the field: it gets its own."
  [{:keys [own inherited from-id] :as props}]
  (let [from (when (nil? (targets/normalize-target own)) (targets/from-text inherited))]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children (cond-> [{:fx/type :label :text "Target:" :min-width :use-pref-size :style-class ["label" "target-field-label"]}
                        (assoc (dissoc props :fx/context) :fx/type target-chip)]
                 from (conj (cond-> {:fx/type :label :text from :min-width :use-pref-size :style-class ["label" "target-from"]}
                              from-id (assoc :id from-id))))}))

(defn- column-tooltip [names col own show-target]
  (if own
    (str "Column " (inc col) ": cues here without a target of their own use "
         (targets/target-text names own))
    (str "Column " (inc col) ": no default (cues use the show default: "
         (or (targets/target-text names show-target) "All") ")")))

(defn column-target-header
  "A grid column's number, which sets the column's default target (06
   §7.3): \"3\", \"3 · L\", \"3 · All\"; a click opens the Target menu in
   the :column scope. Props: :col :id :width :height :font-size
   (grid-tab's column number's)."
  [{:keys [fx/context col id width height font-size]}]
  (let [{:keys [names] :as ctx} (menu-context context)
        own (targets/normalize-target (fx/sub-ctx context subs/column-target col))
        show-target (targets/normalize-target (fx/sub-ctx context subs/default-target))
        text (when own (:text (or (targets/badge names #{own}) {:text "All"})))
        label (str/join " · " (remove nil? [(str (inc col)) text]))]
    {:fx/type :menu-button
     :id id
     :text label
     :content-display :graphic-only
     :graphic {:fx/type :label :text label :style-class ["label" "grid-column-header-text"]}
     :style-class (cond-> ["menu-button" "grid-column-header"] own (conj "grid-column-header-set"))
     :style (str "-fx-font-size: " font-size "px;")
     :focus-traversable false
     :alignment :center
     :min-width width :pref-width width :max-width width
     :min-height height :pref-height height :max-height height
     :tooltip {:fx/type :tooltip :text (column-tooltip names col own show-target)}
     :items (menu-items (menu-model (assoc ctx
                                           :scope :column
                                           :own own
                                           :inherited (targets/cue-fallback nil nil show-target)))
                        {:event/type :grid/set-column-target :col col})}))
