(ns laser-show.views.components.buffer-settings
  "Settings → Buffer: what this computer keeps queued for each laser, the test
   that measures what it needs (projector-subs/lead-test), its progress and
   Cancel, and its result with the button that uses it."
  (:require [cljfx.api :as fx]
            [laser-show.output.fields :as fields]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.views.components.settings-card :as settings-card]))

(defn- note
  [id style-class text]
  {:fx/type :label
   :fx/key id
   :id id
   :text text
   :wrap-text true
   :style-class ["label" style-class]})

(defn- button
  [id text style-classes event]
  {:fx/type :button
   :id id
   :text text
   :style-class style-classes
   :on-action {:event/type event}})

(defn- running-view
  [{:keys [part text]}]
  {:fx/type :h-box
   :fx/key :running
   :spacing 12
   :alignment :center-left
   :children [{:fx/type :progress-bar
               :id "buffer-test-progress"
               :progress part
               :pref-width 240}
              {:fx/type :label
               :id "buffer-test-progress-text"
               :text text
               :style-class ["label" "text-secondary"]}
              (button "buffer-test-cancel" "Cancel" ["button"] :lead-test/cancel)]})

(defn- result-view
  [{:keys [headline detail use-ms verdict]} caveat]
  {:fx/type :v-box
   :fx/key :result
   :id "buffer-test-result"
   :spacing 6
   :children (filterv some?
                      [(note "buffer-test-headline" (case verdict
                                                      :too-slow "text-warning"
                                                      (:shorter :same) "text-success"
                                                      "label-bold")
                             headline)
                       (when detail (note "buffer-test-detail" "text-secondary" detail))
                       (when detail (note "buffer-test-caveat" "text-secondary" caveat))
                       (when use-ms
                         (button "buffer-test-use" (str "Use " use-ms " ms") ["button" "primary"] :lead-test/use))])})

(defn buffer-settings-section
  "The Buffer section of the Settings tab."
  [{:keys [fx/context]}]
  (let [{:keys [now why-not running result what-it-does caveat]} (fx/sub-ctx context projector-subs/lead-test)]
    (settings-card/card {:id "buffer-settings"} "Buffer"
     (filterv some?
              [(when-not (or (:default? now) running)
                 (button "buffer-use-default" (str "Back to " (:default fields/lead-ms) " ms") ["button"] :lead-test/use-default))
               (when-not running
                 (assoc (button "buffer-test-start" "Test this computer" ["button" "primary"] :lead-test/start)
                        :disable (some? why-not)))])
     (concat
      [(note "buffer-now" "label-primary" (:headline now))]
      (map-indexed (fn [i text] (note (str "buffer-now-detail-" i) "text-secondary" text)) (:details now))
      [(note "buffer-test-about" "hint" what-it-does)
       (when (and why-not (not running)) (note "buffer-test-why-not" "text-warning" why-not))
       (when running (running-view running))
       (when result (result-view result caveat))]))))
