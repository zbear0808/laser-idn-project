(ns laser-show.routing.target-steps
  "A cue's target steps (:target-steps beside :target, at most one): rows of
   refs, steps that each light some ([] a rest), a rate. What plays: the
   step clock, the cue's own target at a step (target-at), Fill with…, the
   words. Pure; routing.step-grid edits them."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.modulators :as modulators]
            [laser-show.animation.pulses :as pulses]
            [laser-show.common.text :as phrases]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]))

(def defaults
  "A cue's new target steps: Left then Right, a step a beat, counted from the
   cue's start."
  {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 1.0 :offset 0.0
   :step-on :clock :clock :cue :restart-on :own})

(def min-length "The fewest steps." 1)
(def max-length "The most steps (Z6-Q4 A)." 64)

(def fill-styles
  "What Fill with… lights: the styles that light places, then Center-out and
   All on."
  [:alternate :chase :ping-pong :random :center-out :all-on])

(def step-sources
  "What steps step on: the beat (:clock), or a press of one of the pulse
   sources (and the Zone step key, :zone-step)."
  (into [:clock] pulses/sources))

(def ^:private rate-min -8.0)
(def ^:private rate-max 8.0)
(def ^:private offset-min -64.0)
(def ^:private offset-max 64.0)

(def ^:private source-words
  (dissoc modulators/source-labels :own))

(def settings
  "The steps' settings the window's toolbar sets, as param specs: Rate and
   Offset numbers in their ranges, Step on, Count from and Restart on
   choices."
  [{:key :rate :label "Rate" :type :float :min rate-min :max rate-max :default (:rate defaults)}
   {:key :step-on :label "Step on" :type :choice :choices step-sources
    :labels (assoc source-words :clock "The beat") :default (:step-on defaults)}
   {:key :offset :label "Offset" :type :float :min offset-min :max offset-max :default (:offset defaults)}
   {:key :clock :label "Count from" :type :choice :choices [:cue :global]
    :labels {:cue "the cue's start" :global "the show's beats"} :default (:clock defaults)}
   {:key :restart-on :label "Restart on" :type :choice :choices (into [:own] pulses/sources)
    :labels (assoc source-words :own "No") :default (:restart-on defaults)}])

(defn read-setting
  "What setting k (a key of settings) takes from v: a number finite and
   clamped to its range, a choice one of its choices; nil when v gives
   none, or k is no setting."
  [k v]
  (when-let [{:keys [type min max choices]} (u/seek #(= k (:key %)) settings)]
    (case type
      :float (when-let [x (cue-timing/finite v)] (Math/clamp (double x) (double min) (double max)))
      :choice (when (some #{v} choices) v))))

(defn grid-steps
  "The steps of ts (or of a step grid's params): its :steps when they are a
   vector of steps, else none. A step that isn't a collection of refs is a
   rest."
  [ts]
  (let [steps (:steps ts)]
    (if (sequential? steps) steps [])))

(defn in-row-order
  "The refs of refs that are rows, in the order of rows."
  [rows refs]
  (let [lit (set refs)]
    (filterv lit rows)))

(defn step-on
  "What ts steps on: its :step-on when that is a keyword (a pulse source or
   :clock), else :clock. A hand-edited file can hold text or a number there."
  [ts]
  (let [s (:step-on ts)]
    (if (keyword? s) s (:step-on defaults))))

(defn rate
  "The steps' :rate as a double clamped to Rate's range (settings),
   defaults' when it isn't a finite number."
  ^double [ts]
  (cue-timing/finite-in (:rate ts) rate-min rate-max (:rate defaults)))

(defn offset
  "The steps' :offset as a double clamped to Offset's range (settings),
   defaults' when it isn't a finite number."
  ^double [ts]
  (cue-timing/finite-in (:offset ts) offset-min offset-max (:offset defaults)))

(defn step-index
  "The step at t: ⌊offset + rate·t + 1e-9⌋ (vibe Phase 8: the allowance
   keeps a Step's 2.9999999999 on step 3). Negative for a backwards rate
   before t's start."
  ^long [offset rate t]
  (long (Math/floor (+ (double offset) (* (double rate) (double t)) 1e-9))))

(defn ring-index
  "Which of n places step is at along path: :loop goes round (step mod n),
   :bounce goes there and back (m = step mod (2n − 2), then m, or 2n − 2 − m
   past the end). One place, or none: 0."
  ^long [step n path]
  (let [n (long n)
        step (long step)]
    (cond
      (<= n 1) 0
      (= :bounce path) (let [span (- (* 2 n) 2)
                             m (mod step span)]
                         (if (< m n) m (- span m)))
      :else (mod step n))))

(defn scatter-index
  "Random's place for step of n: a golden-ratio walk that never repeats for 3
   or more and floors a negative step; for 2 (step + seed) mod 2; for 1, 0."
  ^long [step n seed]
  (let [n (long n)
        k (+ (long step) (long seed))]
    (cond
      (<= n 1) 0
      (= 2 n) (mod k 2)
      :else (pulses/step-index :scatter n k))))

(defn step-t
  "What a step counts at ctx {:beats {:cue :global} :pulses}: the beats of
   its :clock (the cue's unless :global; since :restart-on's newest press),
   or a pulse source's press count. A missing or bad number reads 0."
  ^double [params {:keys [beats pulses]}]
  (let [source (step-on params)]
    (if (= :clock source)
      (let [base (cue-timing/finite-or (get beats (if (= :global (:clock params)) :global :cue)) 0.0)
            restart (:restart-on params)]
        (if (and restart (not= :own restart))
          (double (:effective-beats (pulses/rebase {:effective-beats base :pulses pulses} restart true)))
          base))
      (cue-timing/finite-or (get-in pulses [source :count]) 0.0))))

(defn step
  "The step ts is at, at ctx {:beats {:cue :global} :pulses}: unbounded,
   negative for a backwards rate; target-at wraps it."
  ^long [ts ctx]
  (step-index (offset ts) (rate ts) (step-t ts ctx)))

(defn sources
  "The pulse sources ts listens to: its Step on when that is a press, else
   its Restart on when that is one; #{} on the beat alone."
  [ts]
  (let [s (step-on ts)
        restart (:restart-on ts)]
    (cond
      (not= :clock s) #{s}
      (and (keyword? restart) (not= :own restart)) #{restart}
      :else #{})))

(defn- clamp-width
  ^long [width n]
  (let [n (long n)]
    (max 1 (min n (long (cue-timing/finite-in width 1.0 (double (max 1 n)) 1.0))))))

(defn- window
  [l start width]
  (let [n (count l)]
    (into #{} (map #(nth l (mod (+ (long start) (long %)) n))) (range width))))

(defn lit-set
  "The places of lane l lit at step for Alternate, Chase, Ping-pong or
   Random (by params' :width, :path, :seed); one place lights on every step,
   no place or another style nothing."
  [style params l step]
  (let [n (count l)
        width (clamp-width (:width params) n)]
    (if (zero? n)
      #{}
      (case style
        :alternate (into #{} (keep-indexed (fn [i r] (when (= (mod i 2) (mod step 2)) r))) l)
        (:chase :ping-pong) (let [path (if (= :ping-pong style) :bounce (:path params))]
                              (if (= :bounce path)
                                (let [start (ring-index step (inc (- n width)) :bounce)]
                                  (into #{} (subvec l start (+ start width))))
                                (window l (ring-index step n :loop) width)))
        :random (window l (scatter-index step n (long (cue-timing/finite-or (:seed params) 0.0))) width)
        #{}))))

(defn center-out
  "n steps over rows from the middle out: the middle row (the middle two
   with an even count), then the pair one further out, and so on, then the
   middle again."
  [rows n]
  (let [c (count rows)]
    (if (zero? c)
      (vec (repeat n []))
      (let [lo (quot (dec c) 2)
            hi (quot c 2)
            rings (vec (for [i (range (inc lo))]
                         (in-row-order rows [(nth rows (- lo i)) (nth rows (+ hi i))])))]
        (mapv #(nth rings (mod % (count rings))) (range n))))))

(defn fill
  "ts with n steps (1 to 64) of style over its rows, each in row order: a
   lit style's lit-set, Center-out or All on; any other style gives rests."
  [ts style n]
  (let [rs (targets/steps-rows ts)
        n (max min-length (min max-length (long n)))]
    (assoc ts :steps
           (case style
             :center-out (center-out rs n)
             :all-on (vec (repeat n rs))
             (mapv #(in-row-order rs (lit-set style ts rs %)) (range n))))))

(defn- step-targets
  [rows steps]
  (let [rs (set (targets/steps-rows {:rows rows}))]
    (mapv (fn [s]
            (if-let [t (targets/normalize-target (when (sequential? s) (filter rs s)))]
              t
              targets/rest-step))
          (grid-steps {:steps steps}))))

(def ^:private cache-size 16)

(defonce ^:private !cache
  (atom []))

(defn- cached-targets
  [{:keys [rows steps]}]
  (if-let [[_ _ result] (u/seek #(and (identical? steps (nth % 0)) (identical? rows (nth % 1))) @!cache)]
    result
    (let [result (step-targets rows steps)]
      (swap! !cache #(into [[steps rows result]] (take (dec cache-size)) %))
      result)))

(defn target-at
  "The cue's own target at step k of ts, wrapped: the normal target of the
   rows lit there, else targets/rest-step (a rest, or no steps). Worked out
   once while ts's :rows and :steps are identical?."
  [ts k]
  (let [ts-targets (cached-targets ts)
        n (count ts-targets)]
    (if (zero? n)
      targets/rest-step
      (nth ts-targets (mod (long k) n)))))

(def ^:private press-words
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "vibe change" :any "HIT, ACCENT or FLASH" :cue "cue start"
   :zone-step "Zone step"})

(defn rate-text
  "How fast params step: \"2 a beat\", \"1 every 2 beats\", \"on each HIT\",
   \"still\", \", backwards\" after a negative rate."
  [params]
  (let [r (rate params)
        a (Math/abs r)
        s (step-on params)]
    (cond
      (zero? a) "still"
      (not= :clock s) (str (if (== 1.0 a) "on each " (str (phrases/number-text a) " on each "))
                           (get press-words s (name s))
                           (when (neg? r) ", backwards"))
      :else (str (if (and (< a 1.0) (== (/ 1.0 a) (Math/rint (/ 1.0 a))))
                   (str "1 every " (phrases/number-text (/ 1.0 a)) " beats")
                   (str (phrases/number-text a) " a beat"))
                 (when (neg? r) ", backwards")))))

(defn describe
  "ts in one line: \"Steps · 8 · Left Right · 2 a beat\"."
  [ts names]
  (let [rs (targets/steps-rows ts)]
    (str "Steps · " (count (grid-steps ts))
         " · " (if (seq rs) (str/join " " (map #(targets/ref-name names %) rs)) "no rows")
         " · " (rate-text ts))))

(defn- zone-step-learned?
  [state]
  (boolean (some #(= :zone-step (:type %)) (vals (get-in state [:config :input :trigger-map])))))

(defn- e-lasers
  [state]
  (rig/e-order (rig/rig-inputs state)))

(defn- routing-now
  [state]
  (rig/routing (rig/routing-inputs state)))

(defn warnings
  "[{:level :text} …] the steps window should show about ts, worst first: no
   row, a row whose group is gone, a row reaching no laser, an unlearned Zone
   step key."
  [state ts names]
  (let [rs (targets/steps-rows ts)
        known (filterv #(rig/known-ref? state %) rs)
        routing (routing-now state)
        dark (when (seq (e-lasers state)) (filter #(empty? (rig/resolve-ref routing %)) known))
        say (fn [ref] (targets/ref-name names ref))]
    (vec (concat
          (when (empty? known)
            [{:level :error :text "These steps need a row (they have none)"}])
          (for [ref (remove #(rig/known-ref? state %) rs)]
            {:level :warn :text (str "These steps list " (str/replace (say ref) #" \(missing\)$" "") ", which no longer exists")})
          (for [ref dark]
            {:level :warn :text (str "These steps: " (say ref) " has no laser, so the picture vanishes on that step")})
          (when (and (some #{:zone-step} [(:step-on ts) (:restart-on ts)]) (not (zone-step-learned? state)))
            [{:level :info :text "These steps step on the Zone step key, which has no key yet"}])))))

(defn- laser-count
  [n]
  (str n (if (= 1 n) " laser" " lasers")))

(defn- entry-text
  [state one? [id region]]
  (let [n (rig/projector-name state id)]
    (case region
      :L (if one? "its left half" (str "the left half of " n))
      :R (if one? "its right half" (str "the right half of " n))
      (if one? "all of it" n))))

(defn fold-text
  "How ts's rows fold onto state's rig, the steps window's ⓘ line: \"This
   rig (3 lasers): Left is Laser 1 and the left half of Laser 2; …\"."
  [state ts names]
  (let [e (e-lasers state)
        n (count e)
        one? (= 1 n)
        routing (routing-now state)
        l (filterv #(rig/known-ref? state %) (targets/steps-rows ts))
        reaches (fn [ref]
                  (let [entries (into [] (comp (map #(subvec (vec %) 0 2)) (distinct) (map #(entry-text state one? %)))
                                      (rig/resolve-ref routing ref))]
                    (if (seq entries) (u/and-list entries) "nothing")))]
    (if (zero? n)
      "No laser is on, so these steps have nowhere to send anything."
      (str "This rig (" (laser-count n) "): "
           (str/join (if one? ", " "; ")
                     (map (fn [ref]
                            (str (targets/ref-name names ref) (when (= ref (first l)) " is") " " (reaches ref)))
                          l))
           "."))))
