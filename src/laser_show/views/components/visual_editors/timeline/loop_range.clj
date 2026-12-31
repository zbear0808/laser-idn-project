(ns laser-show.views.components.visual-editors.timeline.loop-range
  "The field that shows and takes a show's loop range as bars, in the inspector and in the
   toolbar's » menu."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.timeline.bars :as bars]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.commit-field :as commit-field]))

(defn typed-range
  "The :start and :duration of the loop typed as bars, cut at show's end; nil for a text
   that is no range, or one with no bars of the show in it."
  [show typed]
  (when-let [[start end] (bars/parse-range typed)]
    (let [length (- (min (double end) (double (model/effective-length show))) (double start))]
      (when (>= length takes/min-clip-length)
        {:start start :duration length}))))

(defn loop-range-field
  "Show show-id's loop range as bars, or the one Loop would turn on. Typing one sets it and
   leaves Loop on or off."
  [{:keys [fx/context id show-id]}]
  (let [[start end :as beats] (:range (fx/sub-ctx context timeline-subs/loop-state show-id))
        show (fx/sub-ctx context subs/show-cue show-id)]
    {:fx/type commit-field/commit-field
     :id id
     :text (if beats (bars/range-text start end) "")
     :pref-width 110
     :disable (nil? beats)
     :on-commit (fn [typed]
                  (when-let [typed-loop (typed-range show typed)]
                    {:event/type :timeline/apply-op :show-id show-id :op (assoc typed-loop :op :set-loop)}))}))
