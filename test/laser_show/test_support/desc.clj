(ns laser-show.test-support.desc
  "View descriptions as data, with no JavaFX: render calls each function
   component on a real context (fx/create-context) and puts what it returns
   in its place, through the props that hold descriptions (:children,
   :content, :graphic, :tooltip, :context-menu, :items and the like), so a
   test reads a label's text, a tooltip or a control's :disable from the
   tree, and finds a control by its :id.

   A lifecycle that isn't a function (fx/ext-on-instance-lifecycle,
   fx/ext-let-refs, an ext made with fx/make-ext-with-props, a composite
   such as views.components.tuck-bar …) stays in the tree as it is, and
   none of its callbacks runs: only the descriptions it holds, its :desc,
   its :refs and the props above, are rendered. Nothing cljfx calls later
   with arguments of its own is called either: a cell factory's :describe,
   an ext-instance-factory's :create, an :on-… handler. An ext-get-env
   stays as it is, its :desc unrendered, since the environment is the
   mounted tree's. An fx/ext-state's :desc renders as it first does: its
   :state the :initial-state, its :swap-state doing nothing.

   Each expanded description carries the ones it was made from (without
   their context), innermost first, as its ::from metadata, which
   components reads."
  (:require [cljfx.api :as fx]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.curves]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.modulators]
            [laser-show.animation.registries :as registries]
            [laser-show.events.handlers :as handlers]
            [laser-show.state.core :as state]
            [laser-show.test-support.starter :as starter]
            [laser-show.views.root :as root]))

(def ^:private desc-props
  [:children :content :graphic :tooltip :context-menu :items :menus :tabs :buttons
   :top :bottom :left :right :center :header :placeholder :root :scene])

(defn context
  "A context of state, with the app's cache (state.core/cache-factory)."
  [state]
  (fx/create-context state state/cache-factory))

(defn run
  "state after each of events and the events their handlers :dispatch or
   :dispatch-n, as the handlers return it (no pipeline: no show lock,
   history or other effects). One of the handler runners tech-debt/09 P1's
   test-support.pipeline/run-event replaces
   (plans/2026-12-04-tech-debt/09-test-suite.md)."
  [state & events]
  (reduce (fn [s e]
            (let [{s' :state :keys [dispatch dispatch-n]} (handlers/handle-event (assoc e :state s))
                  s' (if (some? s') s' s)]
              (apply run s' (remove nil? (cons dispatch dispatch-n)))))
          state
          events))

(defn starter-state
  "The UI tests' starter show (test-support.starter), with the effects and
   modulators published into it as app/start-test! publishes them."
  []
  (run (starter/starter-state) (registries/published-event)))

(declare render)

(defn- render-value
  [ctx v]
  (cond
    (and (map? v) (contains? v :fx/type)) (render ctx v)
    (sequential? v) (mapv #(if (and (map? %) (contains? % :fx/type)) (render ctx %) %) v)
    :else v))

(defn- render-keys
  [ctx desc ks]
  (reduce (fn [d k] (if (contains? d k) (update d k #(render-value ctx %)) d)) desc ks))

(defn- render-refs
  [ctx desc]
  (if (map? (:refs desc))
    (update desc :refs update-vals #(render-value ctx %))
    desc))

(defn render
  "desc, each function component in it called on ctx and replaced by what
   it returns, all the way down (see the namespace)."
  [ctx desc]
  (let [t (:fx/type desc)]
    (cond
      (fn? t) (let [out (render ctx (t (assoc desc :fx/context ctx)))]
                (cond-> out
                  (map? out) (vary-meta update ::from (fnil conj []) (dissoc desc :fx/context))))
      (keyword? t) (render-keys ctx desc desc-props)
      (identical? fx/ext-get-env t) desc
      (identical? fx/ext-state t) (assoc desc :desc (render ctx (assoc (:desc desc)
                                                                       :state (:initial-state desc)
                                                                       :swap-state (fn [& _]))))
      (some? t) (render-refs ctx (render-keys ctx desc (conj desc-props :desc)))
      :else desc)))

(defn main-window
  "The main window (views.root/main-layout) for state on tab, rendered
   (render) on its context."
  [state tab]
  (render (context (assoc-in state [:ui :active-tab] tab)) {:fx/type root/main-layout}))

(defn descs
  "Every map in tree, in order."
  [tree]
  (filter map? (tree-seq coll? seq tree)))

(defn by-id
  "The first description in tree with :id id, or nil."
  [tree id]
  (some #(when (= id (:id %)) %) (descs tree)))

(defn showing
  "The descriptions in tree that show: neither they nor a description
   around them has :visible false."
  [tree]
  (letfn [(walk [x]
            (cond
              (map? x) (when-not (false? (:visible x))
                         (cons x (mapcat walk (vals x))))
              (coll? x) (mapcat walk x)
              :else nil))]
    (walk tree)))

(defn visible?
  "Whether a description with :id id is in tree and shows (showing)."
  [tree id]
  (boolean (some #(= id (:id %)) (showing tree))))

(defn components
  "The descriptions function components of type f got in tree (without
   their context), in order."
  [tree f]
  (into [] (comp (mapcat #(::from (meta %))) (filter #(identical? f (:fx/type %)))) (descs tree)))

(defn texts
  "Every :text in tree, in order."
  [tree]
  (into [] (keep :text) (descs tree)))

(defn label-texts
  "The :text of every label under the description with :id id in tree, in
   order."
  [tree id]
  (into [] (comp (filter #(= :label (:fx/type %))) (keep :text)) (descs (by-id tree id))))

(defn tooltip
  "The tooltip text of the description with :id id in tree."
  [tree id]
  (let [t (:tooltip (by-id tree id))]
    (if (string? t) t (:text t))))

(defn classes
  "The style classes of desc, as a set."
  [desc]
  (let [c (:style-class desc)]
    (cond
      (string? c) #{c}
      (vector? c) (set c)
      (seq? c) (set c)
      :else #{})))

(defn style-classes
  "The style classes of the description with :id id in tree, as a set."
  [tree id]
  (classes (by-id tree id)))

(defn with-class
  "The descriptions in tree that show (showing) with style class c."
  [tree c]
  (filterv #(contains? (classes %) c) (showing tree)))
