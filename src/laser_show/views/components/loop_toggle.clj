(ns laser-show.views.components.loop-toggle
  "A show's Loop button, in the timeline editor and the now-playing bar. Its tooltip names
   the bars it loops, and says when a press would take the playing show back to them."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.show-time :as show-time]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.bars :as bars]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene.control ToggleButton]))

(defn loop-tip
  "Loop's tooltip for a loop-state while the show is at beat, nil when it isn't in the tick."
  [{:keys [on? playing?] [start end :as beats] :range} beat]
  (cond
    (nil? beats) "Nothing to loop yet"
    on? (str "Loop " (bars/range-name start end) " (on)")
    (and playing? beat (>= (double beat) (double end))) (str "Loop " (bars/range-name start end) ": jumps back now")
    :else (str "Loop " (bars/range-name start end) " (off)")))

(defn- redraw-tip!
  [^ToggleButton button snapshot {:keys [show-id loop-state blocked]}]
  (let [text (or blocked (loop-tip loop-state (show-time/cue-beats snapshot (shows/play-key show-id))))
        tip (.getTooltip button)]
    (when (not= text (.getText tip))
      (.setText tip text))))

(defn loop-toggle
  "Show show-id's Loop; :blocked is why it can't be pressed now, for its tooltip."
  [{:keys [fx/context id show-id blocked]}]
  (let [{:keys [on?] :as loop-state} (fx/sub-ctx context timeline-subs/loop-state show-id)]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-tip!
     :every-ms 100
     :desc {:fx/type :toggle-button
            :id id
            :style-class ["toggle-button" "quiet"]
            :focus-traversable false
            :graphic {:fx/type fa/icon :name :repeat :size 12 :min-width :use-pref-size}
            :selected on?
            :disable (or (some? blocked) (nil? (:range loop-state)))
            :tooltip {:fx/type :tooltip :text (or blocked (loop-tip loop-state nil))}
            :user-data {:show-id show-id :loop-state loop-state :blocked blocked}
            :on-action {:event/type :timeline/toggle-loop :show-id show-id}}}))
