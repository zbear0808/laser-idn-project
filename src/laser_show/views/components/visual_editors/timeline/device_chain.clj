(ns laser-show.views.components.visual-editors.timeline.device-chain
  "The selected clip's, track's or folder's effects as a row of cards (Ableton's device
   view): on/off, move, remove and the effect-parameter-editor, then the effects in its
   groups and a group clip's children, on/off and edited in place. The browser adds an
   effect, a click appending, a drag inserting where dropped."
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
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector]
            [laser-show.views.components.visual-editors.timeline.toolbar :as toolbar])
  (:import [javafx.application Platform]
           [javafx.css PseudoClass]
           [javafx.scene Node Parent]
           [javafx.scene.control ScrollPane]
           [javafx.scene.input DragEvent TransferMode]))

(defn- op-event [show-id target op]
  {:event/type :timeline/apply-op :show-id show-id
   :op (merge op (if (= :clip (:kind target))
                   {:clip-id (:id (:entity target))}
                   {:track-id (:id (:entity target))}))})

(defn- card-button [{:keys [id icon tooltip disable on-action]}]
  (cond-> {:fx/type :button
           :style-class ["button" "quiet"]
           :focus-traversable false
           :graphic {:fx/type fa/icon :name icon :size 10}
           :tooltip {:fx/type :tooltip :text tooltip}
           :disable (boolean disable)
           :on-action on-action}
    id (assoc :id id)))

(defn- automate-event
  [show-id target effect k]
  (if (= :clip (:kind target))
    {:event/type :timeline/edit-envelope :show-id show-id :clip-id (:id (:entity target))
     :effect-instance-id (:id effect) :param-key k}
    {:event/type :timeline/automate-track-param :show-id show-id :track-id (:id (:entity target))
     :effect-instance-id (:id effect) :param-key k}))

(defn- pose-items
  [show-id clip-id idx effect style]
  (let [item (fn [id text event] {:fx/type :menu-item :id (str "timeline-device-" id "-" idx) :text text
                                  :on-action (merge {:show-id show-id :clip-id clip-id :effect-instance-id (:id effect)} event)})
        posed? (poses/posed? effect)]
    (cond
      posed? [(item "split-poses" "Split into Curves" {:event/type :timeline/split-poses}) {:fx/type :separator-menu-item}]
      (or (seq (:automation effect)) (get-in effect [:keyframe-modulator :enabled?])) []
      (= :poses style) [(item "use-curves" "Use Curves" {:event/type :timeline/set-lane-style :lanes :curves}) {:fx/type :separator-menu-item}]
      :else [(item "use-poses" "Use Poses" {:event/type :timeline/set-lane-style :lanes :poses}) {:fx/type :separator-menu-item}])))

(defn- automate-menu
  [{:keys [fx/context show-id target idx effect effect-def lanes]}]
  (let [params (effects/automatable-params effect-def)
        automated (fx/sub-ctx context timeline-subs/automated-params show-id)
        overridden (fx/sub-ctx context timeline-subs/overridden-params show-id)
        hidden? (and (= :clip (:kind target))
                     (not (fx/sub-ctx context timeline-subs/clip-row-shown? show-id (:id (:entity target)))))]
    {:fx/type :menu-button
     :id (str "timeline-device-automate-" idx)
     :text "Automate"
     :style-class ["menu-button" "tl-device-automate"]
     :focus-traversable false
     :disable (empty? params)
     :tooltip {:fx/type :tooltip :text (if hidden?
                                         "Expand the folder to edit its automation"
                                         (if (= :clip (:kind target)) "Pose this effect, or draw a curve for one of its parameters" "Draw a curve for one of this effect's parameters"))}
     :items (into (if (= :clip (:kind target)) (pose-items show-id (:id (:entity target)) idx effect lanes) [])
                  (map (fn [{:keys [key label]}]
                           (let [off? (contains? overridden [(:id effect) key])]
                          {:fx/type :menu-item
                           :id (str "timeline-device-automate-" idx "-" (name key))
                           :text (cond
                                   off? (str "Re-enable " label)
                                   (contains? automated [(:id effect) key]) (str "● " label)
                                   :else label)
                           :disable (and hidden? (not off?))
                           :on-action (if off?
                                        {:event/type :timeline/apply-op :show-id show-id
                                         :op {:op :re-enable-automation :effect-instance-id (:id effect) :param-key key}}
                                        (automate-event show-id target effect key))})))
                       params)}))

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

(defn- effect-card
  [{:keys [fx/context show-id target idx n effect owner-id item-path effect-path within]}]
  (let [group? (chains/group? effect)
        effect-def (when-not group? (fx/sub-ctx context subs/effect-descriptor (:effect-id effect)))
        enabled? (:enabled? effect true)
        domain (if (= :clip (:kind target)) :timeline-items :timeline-tracks)
        ui-key (if (= :clip (:kind target)) :items :tracks)
        effect-ui (fx/sub-val context get-in [:ui :dialogs :timeline-cue-editor :effect-ui ui-key])
        {:keys [values beat write?]} (when-not group? (fx/sub-ctx context timeline-subs/marker-edit show-id (:id effect)))
        style (when (and effect-def (= :clip (:kind target)))
                (poses/style effect (get-in (fx/sub-ctx context timeline-subs/timeline-ui show-id) [:lane-styles (:id effect)])))
        ev #(op-event show-id target (assoc % :effect-instance-id (:id effect)))]
    {:fx/type :v-box
     :style-class (cond-> ["tl-device"] (not enabled?) (conj "tl-device-off"))
     :user-data (:id effect)
     :children
     [{:fx/type :h-box
       :style-class "tl-device-header"
       :alignment :center-left
       :spacing 4
       :children (filterv some?
                   [{:fx/type :check-box
                     :id (str "timeline-device-enabled-" idx)
                     :focus-traversable false
                     :selected (boolean enabled?)
                     :tooltip {:fx/type :tooltip :text (if enabled? "Turn off" "Turn on")}
                     :on-selected-changed (assoc (ev {:op :set-effect-enabled}) :event/type :timeline/set-effect-enabled)}
                    {:fx/type :label
                     :id (str "timeline-device-name-" idx)
                     :style-class "tl-device-name"
                     :max-width Double/MAX_VALUE
                     :h-box/hgrow :always
                     :text (cond
                             group? (str "Group (" (count (:items effect)) ")")
                             effect-def (str/join " · " (conj (vec within) (:name effect-def)))
                             :else (str (some-> (:effect-id effect) name)))}
                    (when effect-def
                      (if (= :poses style)
                        {:fx/type pose-button :show-id show-id :clip-id (:id (:entity target)) :idx idx :effect effect :beat beat}
                        {:fx/type write-button :show-id show-id :idx idx :effect effect :effect-def effect-def
                         :beat beat :write? write?}))
                    (when effect-def
                      {:fx/type automate-menu :show-id show-id :target target :idx idx
                       :effect effect :effect-def effect-def :lanes style})
                    (when-not within
                      (card-button {:icon :chevron-left :tooltip "Move left" :disable (zero? idx)
                                    :on-action (ev {:op :move-effect :to (dec idx)})}))
                    (when-not within
                      (card-button {:icon :chevron-right :tooltip "Move right" :disable (= idx (dec n))
                                    :on-action (ev {:op :move-effect :to (inc idx)})}))
                    (when-not within
                      (card-button {:id (str "timeline-device-remove-" idx) :icon :xmark :tooltip "Remove"
                                    :on-action (ev {:op :remove-effect})}))])}
      (if effect-def
        {:fx/type param-editor/effect-parameter-editor
         :v-box/vgrow :always
         :domain domain
         :entity-key (shows/play-key show-id)
         :item-path item-path
         :owner-id owner-id
         :effect-path effect-path
         :effect (cond-> effect (seq values) (update :params merge values))
         :effect-def effect-def
         :effect-ui effect-ui
         :lane-elsewhere? (and (= :poses style) (poses/posed? effect))}
        {:fx/type :label
         :style-class "field-label"
         :wrap-text true
         :text (if group?
                 "An effect group from a cue. Its effects have their own cards, after this row's."
                 "Unknown effect")})]}))

(def ^:private drop-before (PseudoClass/getPseudoClass "drop-before"))
(def ^:private drop-after (PseudoClass/getPseudoClass "drop-after"))
(def ^:private drop-target-class (PseudoClass/getPseudoClass "drop-target"))

(defn- cards-of [^Parent chain]
  (some-> ^Parent (.lookup chain "#timeline-device-cards") .getChildrenUnmodifiable vec))

(defn- own-count [target]
  (count (:effects (:entity target))))

(defn- chain-drop
  [^DragEvent e target show-id]
  (when-let [payload (dd/read-payload e :bank-item drop/valid-payload?)]
    (let [chain ^Parent (.getSource e)
          box (.lookup chain "#timeline-device-cards")
          cards (into [] (take (own-count target)) (cards-of chain))
          index (if box
                  (let [p (.sceneToLocal ^Node box (.getSceneX e) (.getSceneY e))]
                    (drop/chain-insert-index
                     (mapv (fn [^Node c] (let [b (.getBoundsInParent c)] [(.getMinX b) (.getWidth b)])) cards)
                     (.getX p)))
                  0)]
      (when-let [t (drop/drop-target payload {:type :chain :target target :index index} {:show-id show-id})]
        (assoc t :index index :cards cards)))))

(defn- show-insertion!
  [^Parent chain {:keys [index cards] :as at}]
  (let [n (count cards)]
    (doseq [[i ^Node c] (map-indexed vector (or (cards-of chain) []))]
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
  "The device chain of :target (inspector/selection-target). Each card's Automate menu
   opens a clip effect's envelope or shows a track or folder effect's lane, or re-enables
   an overridden one. An effect in a group clip or an effect group has a card too."
  [{:keys [fx/context show-id target]}]
  (let [kind (:kind target)
        cards (when (#{:clip :track} kind) (device-cards target))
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
                       (let [at (chain-drop e target show-id)]
                         (when at (.acceptTransferModes e (into-array TransferMode [TransferMode/COPY])))
                         (show-insertion! (.getSource e) at)
                         (.consume e))))
     :on-drag-exited (fn [^DragEvent e] (show-insertion! (.getSource e) nil))
     :on-drag-dropped (fn [^DragEvent e]
                        (when (dd/has-payload? (.getDragboard e) :bank-item)
                          (let [at (chain-drop e target show-id)]
                            (show-insertion! (.getSource e) nil)
                            (when at (events/dispatch! (:event at)))
                            (.setDropCompleted e (some? at))
                            (.consume e))))
     :children
     [{:fx/type :label
       :style-class "section-title"
       :text (if (#{:clip :track} kind)
               (str "EFFECTS · " (inspector/target-name target))
               "EFFECTS")}
      (cond
        (not (#{:clip :track} kind))
        (hint (if (= :clips kind)
                "Select one clip, a track or a folder to see its effects."
                "Select a clip, a track or a folder to see its effects."))

        (empty? cards)
        (hint (str "No effects on " (inspector/target-name target)
                   ". Double-click or drag an effect from the browser on the left to add one."
                   (when (= :track kind) " Track and folder effects apply to every clip on them.")))

        :else
        {:fx/type ext-revealed
         :v-box/vgrow :always
         :props {:reveal (:revealed (fx/sub-ctx context timeline-subs/timeline-ui show-id))}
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
                                            :fx/type effect-card
                                            :fx/key (:id effect i)
                                            :show-id show-id :target target
                                            :idx i :n (own-count target)))
                                   cards)}}})]}))
