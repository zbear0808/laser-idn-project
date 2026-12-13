(ns laser-show.views.components.visual-editors.timeline.device-chain
  "The effects of the selected clip, track or folder as a row of cards, like
   Ableton's device view: each card has an on/off switch, move left/right,
   remove, and the effect's parameters (the shared effect-parameter-editor).
   Effects are added from the browser on the right: a click appends, a drag
   inserts where it's dropped (between cards; the insertion line is the
   drop-before / drop-after pseudo-class on a card)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.visual-editors.timeline.drop :as drop]
            [laser-show.views.components.visual-editors.timeline.inspector :as inspector])
  (:import [javafx.css PseudoClass]
           [javafx.scene Node Parent]
           [javafx.scene.input DragEvent TransferMode]))

(defn- op-event [show-id target op]
  {:event/type :timeline/apply-op :show-id show-id
   :op (merge op (if (= :clip (:kind target))
                   {:clip-id (:id (:entity target))}
                   {:track-id (:id (:entity target))}))})

(defn- card-button [{:keys [id icon tooltip disable on-action]}]
  (cond-> {:fx/type :button
           :style-class ["button" "tl-icon-button"]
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

(defn- automate-menu
  [{:keys [fx/context show-id target idx effect effect-def]}]
  (let [params (effects/automatable-params effect-def)
        automated (fx/sub-ctx context subs/automated-params show-id)
        overridden (fx/sub-ctx context subs/overridden-params show-id)
        hidden? (and (= :clip (:kind target))
                     (not (fx/sub-ctx context subs/clip-row-shown? show-id (:id (:entity target)))))]
    {:fx/type :menu-button
     :id (str "timeline-device-automate-" idx)
     :text "Automate"
     :style-class ["menu-button" "tl-device-automate"]
     :focus-traversable false
     :disable (empty? params)
     :tooltip {:fx/type :tooltip :text (if hidden?
                                         "Expand the folder to edit its automation"
                                         "Draw a curve for one of this effect's parameters")}
     :items (mapv (fn [{:keys [key label]}]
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
                                    (automate-event show-id target effect key))}))
                  params)}))

(defn- effect-card
  [{:keys [fx/context show-id target idx n effect]}]
  (let [group? (chains/group? effect)
        effect-def (when-not group? (fx/sub-ctx context subs/effect-descriptor (:effect-id effect)))
        enabled? (:enabled? effect true)
        domain (if (= :clip (:kind target)) :timeline-items :timeline-tracks)
        ui-key (if (= :clip (:kind target)) :items :tracks)
        dialog-data (fx/sub-val context get-in [:ui :dialogs :timeline-cue-editor :effect-ui ui-key])
        ev #(op-event show-id target (assoc % :effect-instance-id (:id effect)))]
    {:fx/type :v-box
     :style-class (cond-> ["tl-device"] (not enabled?) (conj "tl-device-off"))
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
                             effect-def (:name effect-def)
                             :else (str (some-> (:effect-id effect) name)))}
                    (when effect-def
                      {:fx/type automate-menu :show-id show-id :target target :idx idx
                       :effect effect :effect-def effect-def})
                    (card-button {:icon :chevron-left :tooltip "Move left" :disable (zero? idx)
                                  :on-action (ev {:op :move-effect :to (dec idx)})})
                    (card-button {:icon :chevron-right :tooltip "Move right" :disable (= idx (dec n))
                                  :on-action (ev {:op :move-effect :to (inc idx)})})
                    (card-button {:id (str "timeline-device-remove-" idx) :icon :xmark :tooltip "Remove"
                                  :on-action (ev {:op :remove-effect})})])}
      (if effect-def
        {:fx/type param-editor/effect-parameter-editor
         :v-box/vgrow :always
         :domain domain
         :entity-key (shows/play-key show-id)
         :item-path (:path target)
         :owner-id (:id (:entity target))
         :effect-path [idx]
         :effect effect
         :effect-def effect-def
         :dialog-data dialog-data}
        {:fx/type :label
         :style-class "tl-field-label"
         :wrap-text true
         :text (if group?
                 "An effect group from a converted cue. Edit it in the Cue Chain Editor."
                 "Unknown effect")})]}))

(def ^:private drop-before (PseudoClass/getPseudoClass "drop-before"))
(def ^:private drop-after (PseudoClass/getPseudoClass "drop-after"))
(def ^:private drop-target-class (PseudoClass/getPseudoClass "drop-target"))

(defn- cards-of [^Parent chain]
  (some-> ^Parent (.lookup chain "#timeline-device-cards") .getChildrenUnmodifiable vec))

(defn- chain-drop
  [^DragEvent e target show-id]
  (when-let [payload (dd/read-payload e :bank-item drop/valid-payload?)]
    (let [chain ^Parent (.getSource e)
          box (.lookup chain "#timeline-device-cards")
          cards (or (cards-of chain) [])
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
      (.pseudoClassStateChanged c drop-before (boolean (and at (< index n) (= i index))))
      (.pseudoClassStateChanged c drop-after (boolean (and at (>= index n) (= i (dec n))))))
    (when-let [hint (.lookup chain "#timeline-device-hint")]
      (.pseudoClassStateChanged hint drop-target-class (boolean (and at (zero? n)))))))

(defn device-chain
  "Props: :show-id :target (inspector/selection-target). A selected :param
   curve shows its :owner's effects, the track or folder it drives. Each
   card's Automate menu (#timeline-device-automate-<idx>, an item
   #timeline-device-automate-<idx>-<key> a parameter, ● one that is
   automated) opens a clip effect's envelope (:timeline/edit-envelope),
   unless the clip's row is hidden, or a track or folder effect's curve
   (:timeline/automate-track-param); on a parameter overridden by hand it
   reads \"Re-enable <label>\" and turns its automation back on."
  [{:keys [show-id target]}]
  (let [target (or (:owner target) target)
        {:keys [kind entity]} target
        fx-list (vec (:effects entity))
        hint (fn [text] {:fx/type :label
                         :id "timeline-device-hint"
                         :style-class "tl-hint"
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
       :style-class "tl-inspector-title"
       :text (if (#{:clip :track} kind)
               (str "EFFECTS · " (inspector/target-name target))
               "EFFECTS")}
      (cond
        (not (#{:clip :track} kind))
        (hint (if (= :clips kind)
                "Select one clip, a track or a folder to see its effects."
                "Select a clip, a track or a folder to see its effects."))

        (empty? fx-list)
        (hint (str "No effects on " (inspector/target-name target)
                   ". Click or drag an effect from the browser on the right to add one."
                   (when (= :track kind) " Track and folder effects apply to every clip on them.")))

        :else
        {:fx/type :scroll-pane
         :v-box/vgrow :always
         :fit-to-height true
         :vbar-policy :never
         :style "-fx-background: #121212; -fx-background-color: #121212;"
         :content {:fx/type :h-box
                   :id "timeline-device-cards"
                   :spacing 6
                   :children (u/mapv-indexed
                                   (fn [i fx]
                                     {:fx/type effect-card
                                      :fx/key (:id fx i)
                                      :show-id show-id :target target
                                      :idx i :n (count fx-list) :effect fx})
                                   fx-list)}})]}))
