(ns laser-show.subs.input
  "The UI's reads of its inputs: input learning, the trigger map, MIDI,
   OSC, the gamepad, Link, LTC and Pro DJ Link's decks. Settings come from
   [:config], what a device reports from [:backend], never from a device
   namespace."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.djlink.decks :as decks]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.status :as input-status]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.shows :as shows]))

(defn- binding-learn
  [context]
  (fx/sub-val context learn-attempt/binding-attempt))

(defn input-learning-target
  "The target of the learn waiting to bind a control (learn-attempt/
   learn-target: {:type :target}, {:type :role}, {:type :slot}), or nil."
  [context]
  (:target (fx/sub-ctx context binding-learn)))

(defn learn-for-target
  "The learn waiting for target ({:type :trigger-cue :target [:cue id]},
   {:type :vibe :role :hit}, ...) as its Cancel names it: {:learn-id
   :document-id}, or nil."
  [context target]
  (let [attempt (fx/sub-ctx context binding-learn)]
    (when (and attempt (= target (:target attempt)))
      (dissoc attempt :target))))

(defn learning?
  "Is a learn waiting for target (learn-for-target)?"
  [context target]
  (some? (fx/sub-ctx context learn-for-target target)))

(defn ltc-devices
  "The LTC audio input's status, [:backend :input :ltc]: {:devices
   [{:name :channels}] :open {:device :channel} :error}."
  [context]
  (select-keys (fx/sub-val context get-in [:backend :input :ltc]) [:devices :open :error]))

(defn midi-input-names
  "The MIDI inputs listed and connected, by name, sorted."
  [context]
  (let [{:keys [available-devices connected-devices]} (fx/sub-val context get-in (input-status/midi-path))]
    (vec (sort (distinct (concat available-devices connected-devices))))))

(defn midi-clock-settings
  "The MIDI Clock card: :follow?, whether MIDI Clock is the tempo source
   chosen, the [:config :midi] switches, MMC device ID and clock input, and
   the incoming clock {:state :bpm :command}."
  [context]
  {:follow? (= :midi-clock (fx/sub-val context get-in [:config :tempo-source]))
   :switches (select-keys (fx/sub-val context get-in [:config :midi]) [:clock-transport? :mmc? :mmc-device-id :clock-input])
   :clock (select-keys (fx/sub-val context get-in (input-status/midi-path :clock)) [:state :bpm :command])})

(defn midi-config
  "MIDI's settings and what its inputs report (input.status/midi-state)."
  [context]
  (fx/sub-val context input-status/midi-state))

(defn midi-saved-inputs
  "The names of the MIDI inputs saved to connect at start, a set."
  [context]
  (input-status/saved-midi-inputs (fx/sub-val context get-in [:config :midi :devices])))

(defn gamepad-enabled?
  "Is gamepad input on: the poller reads controllers only while it is.
   Depends on: config domain"
  [context]
  (fx/sub-val context get-in [:config :gamepad :enabled?]))

(defn midi-connected-devices
  "Get set of connected MIDI device names.
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in (input-status/midi-path :connected-devices)))

(defn settings-learn
  "Settings' identify of an input of source (:midi, :osc): {:learn-id
   (while it waits) :result ({:status :captured :input-event}, :timeout or
   :failed) :available? (the source can send one now)}."
  [context source]
  {:learn-id (fx/sub-val context learn-attempt/identify-id source)
   :result (fx/sub-val context get-in [:ui :input-learn :settings source])
   :available? (fx/sub-val context learn-attempt/source-available? source)})

(defn osc-config
  "OSC's settings and what its server reports (input.status/osc-state)."
  [context]
  (fx/sub-val context input-status/osc-state))

(defn input-trigger-map
  "Get the global trigger mapping for generalized inputs.
   Depends on: config domain"
  [context]
  (fx/sub-val context get-in [:config :input :trigger-map]))

(defn trigger-editor-behavior
  "The behaviour the trigger editor shows for the cell target, :momentary
   or :follow (learn-attempt/cell-behavior: the learn's waiting for it,
   else its first binding's, else the editor's choice)."
  [context target]
  (fx/sub-val context learn-attempt/cell-behavior target))

(defn cell-target
  "The learn target of the cell at [col row] for action-type
   (learn-attempt/cell-target): the cell's key, or the slot while it is
   empty."
  [context action-type col row]
  (fx/sub-val context learn-attempt/cell-target action-type col row))

(def ^:private cell-action-types
  #{:trigger-cue :trigger-effect})

(defn cell-trigger-targets
  "The grid cells an input triggers, #{[action-type key]}, from every
   :trigger-cue or :trigger-effect binding. Both grids share it; each cell
   reads its own entry (cell-has-trigger?) for its ⚡."
  [context]
  (into #{}
        (keep (fn [{:keys [type target]}]
                (when (contains? cell-action-types type) [type target])))
        (vals (fx/sub-ctx context input-trigger-map))))

(defn cell-has-trigger?
  "Does an input trigger the cell [col row] of action-type's grid
   (cell-trigger-targets)? true or false, so another cell's bindings
   changing, or a binding's :behavior, leaves it be."
  [context action-type col row]
  (let [{:keys [target]} (fx/sub-ctx context cell-target action-type col row)]
    (contains? (fx/sub-ctx context cell-trigger-targets) [action-type target])))

(defn cell-learning?
  "Is a learn waiting for the input of the cell [col row] of action-type's
   grid (input-learning-target)? true or false: a learn for anything else,
   or none, is false, so one starting or ending leaves the other cells be."
  [context action-type col row]
  (= (fx/sub-ctx context cell-target action-type col row) (fx/sub-ctx context input-learning-target)))

(defn tempo-followed?
  "Does Link sync or MIDI Clock set the BPM?
   Depends on: backend and config domains"
  [context]
  (fx/sub-val context ex/tempo-followed?))

(defn link-status
  "Link's settings ([:config :link]), :sync-enabled?, whether Link is the
   tempo source chosen, and its connection's state ([:backend :link])."
  [context]
  (merge {:sync-enabled? (= :link (fx/sub-val context get-in [:config :tempo-source]))}
         (fx/sub-val context get-in [:config :link])
         (fx/sub-val context ex/link-data)))

(defn djlink-status
  "The CDJ network for Settings: [:config :djlink]'s :enabled? and
   :latency-ms with the connection's :state :error :warning :player-number
   :devices :simulated?."
  [context]
  (merge (select-keys (fx/sub-val context get-in [:config :djlink]) [:enabled? :latency-ms])
         (select-keys (fx/sub-val context get-in [:backend :djlink])
                      [:state :error :warning :player-number :devices :simulated?])))

(defn- deck-row
  [{:keys [player model loaded? track bpm show-id playing? master? on-air? caps]} driving? named]
  {:player player
   :model (or model "—")
   :track (cond
            (not loaded?) "—"
            track (str/join " — " (remove str/blank? [(:title track) (:artist track)]))
            :else "Not identified")
   :bpm (if bpm (format "%.1f" (double bpm)) "—")
   :playing? (boolean playing?)
   :master? (boolean master?)
   :on-air? (boolean on-air?)
   :quality (case (decks/quality caps)
              :exact "Exact"
              :beat-estimated "Beat-estimated"
              "—")
   :show (cond
           (not loaded?) "—"
           (not track) "track not identified"
           show-id (if-let [show (get named show-id)] (shows/title show) "no show")
           :else "no show")
   :driving? driving?
   :warning (decks/unsupported-warning model)})

(defn djlink-decks
  "The CDJ decks as rows for Settings, by player: {:player :model :track
   :bpm :playing? :master? :on-air? :quality :show :driving? :warning}."
  [context]
  (let [{:keys [decks driving]} (fx/sub-val context get-in [:backend :djlink])
        named (into {}
                    (keep (fn [{:keys [show-id]}]
                            (when show-id
                              (when-let [cue (fx/sub-val context get-in (shows/show-path show-id))]
                                [show-id cue]))))
                    (vals decks))]
    (mapv (fn [[n deck]] (deck-row deck (= n driving) named))
          (sort-by key decks))))
