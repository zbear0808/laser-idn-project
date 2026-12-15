(ns laser-show.routing.zone-patterns
  "Zone patterns, the model; zone-remap is their stage. Pure. One effect,
   :zone-pattern, for every style (Alternate, Chase, Ping-pong, Random, Shift,
   Swap, Steps), on a cue's :zone-patterns or an effects cell. The pattern
   pads switch the style of every pattern that follows them, live and not
   saved, on the beat or bar (schedule-style)."
  (:require [clojure.string :as str]
            [laser-show.animation.modulators :as modulators]
            [laser-show.animation.pulses :as pulses]
            [laser-show.routing.pad-timing :as pad-timing]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]))

(def rule-styles
  "The styles that work their places out from a rule (zones plan Z5), in
   the menus' order: the ones a pattern pad switches to."
  [:alternate :chase :ping-pong :random :shift :swap])

(def styles
  "Every style, in order: the rules, then a step grid (:steps, zones plan
   Z6, 08 §4), whose places are data. A modulator on Style picks one by its
   index, so :steps is last and the rules keep theirs."
  (conj rule-styles :steps))

(def style-names
  {:alternate "Alternate" :chase "Chase" :ping-pong "Ping-pong" :random "Random" :shift "Shift" :swap "Swap"
   :steps "Steps"})

(def step-sources
  "What a pattern steps on: the beat (:clock), or a press of one of vibe
   Phase 4a's pulse sources (and the Zone step key, :zone-step)."
  (into [:clock] pulses/sources))

(def ^:private source-words
  (dissoc modulators/source-labels :own))

(def pattern-parameters
  "The :zone-pattern effect's parameters: :style, :source and :path may
   follow a modulator (picking a choice by index); :steps is a step grid's."
  [{:key :style :label "Style" :type :choice :choices styles :labels style-names
    :default (:style zone-remap/pattern-defaults) :modulatable? true}
   {:key :zones :label "Places" :type :ref-list :default (:zones zone-remap/pattern-defaults)}
   {:key :steps :label "Steps" :type :step-list :default (:steps zone-remap/pattern-defaults)}
   {:key :source :label "Moves" :type :choice :choices [:auto :picture :zones]
    :labels {:auto "Automatic" :picture "The All picture" :zones "What's already in those places"}
    :default (:source zone-remap/pattern-defaults) :modulatable? true}
   {:key :from :label "From" :type :ref :default (:from zone-remap/pattern-defaults)}
   {:key :rate :label "Rate" :type :float :min -8.0 :max 8.0 :default (:rate zone-remap/pattern-defaults)}
   {:key :offset :label "Offset" :type :float :min -64.0 :max 64.0 :default (:offset zone-remap/pattern-defaults)}
   {:key :step-on :label "Step on" :type :choice :choices step-sources
    :labels (assoc source-words :clock "The beat") :default (:step-on zone-remap/pattern-defaults)}
   {:key :clock :label "Count from" :type :choice :choices [:cue :global]
    :labels {:cue "the cue's start" :global "the show's beats"} :default (:clock zone-remap/pattern-defaults)}
   {:key :restart-on :label "Restart on" :type :choice :choices (into [:own] pulses/sources)
    :labels (assoc source-words :own "No") :default (:restart-on zone-remap/pattern-defaults)}
   {:key :path :label "Path" :type :choice :choices [:loop :bounce] :labels {:loop "Loop" :bounce "There and back"}
    :default (:path zone-remap/pattern-defaults) :modulatable? true}
   {:key :width :label "Width" :type :int :min 1 :max 8 :default (:width zone-remap/pattern-defaults)}
   {:key :seed :label "Seed" :type :int :min 0 :max 99 :default (:seed zone-remap/pattern-defaults)}
   {:key :follow-pads? :label "Follows the pattern pads" :type :bool :default (:follow-pads? zone-remap/pattern-defaults)}])

(def presets
  "What each style's preset sets over the defaults; a step grid's is 8 steps
   at 2 a beat over Left and Right, as Alternate, not following the pads."
  {:alternate {:zones [:auto/left :auto/right]}
   :chase {:zones [:lane/lasers]}
   :ping-pong {:zones [:lane/lasers]}
   :random {:zones [:lane/lasers]}
   :shift {:zones [:auto/left :auto/right]}
   :swap {:zones [:auto/left :auto/right]}
   :steps {:zones [:auto/left :auto/right]
           :steps (vec (take 8 (cycle [[:auto/left] [:auto/right]])))
           :rate 2.0
           :follow-pads? false}})

(defn preset-instance
  "A new zone pattern of style, as an effect instance (no :id yet): its
   preset's lane, the cue's start as its clock on a cue (where :cue, Z5-Q6
   A), the show's beats in a cell."
  [style where]
  {:effect-id :zone-pattern
   :enabled? true
   :params (merge (u/map-into :key :default pattern-parameters)
                  (get presets style)
                  {:style style :clock (if (= :cue where) :cue :global)})})

(def reroute-parameters
  "The :reroute effect's parameters: its {from to} table of refs, which no
   modulator or keyframe animation changes."
  [{:key :table :label "Reroute" :type :ref-table :default {} :modulatable? false}])

(def pair-default
  "A Swap's two places when its list is shorter: Left, then Right."
  [:auto/left :auto/right])

(defn place-list
  "A :ref-list param's places: the saved value when it is a list, else the default,
   keeping keywords only, each once."
  [value default]
  (vec (distinct (filter keyword? (if (sequential? value) value default)))))

(defn edit-place-list
  "A place list after one edit: :remove takes :ref out, :toggle takes it out or puts it
   last, :set-pair puts it at :index 0 or 1 of pair-default when the list is short."
  [refs {:keys [op ref index]}]
  (let [without (filterv #(not= ref %) refs)]
    (cond
      (not (keyword? ref)) refs
      (= op :remove) without
      (= op :toggle) (if (= (count without) (count refs)) (conj refs ref) without)
      (and (= op :set-pair) (contains? #{0 1} index)) (assoc (into refs (drop (count refs)) pair-default) index ref)
      :else refs)))

(defn edit-table
  "table (a Reroute's, {} when not a map) after one editor edit: {:op :from}
   moves a row's from, {:op :to} its to, {:op :remove}, {:op :add :refs};
   anything else, or a row it hasn't, changes nothing."
  [table {:keys [op from put refs]}]
  (let [table (if (map? table) table {})]
    (case op
      :from (if (and (contains? table from) (not (contains? table put)))
              (assoc (dissoc table from) put (get table from))
              table)
      :to (if (contains? table from) (assoc table from put) table)
      :remove (dissoc table from)
      :add (if-let [free (u/seek #(not (contains? table %)) refs)]
             (assoc table free free)
             table)
      table)))

(defn reroute-instance
  "A new Reroute, as an effect instance (no :id yet): an empty table."
  []
  {:effect-id :reroute
   :enabled? true
   :params (u/map-into :key :default reroute-parameters)})

(defn stage-index
  "Where a cue's effect-id (:zone-pattern, :reroute) is among items (its
   :zone-patterns): the index of the first of that id, the one its chip and
   window edit, or nil."
  [items effect-id]
  (u/index-where #(= effect-id (:effect-id %)) items))

(defn with-stage-effect
  "items (a cue's :zone-patterns) with fx put in: a Reroute last, any other
   before the first Reroute, so a cue's Reroute moves what its pattern lit."
  [items fx]
  (let [items (vec items)
        i (when-not (= :reroute (:effect-id fx)) (stage-index items :reroute))]
    (if i
      (into (conj (subvec items 0 i) fx) (subvec items i))
      (conj items fx))))

(defn- lane-place-name
  [names ref]
  (if (= :lane/lasers ref)
    "every laser"
    (targets/ref-name names ref)))

(defn lane-text
  "A pattern's lane as its style says it: \"Left ⇄ Right\", \"Left → Right →
   Center\", a step grid's rows; \"every laser\"; \"no places\" for none."
  [style refs names]
  (let [refs (vec (distinct (filter keyword? refs)))
        say (fn [rs] (str/join " " (map #(lane-place-name names %) rs)))]
    (cond
      (empty? refs) "no places"
      (and (= :alternate style) (next refs)) (str (say (take-nth 2 refs)) " ⇄ " (say (take-nth 2 (rest refs))))
      (and (= :swap style) (next refs)) (str (say [(first refs)]) " ⇄ " (say [(second refs)]))
      (= :steps style) (say refs)
      :else (str/join " → " (map #(lane-place-name names %) refs)))))

(def ^:private press-words
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "vibe change" :any "HIT, ACCENT or FLASH" :cue "cue start"
   :zone-step "Zone step"})

(defn- rate-text
  [params]
  (let [r (double (zone-remap/pattern-rate params))
        a (Math/abs r)
        step-on (zone-remap/step-on params)]
    (cond
      (zero? a) "still"
      (not= :clock step-on) (str (if (== 1.0 a) "on each " (str (phrases/number-text a) " on each "))
                                 (get press-words step-on (name step-on))
                                 (when (neg? r) ", backwards"))
      :else (str (if (and (< a 1.0) (== (/ 1.0 a) (Math/rint (/ 1.0 a))))
                   (str "1 every " (phrases/number-text (/ 1.0 a)) " beats")
                   (str (phrases/number-text a) " a beat"))
                 (when (neg? r) ", backwards")))))

(defn describe
  "A pattern in one line (07 §4.2): \"Alternate · Left ⇄ Right · 1 a
   beat\"; a step grid its length and rows, \"Steps · 8 · Left Right\" (08
   §4)."
  [params names]
  (if (= :steps (:style params))
    (str "Steps · " (count (zone-remap/grid-steps params)) " · " (lane-text :steps (:zones params) names))
    (str (get style-names (:style params) "Zone pattern")
         " · " (lane-text (:style params) (:zones params) names)
         " · " (rate-text params))))

(defn reach
  "Every ref a pattern can send content to: its whole lane over the rig, Every
   laser being each laser in All, on or off; neither style nor :from narrow it."
  [state params]
  (let [inputs (rig/rig-inputs state)
        lasers (u/removev #(contains? (:excluded inputs) %) (:order inputs))]
    (zone-remap/lane (:zones params) #(rig/known-ref? state %) lasers)))

(defn reroute-reach
  "Every ref a Reroute can send content to: the to of each entry of its
   :table that moves a picture, over every ref."
  [params]
  (into [] (distinct) (vals (zone-remap/table-moves (:table params) any?))))

(defn- e-lasers
  [state]
  (rig/e-order (rig/rig-inputs state)))

(defn- routing-now
  [state]
  (rig/routing (rig/routing-inputs state)))

(defn- zone-step-learned? [state]
  (boolean (some #(= :zone-step (:type %)) (vals (get-in state [:config :input :trigger-map])))))

(defn warnings
  "[{:level :text} …] a pattern should know, worst first, about subject: too
   few places, a gone group, a place reaching no laser, an unlearned step key."
  ([state params names] (warnings state params names "This pattern"))
  ([state params names subject]
   (let [zones (filter keyword? (:zones params))
         e (e-lasers state)
         l (zone-remap/lane zones #(rig/known-ref? state %) e)
         missing (remove #(or (= :lane/lasers %) (rig/known-ref? state %)) (distinct zones))
         routing (routing-now state)
         dark (when (seq e) (filter #(empty? (rig/resolve-ref routing %)) l))
         say (fn [ref] (targets/ref-name names ref))
         grid? (= :steps (:style params))]
     (vec (concat
           (cond
             (and grid? (empty? l))
             [{:level :error :text (str subject " needs a place (it has none)")}]
             (and (not grid?) (< (count l) 2))
             [{:level :error
               :text (str subject " needs two places (it has " (if (seq l) (str "one: " (say (first l))) "none") ")")}])
           (for [ref missing]
             {:level :warn
              :text (str subject " lists " (str/replace (say ref) #" \(missing\)$" "") ", which no longer exists")})
           (for [ref dark]
             {:level :warn :text (str subject ": " (say ref) " has no laser, so the picture vanishes on that step")})
           (when (and (some #{:zone-step} [(:step-on params) (:restart-on params)]) (not (zone-step-learned? state)))
             [{:level :info :text (str subject " steps on the Zone step key, which has no key yet")}]))))))

(defn- laser-count [n]
  (str n (if (= 1 n) " laser" " lasers")))

(defn- entry-text
  [state one? [id region]]
  (let [n (rig/projector-name state id)]
    (case region
      :L (if one? "its left half" (str "the left half of " n))
      :R (if one? "its right half" (str "the right half of " n))
      (if one? "all of it" n))))

(defn fold-text
  "How a pattern folds onto state's rig, the pattern window's ⓘ line: \"This
   rig (3 lasers): Left is Laser 1 and the left half of Laser 2; …\"."
  [state params names]
  (let [e (e-lasers state)
        n (count e)
        one? (= 1 n)
        routing (routing-now state)
        refs (vec (distinct (filter keyword? (:zones params))))
        l (zone-remap/lane refs #(rig/known-ref? state %) e)
        place (fn [ref] (targets/ref-name names ref))
        reaches (fn [ref]
                  (let [entries (into [] (comp (map #(subvec (vec %) 0 2)) (distinct) (map #(entry-text state one? %)))
                                      (rig/resolve-ref routing ref))]
                    (if (seq entries) (u/and-list entries) "nothing")))]
    (cond
      (zero? n) "No laser is on, so this pattern has nowhere to send anything."
      (= [:lane/lasers] refs)
      (str "This rig (" (laser-count n) "): "
           (if one?
             "its left half, then its right half"
             (str (u/and-list (mapv #(rig/projector-name state %) e)) ", left to right"))
           ".")
      :else
      (str "This rig (" (laser-count n) "): "
           (str/join (if one? ", " "; ")
                     (map (fn [ref]
                            (str (place ref) (when (= ref (first l)) " is") " " (reaches ref)))
                          l))
           "."))))

(def pad-ids
  "The pattern pads, in order: As set, Off, then a pad per rule style (a
   pad can't make up a step grid's steps, zones plan Z6)."
  (into [:as-set :off] rule-styles))

(defn pad-style
  "The live style a pad sets: nil for As set, else its id."
  [pad-id]
  (when-not (= :as-set pad-id) pad-id))

(defn style-pad
  "The pad of a live style: As set for nil."
  [style]
  (or style :as-set))

(defn pad-name
  "A pad's name: \"As set\", \"Off\", a style's (\"Ping-pong\")."
  [pad-id]
  (case pad-id
    :as-set "As set"
    :off "Off"
    (get style-names pad-id (some-> pad-id name))))

(def zone-stage-ids
  "The zone-stage effects' ids: a zone pattern and a Reroute (what the
   show lock counts as a pattern edit, events.show-lock)."
  #{:zone-pattern :reroute})

(defn live-style
  "The pattern pads' style at the global beats: the waiting switch's once
   due, else [:pattern-pads :style]; nil As set, :off, or a style."
  [state beats]
  (let [{:keys [style pending]} (:pattern-pads state)]
    (if (and pending (pad-timing/due? (:at-beat pending) beats))
      (:style pending)
      style)))

(defn commit-style
  "state with the pads' style style, and no switch waiting."
  [state style]
  (update state :pattern-pads assoc :style style :pending nil))

(defn schedule-style
  "A pattern pad's press of style (nil As set; Shift or the pad's setting:
   bar?) at clock: the switch pads' rule (pad-timing/schedule-slot) on
   [:pattern-pads], with the tempo and the transport of state."
  [state style bar? clock]
  (let [{:keys [active pending]} (pad-timing/schedule-slot {:active (get-in state [:pattern-pads :style])
                                                           :pending (get-in state [:pattern-pads :pending])
                                                           :key :style}
                                                          style bar?
                                                          (assoc clock
                                                                 :bpm (ex/bpm state)
                                                                 :playing? (boolean (get-in state [:playback :playing?]))))]
    (update state :pattern-pads assoc :style active :pending pending)))
