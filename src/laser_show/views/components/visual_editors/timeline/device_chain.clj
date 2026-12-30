(ns laser-show.views.components.visual-editors.timeline.device-chain
  "The selected clip's, track's or folder's effects as a row of cards (Ableton's device
   view): on/off, move, remove and the effect-parameter-editor, then the effects in its
   groups and a group clip's children, on/off and edited in place. A card folds to a
   narrow strip. Several clips show the effects they share, edited together. The browser
   adds an effect, a click appending, a drag inserting where dropped."
  (:require [clojure.string :as str]
            [cljfx.api :as fx]
            [cljfx.lifecycle :as lifecycle]
            [cljfx.mutator :as mutator]
            [cljfx.prop :as prop]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.presets :as presets]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.poses :as poses]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.shared-effects :as shared-effects]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.waves :as waves]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.visual-editors.timeline.add-automation :as add-automation]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar])
  (:import [javafx.application Platform]
           [javafx.css PseudoClass]
           [javafx.scene Node Parent]
           [javafx.scene.control ButtonBase ScrollPane]
           [javafx.scene.input DragEvent MouseButton MouseEvent TransferMode]))

(defn- card-button [{:keys [id icon tooltip disable on-action]}]
  (cond-> {:fx/type :button
           :style-class ["button" "quiet"]
           :focus-traversable false
           :graphic {:fx/type fa/icon :name icon :size 10}
           :tooltip {:fx/type :tooltip :text tooltip}
           :disable (boolean disable)
           :on-action on-action}
    id (assoc :id id)))

(defn- automation-menu
  [{:keys [fx/context show-id target idx effect owner-id]}]
  (let [clip-id (when (= :clip (:kind target)) (:id (:entity target)))
        e (:id effect)
        id (str "timeline-device-automate-" idx)
        specs (effects/automatable-specs (:effect-id effect))
        overridden (fx/sub-ctx context timeline-subs/overridden-params show-id)
        of-effect (fn [pairs] (into [] (comp (filter #(= e (first %))) (keep #(get specs (second %)))) pairs))]
    {:fx/type add-automation/add-menu
     :id id
     :text "+ Automation"
     :style-class ["menu-button" "compact" "tl-device-automate"]
     :show-id show-id :effect effect :clip-id clip-id :owner-id owner-id
     :track-id (when-not clip-id (:id (:entity target)))
     :shows (of-effect (fx/sub-ctx context timeline-subs/unshown-curves show-id))
     :blocked (when (and clip-id (not (fx/sub-ctx context timeline-subs/clip-row-shown? show-id clip-id)))
                "Expand the folder to edit its automation")
     :more (cond-> (mapv (fn [{:keys [key label]}]
                           {:fx/type :menu-item :id (str id "-re-enable-" (name key)) :text (str "Re-Enable " label)
                            :on-action {:event/type :timeline/apply-op :show-id show-id
                                        :op {:op :re-enable-automation :effect-instance-id e :param-key key}}})
                         (of-effect overridden))
             (and clip-id (poses/posed? effect))
             (conj {:fx/type :menu-item :id (str "timeline-device-split-poses-" idx) :text "Split into Curves"
                    :on-action {:event/type :timeline/split-poses :show-id show-id :clip-id clip-id :effect-instance-id e}}))}))

(defn- write-button
  [{:keys [show-id idx effect effect-def beat write?]}]
  {:fx/type :toggle-button
   :id (str "timeline-device-write-" idx)
   :style-class ["toggle-button" "tl-device-write"]
   :focus-traversable false
   :min-width :use-pref-size
   :text (if (and write? beat) (str "◆ " (toolbar/bar-beat-sub beat)) "◆")
   :selected (boolean write?)
   :disable (or (empty? (effects/automatable-params effect-def)) (boolean (get-in effect [:keyframe-modulator :enabled?])))
   :tooltip {:fx/type :tooltip
             :text (if write?
                     "What you move here sets a point in its curve, at the insert marker. While the show plays, it overrides the curve instead."
                     "Set points in curves at the insert marker with what you move here")}
   :on-action {:event/type :timeline/toggle-write-curves :show-id show-id :effect-instance-id (:id effect)}})

(defn- pose-button
  [{:keys [show-id clip-id idx effect beat]}]
  {:fx/type :button
   :id (str "timeline-device-pose-" idx)
   :style-class ["button" "tl-device-write"]
   :focus-traversable false
   :min-width :use-pref-size
   :text (str "+◆ " (toolbar/bar-beat-sub beat))
   :tooltip {:fx/type :tooltip :text "Add a pose at the insert marker: every value as it plays there, for the editor below to change"}
   :on-action {:event/type :timeline/add-pose :show-id show-id :clip-id clip-id :effect-instance-id (:id effect)}})

(defn- nested-effects
  [node owner-path within]
  (letfn [(in-groups [fxs path within]
            (mapcat (fn [i fx]
                      (let [path (conj path i)]
                        (cond
                          (chains/group? fx) (in-groups (:items fx) (conj path :items) (conj within (:name fx "Group")))
                          (seq within) [{:effect fx :owner-id (:id node) :item-path owner-path :effect-path path :within within}])))
                    (range) fxs))]
    (concat (in-groups (:effects node) [] within)
            (when (chains/group? node)
              (mapcat (fn [i child]
                        (nested-effects child (conj owner-path :items i)
                                        (conj within (or (:name child) (presets/item-name child) "Group"))))
                      (range) (:items node))))))

(defn device-cards
  "A selection-target's cards, {:effect :owner-id :item-path :effect-path}: its
   own effects first, then those in effect groups and a group clip's
   children, each with :within, the names of what holds it."
  [{:keys [kind entity path]}]
  (let [own (map-indexed (fn [i fx] {:effect fx :owner-id (:id entity) :item-path path :effect-path [i]}) (:effects entity))
        nested (nested-effects (cond-> entity (= :track kind) (dissoc :items)) path [])]
    (into (vec own) nested)))

(defn- card-op
  [{:keys [show-id target owner-id shared-with]} op]
  {:event/type :timeline/apply-op :show-id show-id
   :op (merge op (case (:kind target)
                   :clip {:clip-ids #{(:id (:entity target))}}
                   :clips {:clip-ids (into #{owner-id} (map :owner-id) shared-with)}
                   :track {:track-id (:id (:entity target))}))})

(defn- copies-op
  [{:keys [effect shared-with] :as card} op]
  (card-op card (assoc op :effect-instance-ids (into #{(:id effect)} (map :effect-instance-id) shared-with))))

(defn- fold-event
  [show-id effects fold?]
  {:event/type :timeline/fold-cards :show-id show-id :effect-ids (mapv :id effects) :fold? fold?})

(defn- on-button?
  [^MouseEvent e]
  (boolean (some (fn [^Node child]
                   (and (instance? ButtonBase child) (.contains (.getBoundsInParent child) (.getX e) (.getY e))))
                 (.getChildrenUnmodifiable ^Parent (.getSource e)))))

(defn- on-double-click
  [event]
  (fn [^MouseEvent e]
    (when (and (= MouseButton/PRIMARY (.getButton e)) (= 2 (.getClickCount e)) (.isStillSincePress e) (not (on-button? e)))
      (events/dispatch! event))))

(defn- fold-button
  [{:keys [show-id idx effect folded?]}]
  {:fx/type :button
   :id (str "timeline-device-fold-" idx)
   :style-class ["button" "tl-chevron"]
   :focus-traversable false
   :min-width :use-pref-size
   :graphic {:fx/type fa/icon :name (if folded? :chevron-right :chevron-down) :size 9}
   :tooltip {:fx/type :tooltip :text (if folded? "Unfold (or double-click the strip)" "Fold (or double-click here)")}
   :on-action (fold-event show-id [effect] (not folded?))})

(defn- enabled-box
  [{:keys [idx effect switch-mixed?] :as card}]
  (let [enabled? (:enabled? effect true)]
    {:fx/type :check-box
     :id (str "timeline-device-enabled-" idx)
     :focus-traversable false
     :selected (boolean enabled?)
     :indeterminate (boolean switch-mixed?)
     :tooltip {:fx/type :tooltip :text (if enabled? "Turn off" "Turn on")}
     :on-selected-changed (assoc (copies-op card {:op :set-effect-enabled}) :event/type :timeline/set-effect-enabled)}))

(defn- card-name
  [{:keys [effect within]} effect-def]
  (cond
    (chains/group? effect) (str "Group (" (count (:items effect)) ")")
    effect-def (str/join " · " (conj (vec within) (:name effect-def)))
    :else (str (some-> (:effect-id effect) name))))

(defn- effect-def-of
  [context effect]
  (when-not (chains/group? effect) (fx/sub-ctx context subs/effect-descriptor (:effect-id effect))))

(defn- card-class
  [effect]
  (cond-> ["tl-device"] (not (:enabled? effect true)) (conj "tl-device-off")))

(def ^:private differs-text
  "Set differently, or automated. Select one clip to edit it.")

(defn- mover-marks
  [{:keys [effect shared-with editable?]}]
  (let [{:keys [curves overridden keyframes? modulators]} (waves/movers effect)
        counted (fn [n one many] (if (= 1 n) one (str n " " many)))]
    (if (and shared-with (not editable?))
      [["≠" differs-text]]
      (cond-> []
        (pos? curves) (conj [(str "● " curves) (counted curves "1 parameter plays a curve" "parameters play curves")])
        (pos? overridden) (conj ["○" (counted overridden "1 curve is overridden by hand" "curves are overridden by hand")])
        keyframes? (conj ["◆" "Plays keyframes"])
        (pos? modulators) (conj ["∿" (counted modulators "1 parameter is moved by a modulator" "parameters are moved by modulators")])))))

(defn- folded-card
  [{:keys [fx/context show-id idx effect] :as card}]
  (let [text (card-name card (effect-def-of context effect))]
    {:fx/type :v-box
     :style-class (conj (card-class effect) "tl-device-folded")
     :user-data (:id effect)
     :on-mouse-clicked (on-double-click (fold-event show-id [effect] false))
     :children
     (-> [{:fx/type fold-button :show-id show-id :idx idx :effect effect :folded? true}
          (enabled-box card)]
         (into (map (fn [[mark tip]]
                      {:fx/type :label
                       :style-class ["tl-lane-kind" "tl-lane-kind-clip"]
                       :min-width :use-pref-size
                       :min-height :use-pref-size
                       :text mark
                       :tooltip {:fx/type :tooltip :text tip}}))
               (mover-marks card))
         (conj {:fx/type :group
                :children [{:fx/type :label
                            :id (str "timeline-device-name-" idx)
                            :style-class "tl-device-name"
                            :rotate 90
                            :text text
                            :tooltip {:fx/type :tooltip :text text}}]}))}))

(defn- effect-card
  [{:keys [fx/context show-id target idx n effect owner-id item-path effect-path within shared-with editable?] :as card}]
  (let [group? (chains/group? effect)
        effect-def (effect-def-of context effect)
        track? (= :track (:kind target))
        domain (if track? :timeline-tracks :timeline-items)
        ui-key (if track? :tracks :items)
        effect-ui (fx/sub-val context get-in [:ui :dialogs :timeline-cue-editor :effect-ui ui-key])
        {:keys [values beat write?]} (when-not group? (fx/sub-ctx context timeline-subs/marker-edit show-id (:id effect)))
        posed? (and (= :clip (:kind target)) (poses/posed? effect))
        alone? (nil? shared-with)
        move (fn [to] (card-op card {:op :move-effect :effect-instance-id (:id effect) :to to}))]
    {:fx/type :v-box
     :style-class (card-class effect)
     :user-data (:id effect)
     :children
     [{:fx/type :h-box
       :style-class "tl-device-header"
       :alignment :center-left
       :spacing 4
       :on-mouse-clicked (on-double-click (fold-event show-id [effect] true))
       :children (filterv some?
                   [{:fx/type fold-button :show-id show-id :idx idx :effect effect :folded? false}
                    (enabled-box card)
                    {:fx/type :label
                     :id (str "timeline-device-name-" idx)
                     :style-class "tl-device-name"
                     :max-width Double/MAX_VALUE
                     :h-box/hgrow :always
                     :text (card-name card effect-def)}
                    (when (and effect-def alone?)
                      (if posed?
                        {:fx/type pose-button :show-id show-id :clip-id (:id (:entity target)) :idx idx :effect effect :beat beat}
                        {:fx/type write-button :show-id show-id :idx idx :effect effect :effect-def effect-def
                         :beat beat :write? write?}))
                    (when (and effect-def alone?)
                      {:fx/type automation-menu :show-id show-id :target target :idx idx :effect effect :owner-id owner-id})
                    (when (and alone? (not within))
                      (card-button {:id (str "timeline-device-left-" idx) :icon :chevron-left :tooltip "Move left" :disable (zero? idx)
                                    :on-action (move (dec idx))}))
                    (when (and alone? (not within))
                      (card-button {:id (str "timeline-device-right-" idx) :icon :chevron-right :tooltip "Move right" :disable (= idx (dec n))
                                    :on-action (move (inc idx))}))
                    (when-not within
                      (card-button {:id (str "timeline-device-remove-" idx) :icon :xmark :tooltip "Remove"
                                    :on-action (copies-op card {:op :remove-effect})}))])}
      (cond
        (not (or alone? editable?))
        {:fx/type :label
         :id (str "timeline-device-differs-" idx)
         :style-class "field-label"
         :wrap-text true
         :text differs-text}

        effect-def
        {:fx/type param-editor/effect-parameter-editor
         :v-box/vgrow :always
         :domain domain
         :entity-key (shows/play-key show-id)
         :item-path item-path
         :owner-id owner-id
         :shared-with shared-with
         :effect-path effect-path
         :effect (cond-> effect (seq values) (update :params merge values))
         :effect-def effect-def
         :effect-ui effect-ui
         :lane-elsewhere? posed?}

        :else
        {:fx/type :label
         :style-class "field-label"
         :wrap-text true
         :text (if group?
                 "An effect group from a cue. Its effects have their own cards, after this row's."
                 "Unknown effect")})]}))

(defn- fold-all-button
  [show-id shown folded-cards]
  (let [fold? (not (every? #(contains? folded-cards (:id %)) shown))]
    {:fx/type :button
     :id "timeline-device-fold-all"
     :style-class ["button" "quiet" "compact"]
     :focus-traversable false
     :min-width :use-pref-size
     :text (if fold? "Fold all" "Unfold all")
     :tooltip {:fx/type :tooltip :text (if fold? "Fold every card here to a strip" "Unfold every card here")}
     :on-action (fold-event show-id shown fold?)}))

(def ^:private drop-before (PseudoClass/getPseudoClass "drop-before"))
(def ^:private drop-after (PseudoClass/getPseudoClass "drop-after"))
(def ^:private drop-target-class (PseudoClass/getPseudoClass "drop-target"))

(defn- cards-of [^Parent chain]
  (some-> ^Parent (.lookup chain "#timeline-device-cards") .getChildrenUnmodifiable vec))

(defn- chain-drop
  [^DragEvent e target show-id cue n]
  (when-let [payload (dd/read-payload e :bank-item drop/valid-payload?)]
    (let [chain ^Parent (.getSource e)
          box (.lookup chain "#timeline-device-cards")
          cards (into [] (take n) (cards-of chain))
          index (cond
                  (= :clips (:kind target)) (count cards)
                  (nil? box) 0
                  :else (let [p (.sceneToLocal ^Node box (.getSceneX e) (.getSceneY e))]
                          (drop/chain-insert-index
                           (mapv (fn [^Node c] (let [b (.getBoundsInParent c)] [(.getMinX b) (.getWidth b)])) cards)
                           (.getX p))))]
      (when-let [t (drop/drop-target payload {:type :chain :target target :index index} {:show-id show-id :cue cue})]
        (assoc t :index index :cards cards)))))

(defn- show-insertion!
  [^Parent chain {:keys [index cards] :as at}]
  (let [n (count cards)]
    (doseq [[i ^Node c] (map-indexed vector (cards-of chain))]
      (.pseudoClassStateChanged c drop-before (boolean (and at (or (< index n) (zero? n)) (= i index))))
      (.pseudoClassStateChanged c drop-after (boolean (and at (>= index n) (= i (dec n))))))
    (when-let [hint (.lookup chain "#timeline-device-hint")]
      (.pseudoClassStateChanged hint drop-target-class (boolean (and at (zero? n)))))))

(defn- scroll-to-card!
  [^ScrollPane pane effect-id]
  (when-let [root (some-> (.getScene pane) .getRoot)]
    (.applyCss root)
    (.layout root)
    (let [content ^Parent (.getContent pane)]
      (when-let [^Node card (u/seek (fn [^Node card] (= effect-id (.getUserData card))) (.getChildrenUnmodifiable content))]
        (let [spare (- (.getWidth (.getLayoutBounds content)) (.getWidth (.getViewportBounds pane)))]
          (when (pos? spare)
            (.setHvalue pane (Math/clamp (/ (.getMinX (.getBoundsInParent card)) spare) 0.0 1.0))))))))

(defn- reveal!
  [^ScrollPane pane {:keys [effect-id]}]
  (when effect-id
    (Platform/runLater #(scroll-to-card! pane effect-id))))

(def ^:private ext-revealed
  (fx/make-ext-with-props {:reveal (prop/make (mutator/setter reveal!) lifecycle/scalar :default nil)}))

(defn device-chain
  "The device chain of :target (inspector/selection-target). Each card's Add automation menu
   opens a clip effect's envelope or shows a track or folder effect's lane, or re-enables
   an overridden one. An effect in a group clip or an effect group has a card too."
  [{:keys [fx/context show-id target]}]
  (let [kind (:kind target)
        {:keys [folded-cards revealed]} (fx/sub-ctx context timeline-subs/timeline-ui show-id)
        cue (fx/sub-ctx context subs/show-cue show-id)
        cards (case kind
                (:clip :track) (device-cards target)
                :clips (shared-effects/shared-effects cue (:ids target))
                nil)
        n (if (= :clips kind) (count cards) (count (:effects (:entity target))))
        title (when (#{:clip :track :clips} kind) (inspector/target-name target))
        hint (fn [text] {:fx/type :label
                         :id "timeline-device-hint"
                         :style-class "hint"
                         :wrap-text true
                         :text text})]
    {:fx/type :v-box
     :id "timeline-device-chain"
     :style-class "tl-device-chain"
     :on-drag-over (fn [^DragEvent e]
                     (when (dd/has-payload? (.getDragboard e) :bank-item)
                       (let [at (chain-drop e target show-id cue n)]
                         (when at (.acceptTransferModes e (into-array TransferMode [TransferMode/COPY])))
                         (show-insertion! (.getSource e) at)
                         (.consume e))))
     :on-drag-exited (fn [^DragEvent e] (show-insertion! (.getSource e) nil))
     :on-drag-dropped (fn [^DragEvent e]
                        (when (dd/has-payload? (.getDragboard e) :bank-item)
                          (let [at (chain-drop e target show-id cue n)]
                            (show-insertion! (.getSource e) nil)
                            (when at (events/dispatch! (:event at)))
                            (.setDropCompleted e (some? at))
                            (.consume e))))
     :children
     [{:fx/type :h-box
       :alignment :center-left
       :children (cond-> [{:fx/type :label
                           :id "timeline-device-title"
                           :style-class "section-title"
                           :max-width Double/MAX_VALUE
                           :h-box/hgrow :always
                           :text (if title (str "EFFECTS · " title) "EFFECTS")}]
                   (next cards) (conj (fold-all-button show-id (mapv :effect cards) folded-cards)))}
      (cond
        (or (nil? title) (and (= :clips kind) (empty? (region/clips-to-edit cue nil (:ids target) nil takes/takes-effects?))))
        (hint "Select a clip, a track or a folder to see its effects.")

        (and (= :clips kind) (empty? cards))
        (hint (str "No effect is on all " title ". Double-click or drag an effect from the browser on the left to add one to each."))

        (empty? cards)
        (hint (str "No effects on " (inspector/target-name target)
                   ". Double-click or drag an effect from the browser on the left to add one."
                   (when (= :track kind) " Track and folder effects apply to every clip on them.")))

        :else
        {:fx/type ext-revealed
         :v-box/vgrow :always
         :props {:reveal revealed}
         :desc
         {:fx/type :scroll-pane
         :id "timeline-device-scroll"
         :fit-to-height true
         :vbar-policy :never
         :style-class ["scroll-pane" "scroll-pane-base"]
         :content {:fx/type :h-box
                   :id "timeline-device-cards"
                   :spacing 6
                   :children (u/mapv-indexed
                                   (fn [i {:keys [effect] :as card}]
                                     (assoc card
                                            :fx/type (if (contains? folded-cards (:id effect)) folded-card effect-card)
                                            :fx/key (:id effect i)
                                            :show-id show-id :target target
                                            :idx i :n n))
                                   cards)}}})]}))
