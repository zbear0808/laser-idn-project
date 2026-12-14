(ns laser-show.test-support.starter
  "The starter show as code, for unit tests and the UI fixture; the app opens
   the default show instead, exported from this, so its content can change
   without moving tests. Fresh UUIDs each call."
  (:require [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]))

(defn create-starter-cue-chains
  "A row of basic shape presets with fresh UUIDs, {[col row] {:items [...]}}:
   apply-starter-cue-chains places each at its slot."
  []
  {[0 0] {:items [(cue-chains/create-preset-instance :circle)]}
   [1 0] {:items [(cue-chains/create-preset-instance :square)]}
   [2 0] {:items [(cue-chains/create-preset-instance :triangle)]}
   [3 0] {:items [(cue-chains/create-preset-instance :star)]}
   [4 0] {:items [(cue-chains/create-preset-instance :spiral)]}
   [5 0] {:items [(cue-chains/create-preset-instance :wave)]}
   [6 0] {:items [(cue-chains/create-preset-instance :beam-fan)]}
   [7 0] {:items [(cue-chains/create-preset-instance :horizontal-line)]}})

(defn apply-starter-cue-chains
  "state with the starter cue chains when it has none, else as it is."
  [state]
  (let [current-cue-chains (get-in state [:chains :cue-chains] {})]
    (if (empty? current-cue-chains)
      (tg/with-cues state (create-starter-cue-chains))
      state)))

(defn create-starter-vibes
  "Two vibes over the starter cues for [:config :vibes]: \"Shapes\" (hits the
   shapes, accents the spiral, flashes the fan) and \"Lines\"."
  []
  {:order [:vibe-1 :vibe-2]
   :next-id 3
   :library
   {:vibe-1 {:id :vibe-1 :name "Shapes" :color "#4A90D9" :energy 2 :allow-audience? false
             :hit {:cells [(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0) (tg/ck 3 0)] :select :shuffle :mode :decay :beats 1.0}
             :accent {:cells [(tg/ck 4 0)] :select :shuffle :mode :decay :beats 2.0}
             :flash {:cue (tg/ck 6 0) :fx [] :solo? true}
             :bed nil :fx []}
    :vibe-2 {:id :vibe-2 :name "Lines" :color "#9B59B6" :energy 3 :allow-audience? false
             :hit {:cells [(tg/ck 5 0) (tg/ck 7 0)] :select :shuffle :mode :decay :beats 1.0}
             :accent {:cells [(tg/ck 6 0)] :select :shuffle :mode :decay :beats 2.0}
             :flash {:cue (tg/ck 4 0) :fx [] :solo? true}
             :bed nil :fx []}}
   :settings (:settings library/empty-library)})

(defn apply-starter-vibes
  "Apply the starter vibes to a state map if it has no vibes, keeping its
   vibe settings. Use it with apply-starter-cue-chains: the vibes name the
   starter cues."
  [state]
  (if (empty? (get-in state [:config :vibes :library]))
    (update-in state [:config :vibes] #(merge (create-starter-vibes) (select-keys % [:settings])))
    state))

(defn create-starter-effects
  "The effect cells a new project starts with, for [:chains :effect-chains]:
   the Master at [0 3] (vibes.faders/master-cell), on, whose Intensity
   follows fader 1 and is full until the fader first moves (V5 A)."
  []
  {[0 3] (faders/master-cell)})

(defn apply-starter-effects
  "Apply the starter effect cells to a state map if its effects grid is
   empty: a new project. A loaded one keeps its own (even none)."
  [state]
  (if (empty? (get-in state [:chains :effect-chains]))
    (assoc-in state [:chains :effect-chains] (create-starter-effects))
    state))

(defn starter-state
  "A fresh starter document on an empty rig: the starter cues, vibes and the
   Master, clean, with an identity of its own (persistent/begin-document),
   as app/starter-state builds the default show."
  []
  (-> (domains/build-initial-state)
      (apply-starter-cue-chains)
      (apply-starter-vibes)
      (apply-starter-effects)
      (history/mark-clean)
      (persistent/begin-document)))
