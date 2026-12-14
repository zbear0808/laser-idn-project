(ns laser-show.views.components.vibe-pads
  "The Perform tab's five pads: each its role, what it plays now and its controls, lit
   while its role is held, with its tap reactions and a pulse bar from the show clock's
   newest tick. A press or touch presses the role, its release lets go (:vibe/pointer);
   right-click learns or clears. A pad never takes the keyboard focus, so Space or Enter
   can't press it again."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.subs :as subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.text :as text])
  (:import [javafx.scene Node]))

(def ^:private roles
  [:hit :accent :flash :vibe :blackout])

(def ^:private pulse-beats
  0.5)

(defn redraw-pulse!
  "A pulse bar, whose user data is the source it follows, from the newest
   tick's presses (show-time snapshot :pulses): full at a press, gone
   pulse-beats later; dark before the first press."
  [^Node node snapshot source]
  (let [beats (get-in snapshot [:pulses source :beats])]
    (.setOpacity node (if beats (max 0.0 (- 1.0 (/ (double beats) pulse-beats))) 0.0))))

(defn now-text
  "What a pad says it plays now: the watchdog's or role's problem, then VIBE's next vibe
   or BLACKOUT's ON (and how to bring the light back), then its playing cue's label."
  [{:keys [role playing problem next on? effects-only?]} cue-label]
  (cond
    (= :stuck-key problem) "Stuck key released"
    effects-only? "Effects only"
    problem "Nothing to play"
    (= :vibe role) (if next (str "→ " next) "–")
    (= :blackout role) (if on? "ON · hold 1 s" "")
    playing (cue-chains/label cue-label)
    :else "–"))

(defn- badge-text [{:keys [role learning? locked?]}]
  (cond
    learning? "LEARN"
    (and (= :vibe role) locked?) "LOCKED"))

(defn pad
  "One pad (:role), whose children never change or take the mouse, so a press and
   release reach the pad; AUDIENCE while a press may reach the crowd."
  [{:keys [fx/context role]}]
  (let [{:keys [label bindings held? learning? dim? on? reactions] :as data} (fx/sub-ctx context vibe-subs/vibe-pad role)
        audience? (fx/sub-ctx context vibe-subs/vibe-pad-audience? role)
        id (str "vibe-pad-" (name role))
        pointer {:event/type :vibe/pointer :role role}
        badge (badge-text data)]
    {:fx/type :label
     :id id
     :focus-traversable false
     :pick-on-bounds true
     :min-width 120
     :pref-width 120
     :min-height 140
     :max-width Double/MAX_VALUE
     :max-height 300
     :alignment :center
     :content-display :graphic-only
     :style-class (cond-> ["vibe-pad"]
                    held? (conj "vibe-pad-held")
                    on? (conj "vibe-pad-on")
                    learning? (conj "vibe-pad-learning")
                    dim? (conj "vibe-pad-dim"))
     :on-mouse-pressed pointer
     :on-mouse-released pointer
     :on-touch-pressed pointer
     :on-touch-released pointer
     :context-menu {:fx/type :context-menu
                    :items (trigger-bank/learn-menu-items
                            context
                            {:id-prefix id
                             :noun "Control"
                             :target {:type :vibe :role role}
                             :bindings bindings
                             :clear {:event/type :vibe/clear-control :role role}})}
     :graphic {:fx/type :v-box
               :alignment :center
               :spacing 6
               :mouse-transparent true
               :children [(text/optional-label badge {:id (str id "-badge")
                                                      :style-class "vibe-pad-badge"})
                          {:fx/type :label
                           :id (str id "-audience")
                           :text "AUDIENCE"
                           :visible audience?
                           :managed audience?
                           :style-class "vibe-pad-audience"}
                          {:fx/type :label
                           :text label
                           :style-class "vibe-pad-role"}
                          {:fx/type :label
                           :id (str id "-now")
                           :text (now-text data (when-let [[col row] (:playing data)]
                                                  (fx/sub-ctx context subs/cue-label-data col row)))
                           :style-class "vibe-pad-now"}
                          {:fx/type :label
                           :id (str id "-reactions")
                           :text (str/join " · " reactions)
                           :visible (boolean (seq reactions))
                           :managed (boolean (seq reactions))
                           :wrap-text true
                           :style-class "vibe-pad-reactions"}
                          {:fx/type :label
                           :id (str id "-keys")
                           :text (if (seq bindings)
                                   (str/join " · " (map trigger-bank/binding-label bindings))
                                   "Right-click to learn a control")
                           :wrap-text true
                           :style-class "vibe-pad-keys"}
                          {:fx/type clock-view/ext-clock-redraw
                           :redraw! #'redraw-pulse!
                           :desc {:fx/type :region
                                  :id (str id "-pulse")
                                  :user-data role
                                  :opacity 0.0
                                  :min-width 90
                                  :pref-width 90
                                  :min-height 8
                                  :pref-height 8
                                  :max-height 8
                                  :style-class "vibe-pad-pulse"}}]}}))

(defn pad-row
  "The five pads, side by side, sharing the width."
  [_]
  {:fx/type :h-box
   :id "vibe-pad-row"
   :spacing 12
   :children (mapv (fn [role] {:fx/type pad :role role :h-box/hgrow :always}) roles)})
