(ns laser-show.builtin-show
  "The default show's timeline show, First Light: tracks and clips are its score,
   (show) builds it with the timeline's own ops, the same ids each time, and
   (default-show!) exports the default show with it in its library, beside its cues,
   effects and vibes. Dev only."
  (:require [laser-show.default-show :as default-show]
            [laser-show.routing.reroute :as reroute]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def title
  "The show's name in the Shows tab."
  "First Light")

(def length
  "The show's length in beats: 64 bars."
  256.0)

(defn- fixed-id
  [kind n]
  (java.util.UUID. (+ 0x73686f7700000000 (long ({:show 0 :track 1 :clip 2 :effect 3} kind))) (long n)))

(def show-id
  "The show's id in the library."
  (fixed-id :show 0))

(def ^:private beam-hues
  {:effect-id :hue-shift :params {:degrees 0.0}
   :envelope {:degrees [[64.0 0.5] [96.0 0.85] [192.0 0.5] [224.0 0.15]]}})

(def tracks
  "The show's tracks, one for each place it draws and named after it: :key names it
   in clips."
  [{:key :graphics :name "Graphics" :target :graphics}
   {:key :all :name "Everywhere" :target :all}
   {:key :left :name "Left" :target :auto/left}
   {:key :right :name "Right" :target :auto/right}
   {:key :odd :name "Odd" :target :auto/odd :effect beam-hues}
   {:key :even :name "Even" :target :auto/even :effect beam-hues}])

(def moves
  "The show's Reroute, {from to}: what is drawn into Graphics goes to the Center, so
   it draws on a rig with no laser in Graphics."
  {:graphics :auto/center})

(def ^:private colours
  {:blue {:red 0.1 :green 0.3 :blue 1.0}
   :violet {:red 0.6 :green 0.1 :blue 1.0}
   :cyan {:red 0.0 :green 0.9 :blue 1.0}
   :magenta {:red 1.0 :green 0.0 :blue 0.7}
   :green {:red 0.1 :green 1.0 :blue 0.3}
   :amber {:red 1.0 :green 0.55 :blue 0.0}
   :white {:red 1.0 :green 1.0 :blue 1.0}})

(defn- wave
  [kind lo hi period phase]
  {:type kind :min lo :max hi :period period :phase phase :loop-mode :loop :time-unit :beats :active? true})

(defn- clip
  [track start end clip-name preset colour params effects]
  {:track track :start start :length (- (double end) (double start)) :name clip-name
   :preset-id preset :params (merge (colours colour) params) :effects effects})

(def ^:private braid
  {:b1-x-wave :single-saw :b1-x-amp 0.8 :b1-y-phase 0.0 :b1-y-per 1.5 :b1-y-amp 0.6
   :b1-y-speed 0.0625 :mirror-y? true :num-points 200})

(defn- line-clip
  [turn track start end]
  (let [turned? (not (zero? (double turn)))]
    (clip track start end (if turned? "Sweeping line" "Rising line") :horizontal-line
          (case track :left :cyan :right :magenta :white)
          {:length 1.6 :num-points 96}
          (cond-> [{:effect-id :translate
                    :params {:x 0.0 :y (wave :sawtooth 0.7 -0.7 (- (double end) (double start)) 0.0)}}]
            turned? (conj {:effect-id :rotation :params {:angle turn}})))))

(defn- side-to-side
  [at beats n make]
  (for [i (range n)
        :let [start (+ at (* beats i))]]
    (make (if (even? i) :left :right) start (+ start beats))))

(defn- build-clips
  [at turn]
  (let [line (partial line-clip turn)]
    (concat (side-to-side at 4.0 4 line)
            (side-to-side (+ at 16.0) 2.0 4 line)
            (side-to-side (+ at 24.0) 1.0 4 line)
            [(line :all (+ at 28.0) (+ at 31.0))])))

(defn- fan-clip
  [track start end colour beams phase tilt]
  (clip track start end "Fan" :beam-fan colour
        {:num-points beams :repeats-per-beam 3}
        [{:effect-id :translate :params {:x 0.0 :y (wave :sine -0.5 0.5 8.0 phase)}}
         {:effect-id :rotation :params {:angle tilt}}]))

(defn- spiral-clip
  [colour track start end]
  (clip track start end "Spinning spiral" :spiral colour {:turns 3 :end-radius 0.45 :num-points 120}
        [{:effect-id :rotation :params {:angle (wave :sawtooth 0.0 360.0 4.0 0.0)}}]))

(defn- other-side
  [track]
  (case track :left :right :right :left))

(defn- drop-clips
  [at]
  (concat
   (for [i (range 4)
         [track colour phase] [[:odd :green 0.0] [:even :cyan 0.5]]
         :let [start (+ at (* 8.0 i))]]
     (fan-clip track start (+ start 8.0) colour (if (even? i) 8 5) phase 0.0))
   (side-to-side (+ at 32.0) 4.0 8 (partial spiral-clip :white))
   (side-to-side (+ at 32.0) 4.0 8
                 (fn [side start end]
                   (fan-clip (other-side side) start end :cyan 5 0.0 (wave :sine -30.0 30.0 8.0 0.0))))
   [(clip :graphics at (+ at 32.0) "Breathing ring" :circle :magenta {:radius 0.6}
          [{:effect-id :scale
            :params {:x-scale (wave :sine 0.5 1.3 4.0 0.0) :y-scale 1.0 :uniform? true :smart? false}}])
    (clip :graphics (+ at 32.0) (+ at 64.0) "Turning star" :star :amber
          {:outer-radius 0.75 :inner-radius 0.35 :num-points 16}
          [{:effect-id :rotation :params {:angle (wave :sawtooth 0.0 360.0 16.0 0.0)}}
           {:effect-id :hue-shift :params {:degrees (wave :sine -40.0 40.0 16.0 0.0)}}])]))

(def clips
  "The show's clips: :start and :length in beats, :track a track's :key, each effect's
   :envelope {param points}, the points [beat 0..1 of the range]. One split of the rig
   at a time: Left and Right, or Odd and Even."
  (vec
   (concat
    [(clip :graphics 0.0 16.0 "Slow braid" :abstraction :blue braid
           [{:effect-id :intensity :params {:amount 1.0}
             :envelope {:amount [[0.0 0.0] [16.0 0.3333]]}}])
     (clip :all 16.0 32.0 "Braid everywhere" :abstraction :blue braid [])]
    (build-clips 32.0 0.0)
    (drop-clips 64.0)
    [(clip :graphics 128.0 160.0 "Drawn flower" :abstract :violet
           {:x-freq 4 :y-freq 4 :x2-freq -1 :y2-freq -1 :mix 0.5 :phase-speed 0.0
            :phase-2-speed 0.03 :size 0.8 :num-points 300}
           [{:effect-id :reveal :params {:start 0.0 :end 1.0 :offset 0.0 :along :frame}
             :envelope {:end [[0.0 0.02] [16.0 1.0]]}}
            {:effect-id :rotation :params {:angle (wave :sawtooth 0.0 360.0 32.0 0.0)}}])]
    (side-to-side 144.0 4.0 4 (partial spiral-clip :cyan))
    (build-clips 160.0 90.0)
    (drop-clips 192.0)
    [(clip :all 192.0 256.0 "Ribbon" :abstraction :blue
           {:b1-x-wave :single-saw :b1-x-amp 0.9 :b1-y-phase 0.0 :b1-y-per 2.0 :b1-y-amp 0.4
            :b1-y-speed 0.25 :num-points 200}
           [])])))

(def fade
  "The Intensity fader's curve, [beat 0..1]: full, then out over the last 16 beats."
  [[0.0 1.0] [240.0 1.0] [256.0 0.0]])

(defn- with-effects
  [show {:keys [clip-id track-id] :as owner} effects envelope-op next-id]
  (reduce (fn [show {:keys [envelope] :as effect}]
            (let [effect-id (next-id :effect)
                  owner-id (if clip-id clip-id track-id)
                  added (model/apply-op show (merge {:op :add-effect :new-ids {owner-id effect-id}}
                                                    (if clip-id {:clip-ids #{clip-id}} owner)
                                                    (select-keys effect [:effect-id :params])))]
              (reduce-kv (fn [show param points]
                           (model/apply-op show (merge owner {:op envelope-op :effect-instance-id effect-id
                                                              :param-key param :edit :draw :points points})))
                         added
                         envelope)))
          show
          effects))

(defn- with-tracks
  [show next-id]
  (reduce (fn [[show ids] {track-name :name :keys [key target effect]}]
            (let [id (next-id :track)]
              [(-> show
                   (model/apply-op {:op :add-track :track-id id :name track-name :target target})
                   (with-effects {:track-id id} (when effect [effect]) :set-track-envelope next-id))
               (assoc ids key id)]))
          [show {}]
          tracks))

(defn show
  "The show, as the library holds it: the score played through the timeline's ops."
  []
  (let [used (volatile! {})
        next-id (fn [kind] (fixed-id kind (get (vswap! used update kind (fnil inc 0)) kind)))
        [empty-show track-ids] (with-tracks (assoc (shows/new-show {:name title}) :tracks []) next-id)
        filled (reduce (fn [show {clip-name :name :keys [track start length preset-id params effects]}]
                         (let [clip-id (next-id :clip)]
                           (-> show
                               (model/apply-op {:op :add-clip :clip-id clip-id :track-id (track-ids track)
                                                :preset-id preset-id :params params :start start :length length})
                               (model/apply-op {:op :rename-clip :clip-id clip-id :name clip-name})
                               (with-effects {:clip-id clip-id} effects :set-envelope next-id))))
                       empty-show
                       clips)]
    (-> filled
        (assoc :reroutes [(assoc (reroute/instance) :id (fixed-id :effect 0) :params {:table moves})])
        (model/apply-op {:op :set-length :beats length})
        (model/apply-op {:op :set-master-envelope :slot :slider-1 :edit :draw :points fade})
        model/normalize-timeline-cue)))

(defn default-show!
  "Export the default show with only this show in its library. Returns the paths."
  []
  (default-show/export! (persistent/default-show-state
                         (domains/build-initial-state)
                         (assoc-in (persistent/read-default-show) ["content.edn" :chains :shows] {show-id (show)}))
                        default-show/dir))
