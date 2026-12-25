(ns laser-show.status.band
  "The status band's one answer to what state the show is in (band), from plain data.
   E-STOP, BLACKOUT and Stop come in as subs/dark-status words them. Pure."
  (:require [clojure.string :as str]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.status.words :as words]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]))

(def ^:private to-projectors
  {:event/type :ui/set-active-tab :tab-id :projectors})

(defn learn-label
  "What a waiting learn binds, for its chip: \"Cue C2\", \"Effect D1\", \"HIT\",
   \"Intensity\". target is learn-attempt/learn-target's, slot its cell's [col row], title
   its show's; both nil for the rest."
  [{:keys [type role] fader :slot} slot title]
  (let [cell (when slot (apply u/cell-label slot))]
    (case type
      :trigger-cue (cond cell (str "Cue " cell) title title :else "a cue")
      :trigger-effect (if cell (str "Effect " cell) "an effect")
      :vibe (library/role-names role)
      :macro (faders/slot-names fader)
      "a control")))

(defn- learn-chip
  [{:keys [target slot title learn-id document-id]}]
  {:text (str "LEARNING · " (learn-label target slot title) " · "
              (if (= :macro (:type target)) "move a fader or knob" "press a key or pad"))
   :cancel {:event/type :input/cancel-learn :learn-id learn-id :document-id document-id}})

(defn- split-line
  [line]
  (let [[word text] (str/split line #" · " 2)]
    {:word word :text text}))

(def ^:private group-order {:output 0 :input 1 :sync 2})

(defn- moving-rows
  [live]
  (->> live
       (filter (comp group-order :group))
       (sort-by (juxt (comp {:error 0 :warning 1} :level) (comp group-order :group)))))

(defn- reasons
  [rows]
  {:text (str (:text (first rows)) (when (next rows) (str " (+" (dec (count rows)) ")")))
   :tooltip (str/join "\n" (map words/full-text rows))
   :action (:go (first rows))})

(defn- off-reason
  [{:keys [lasers enabled last-scan] {:keys [running?]} :connection}]
  (cond
    (zero? lasers)
    {:text (if (or (:failed? last-scan) (and last-scan (zero? (:found last-scan))))
             (:title (words/empty-rig last-scan))
             "No laser yet: Scan finds one, or Add Manual…")
     :action to-projectors}
    (zero? enabled) {:text "No laser is On" :action to-projectors}
    running? {:text "The lasers that are On have no host" :action to-projectors}
    :else {:text "Stream is off"}))

(defn- nothing-goes-out
  [{:keys [lit lasers enabled] {:keys [running?]} :connection}]
  (let [plays (if (= 1 lit) "A cue plays" (str (phrases/count-text lit "cue" "cues") " play"))
        because #(str plays ", but " %)]
    (cond
      (zero? lasers) {:text (because "there is no laser yet") :action to-projectors}
      (not running?) {:text (because "Stream is off")}
      (zero? enabled) {:text (because "no laser is On") :action to-projectors}
      :else {:text (because "the lasers that are On have no host") :action to-projectors})))

(defn- state-of
  [{:keys [connection dark lit locked? live] :as inputs}]
  (let [{conn :state :keys [all-failing?]} connection
        rows (moving-rows live)]
    (cond
      (#{:estop :blackout} (:state dark)) (merge {:state (:state dark) :tone :dark} (split-line (:line dark)))
      all-failing? (merge {:state :no-output :tone :fault :word "NO OUTPUT"} (reasons (filter #(= :error (:level %)) rows)))
      (= :stopped (:state dark)) (merge {:state :held :tone :attention} (split-line (:line dark)))
      (and (pos? lit) (#{:stopped :stopping :idle} conn))
      (merge {:state :no-output :tone :attention :word "NO OUTPUT"} (nothing-goes-out inputs))
      (seq rows) (merge {:state :degraded :tone :attention :word "DEGRADED"} (reasons rows))
      (= :stopping conn) {:state :starting :tone :off :word "STOPPING"}
      (#{:starting :mixed} conn) {:state :starting :tone :off :word "STARTING"}
      locked? {:state :locked :tone :lock :word "SHOW LOCK"
               :text "Edits are refused; playing isn't. Unlock it on Perform"
               :action {:event/type :ui/set-active-tab :tab-id :perform}}
      (= :streaming conn) {:state :live :tone :live :word "LIVE"}
      :else (merge {:state :off :tone :off :word "LASERS OFF"} (off-reason inputs)))))

(defn band
  "{:state :tone :word :text :tooltip :action :count :errors :dot :lock? :learn} from
   subs.status/status-band's inputs: the first of state-of's states that holds. :action
   only navigates; :lock? and :learn are the chips at the right."
  [{:keys [connection locked? learn] :as inputs}]
  (let [{:keys [state] :as said} (state-of inputs)]
    (merge {:text nil :tooltip (:text said) :action nil}
           said
           {:count (:status-text connection)
            :errors (:errors connection)
            :dot (:state connection)
            :lock? (boolean (and locked? (not= :locked state)))
            :learn (when learn (learn-chip learn))})))
