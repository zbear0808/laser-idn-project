(ns laser-show.input.keyboard
  "Keyboard trigger identity, display and ownership policy."
  (:require [clojure.string :as str])
  (:import [java.util Locale]))

(defn key-id
  "The persisted id for a KeyCode enum name (BACK_SPACE becomes :back_space)."
  [^String key-code-name]
  (keyword (.toLowerCase key-code-name Locale/ROOT)))

(defn label
  "The key's display name. Top-row and numpad digits stay distinguishable."
  [key-id]
  (when key-id
    (let [k (name key-id)]
      (cond
        (= :back_space key-id) "Backspace"
        (re-matches #"digit[0-9]" k) (subs k 5)
        (re-matches #"numpad[0-9]" k) (str "Numpad " (subs k 6))
        :else (str/join " " (map str/capitalize (str/split k #"_")))))))

(defn builtin-shortcut
  "The built-in shortcut a binding on this key overrides, if any."
  [key-id]
  (case key-id
    :space  {:label "Play/Stop"}
    :delete {:label "Clear Cell"}
    :r      {:label "Retrigger"}
    :f11    {:label "Fullscreen"}
    nil))

(def ^:private non-trigger-keys
  #{:undefined :shortcut :shift :control :alt :alt_graph :meta :windows :command})

(def ^:private pass {:consume? false :emit nil :cancel-learn? false})

(defn- types-text?
  [key-id]
  (not (re-matches #"f[0-9]+" (name key-id))))

(defn decide
  "Should this window consume the event, emit a router edge, run its own key (:window) or cancel a
   learn? A press goes to a learn, a text box, a focused editor that uses it (:claimed?), the window
   (:window-key?), then a binding. :held?: this press was taken already (:hold: let through once)."
  [{:keys [key-id phase held? enabled? text-target? claimed? window-key? modifiers
           reserved? learning bound?]}]
  (let [press {:consume? true :emit :pressed :cancel-learn? false}
        hold {:consume? false :emit :hold :cancel-learn? false}
        router? (and enabled? (not text-target?) (not reserved?) (not= :continuous learning))]
    (cond
      (= :released phase) (if held? {:consume? true :emit :released :cancel-learn? false} pass)
      (not= :pressed phase) pass
      held? {:consume? true :emit nil :cancel-learn? false}

      (= :escape key-id) (if (and learning (empty? modifiers)) {:consume? true :emit :hold :cancel-learn? true} hold)

      (or (nil? key-id) (non-trigger-keys key-id) (some #{:ctrl :alt :meta} modifiers)) pass
      (= :press learning) (if router? press pass)
      (and claimed? window-key?) hold
      claimed? pass

      window-key? (if (and text-target? (types-text? key-id)) pass {:consume? true :emit :window :cancel-learn? false})
      (and router? bound?) press
      :else pass)))
