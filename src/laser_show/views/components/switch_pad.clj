(ns laser-show.views.components.switch-pad
  "The switch pad of the pattern pads and STEP: a small label that takes the
   press, never the focus, the strip that holds them, and a waiting pad's blink
   (redraw-blink!). Classes are the caller's."
  (:require [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.clock-view :as clock-view])
  (:import [javafx.scene Node]))

(def ^:private blink-half-ns
  125000000)

(defn redraw-blink!
  "A pad a switch waits for (pending?) blinks at 4 Hz from the newest
   tick's time; with no tick, or a stale one (no clock), it stays lit."
  [^Node node snapshot pending?]
  (let [tick (clock-view/fresh-tick snapshot)]
    (clock-view/blink! node (and pending? tick (odd? (quot (long (:at-ns tick)) blink-half-ns))))))

(defn small-text
  "A small pad's text: \"● name\" in use, \"name ◌\" waiting."
  [{:keys [name active? pending]}]
  (cond active? (str "● " name) pending (str name " ◌") :else name))

(defn bar-item
  "The pad node-id's Switch on the bar item, applied at address."
  [node-id address bar? on-change]
  {:fx/type applied-value/applied-control
   :property :selected
   :address address
   :value bar?
   :on-change on-change
   :desc {:fx/type :check-menu-item
          :id (str node-id "-bar")
          :text "Switch on the bar"}})

(defn shell
  "The pad's label, pressed by mouse or touch."
  [{:keys [id classes pointer menu]}]
  {:fx/type :label
   :id id
   :focus-traversable false
   :pick-on-bounds true
   :style-class classes
   :on-mouse-pressed pointer
   :on-touch-pressed pointer
   :context-menu menu})

(defn small
  "desc as a small pad showing text."
  [desc text]
  (assoc desc :min-width :use-pref-size :text text))

(defn strip
  "The Grid tab's strip: label, then pads; a flow pane with flow?. Hidden
   while not shown?."
  [{:keys [id label shown? flow? pads]}]
  (merge (if flow?
           {:fx/type :flow-pane :hgap 6 :vgap 4}
           {:fx/type :h-box :spacing 6})
         {:id id
          :alignment :center-right
          :visible shown?
          :managed shown?
          :children (if shown?
                      (into [{:fx/type :label :text label :style-class ["label" "switch-pad-strip-label"]}] pads)
                      [])}))
