(ns laser-show.timeline.param-recording
  "Recording parameter moves (C-4.6 of docs/RECORDED_SHOWS.md), Automation
   Arm as touch: while on, a hand move of a show effect's number parameter is
   a touch, playing over its automation while open and, during a pass,
   recording [beat v] runs that replace its envelope or curve over their spans
   (pass-writes). Pure; the show clock runs touch-step."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.state.history :as history]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))

(defn- top-level-effects
  [fxs]
  (filter #(and (map? %) (some? (:id %)) (not (chains/group? %))) fxs))

(defn- show-effects
  [cue]
  (concat (mapcat (comp top-level-effects :effects) (:items cue))
          (map :effect (vals (model/track-effect-owners (:tracks cue))))))

(defn- hand-values
  [cue]
  (reduce (fn [acc fx]
            (reduce-kv (fn [acc k spec]
                         (let [v (automation/static-value fx k spec)]
                           (if (number? v)
                             (-> acc
                                 (assoc-in [:values [(:id fx) k]] v)
                                 (assoc-in [:specs [(:id fx) k]] spec))
                             acc)))
                       acc
                       (effects/number-specs (:effect-id fx))))
          {:values {} :specs {}}
          (show-effects cue)))

(defn recorded-effects
  "#{effect-id} of show cue's effects Automation Arm records: every clip's
   top-level effect and every track's and folder's, with a number parameter."
  [cue]
  (into #{} (comp (filter #(seq (effects/number-specs (:effect-id %)))) (map :id)) (show-effects cue)))

(defn arm-on?
  "Does state record parameter moves now: Automation Arm on, and a
   recording session that hasn't been asked to stop?"
  [state]
  (let [sess (get-in state [:recording :session])]
    (boolean (and (true? (get-in state [:recording :settings :automation-arm?]))
                  sess (nil? (:stop sess))))))

(defn records?
  "Does a hand edit of effect instance e in show show-id record (and so
   not override, C-4.3): arm-on?, the session recording show-id, and e one
   of recorded-effects?"
  [state show-id e]
  (boolean (and (arm-on? state)
                (= show-id (get-in state [:recording :session :show-id]))
                (contains? (recorded-effects (shows/show-at state show-id)) e))))

(defn mark-hand-moves
  "state with ks of effect e marked moved by hand in its session ([:recording
   :session :hand] {[e k] {:n :gesture}}); touch-step opens a touch only on a
   new mark, so an Undo or Redo records nothing."
  [state e ks gesture]
  (reduce (fn [s k]
            (update-in s [:recording :session :hand [e k]]
                       (fn [m] {:n (inc (long (:n m 0))) :gesture gesture})))
          state
          ks))

(defn- touched-of
  [touches]
  (not-empty (reduce (fn [acc [e k]] (update acc e (fnil conj #{}) k)) {} (keys touches))))

(defn- add-point
  [runs ek b u from]
  (let [rs (get runs ek [])
        r (peek rs)]
    (assoc runs ek (if (and r (:open? r))
                     (conj (pop rs) (update r :points conj [(double b) (double u)]))
                     (conj rs {:from from :points [[(double b) (double u)]] :open? true})))))

(defn- close-run
  [runs ek]
  (let [rs (get runs ek)
        r (peek rs)]
    (if (and r (:open? r)) (assoc runs ek (conj (pop rs) (assoc r :open? false))) runs)))

(defn- sampled
  [runs ek touch b u start]
  (let [r (peek (get runs ek))]
    (if (and (some? start) (not (:new? touch)) (not (and r (:open? r))) (< (double start) (double b)))
      (-> runs
          (add-point ek start (:u touch) (:from touch))
          (add-point ek b u (:from touch)))
      (add-point runs ek b u (:from touch)))))

(defn- drop-open-run
  [runs ek]
  (let [rs (get runs ek)
        r (peek rs)]
    (cond
      (not (and r (:open? r))) runs
      (= 1 (count rs)) (dissoc runs ek)
      :else (assoc runs ek (pop rs)))))

(defn touch-step
  "prec one tick on: a new hand mark opens a touch, kept while its press is
   open; during a pass each touch tick adds [pos v] to its run, ended,
   aborted or undone runs closed or dropped; prec itself when nothing moved."
  [prec cue hand history pos start]
  (let [undone (:undone history)
        prec (if (and (some? undone) (not= undone (:undone prec)))
               (let [moves (:moves undone)
                     left (reduce dissoc (:touches prec) moves)]
                 (assoc prec :undone undone
                        :runs (reduce dissoc (:runs prec) moves)
                        :touches left
                        :touched (touched-of left)))
               prec)
        touches (:touches prec)]
    (if (and (identical? cue (:cue prec)) (identical? hand (:hand prec)) (empty? touches))
      prec
      (let [same? (identical? cue (:cue prec))
            {:keys [values specs]} (cond same? prec (nil? cue) {} :else (hand-values cue))
            old (:values prec)
            seen (:hand prec)
            g (history/gesture-id history)
            aborted (:aborted-gesture history)
            moved (when (and (some? cue) (not (identical? hand seen)))
                    (into {} (filter (fn [[ek m]] (and (not= m (get seen ek)) (contains? values ek)))) hand))
            u-of (fn [ek] (curves/unscaled (get values ek) (get specs ek)))
            kept (into {} (filter (fn [[ek t]] (and (some? cue) (some? (:gesture t)) (= g (:gesture t))
                                                   (contains? values ek)
                                                   (let [m (get moved ek)] (or (nil? m) (= (:gesture m) (:gesture t)))))))
                       touches)
            ended (into {} (remove (fn [[ek _]] (contains? kept ek))) touches)
            started (into {} (comp (remove (fn [[ek _]] (contains? kept ek)))
                                   (map (fn [[ek m]] [ek {:gesture (:gesture m) :from (get old ek (get values ek)) :new? true :u (u-of ek)}])))
                          moved)
            open? (and (some? pos) (some? start))
            runs (if open?
                   (as-> (:runs prec) rs
                     (reduce-kv (fn [rs ek t]
                                  (if (and (some? aborted) (= aborted (:gesture t)))
                                    (drop-open-run rs ek)
                                    (close-run (add-point rs ek pos (:u t) (:from t)) ek)))
                                rs ended)
                     (reduce-kv (fn [rs ek t] (sampled rs ek t pos (u-of ek) start)) rs kept)
                     (reduce-kv (fn [rs ek t] (cond-> (sampled rs ek t pos (:u t) start)
                                                (nil? (:gesture t)) (close-run ek)))
                                rs started))
                   (:runs prec))
            touches' (into (into {} (map (fn [[ek t]] [ek (assoc t :u (u-of ek))])) kept)
                           (comp (filter (fn [[_ t]] (some? (:gesture t)))) (map (fn [[ek t]] [ek (dissoc t :new?)])))
                           started)]
        (cond-> (assoc prec :cue cue :hand hand :values values :specs specs :touches touches' :runs runs)
          (not= (set (keys touches)) (set (keys touches'))) (assoc :touched (touched-of touches')))))))

(defn touched
  "{effect-id #{key}} of prec's open touches (touch-step), whose hand
   values play over their automation (the render's :automation-touch),
   or nil."
  [prec]
  (:touched prec))

(defn closed-runs
  "prec's runs (touch-step) as a pass ending at show beat end keeps them:
   each cut at end, an open one ending with its last value at end, none
   left open; {} for none."
  [prec end]
  (let [end (double end)]
    (reduce-kv (fn [acc ek rs]
                 (let [rs' (into []
                                 (keep (fn [{:keys [points open?] :as r}]
                                         (let [pts (filterv #(<= (double (nth % 0)) end) points)
                                               last-pt (peek pts)]
                                           (when last-pt
                                             (assoc r :open? false
                                                    :points (if (and open? (< (double (nth last-pt 0)) end))
                                                              (conj pts [end (double (nth last-pt 1))])
                                                              pts))))))
                                 rs)]
                   (cond-> acc (seq rs') (assoc ek rs'))))
               {}
               (:runs prec))))

(defn- clip-of
  [cue e]
  (u/seek #(some (fn [fx] (= e (:id fx))) (top-level-effects (:effects %))) (:items cue)))

(defn- curve-track
  [cue e k]
  (let [param {:effect e :key k}]
    (when (some #(and (= param (:param %)) (seq (:points %))) (:items cue))
      (:id (model/curve-track-of cue param)))))

(defn- cut-to
  [pts lo hi]
  (let [lo (double lo)
        hi (double hi)
        inside (filterv #(<= lo (double (nth % 0)) hi) pts)
        b0 (double (nth (first pts) 0))
        b1 (double (nth (peek pts) 0))]
    (cond-> []
      (and (< b0 lo) (or (empty? inside) (< lo (double (nth (first inside) 0))))) (conj [lo (curves/value-at pts lo)])
      true (into inside)
      (and (> b1 hi) (or (empty? inside) (< (double (nth (peek inside) 0)) hi))) (conj [hi (curves/value-at pts hi)]))))

(defn- own-points
  [pts origin]
  (mapv (fn [[b v]] [(- (double b) (double origin)) (double v)]) pts))

(defn- run-edit
  [op origin span pts [w0 w1]]
  (let [own (own-points pts origin)
        lo (max (double (nth span 0)) (double w0))
        hi (min (double (nth span 1)) (double w1))]
    (cond
      (= 1 (count own)) (let [[b :as p] (first own)]
                          (when (<= lo (double b) hi) (assoc op :edit :add :point p)))
      (< lo hi) (assoc op :edit :replace :span [lo hi] :points (cut-to own lo hi)))))

(defn- run-edits
  [cue lane pts window]
  (into []
        (keep (fn [{:keys [op origin span]}] (run-edit op origin span pts window)))
        (automation/lane-targets cue lane (nth (first pts) 0) (nth (peek pts) 0))))

(defn- curve-claims
  [cue lane s e]
  (let [items (vec (sort-by takes/start-of (filter #(and (= lane (:track-id %)) (nil? (:take-id %)) (seq (:points %)))
                                                   (:items cue))))
        n (count items)
        s (double s)
        e (double e)]
    (into []
          (keep-indexed
           (fn [i it]
             (let [lo (if (zero? i) Double/NEGATIVE_INFINITY (takes/start-of it))
                   hi (if (< (inc i) n) (takes/start-of (items (inc i))) Double/POSITIVE_INFINITY)
                   a (max s lo)
                   b (min e hi)]
               (when (if (== s e) (and (<= lo s) (< s hi)) (< a b))
                 {:item it :span [a b]}))))
          items)))

(defn- curve-run-ops
  [cue lane pts]
  (reduce (fn [[extends edits] {:keys [item span]}]
            (let [[a b] span
                  start (takes/start-of item)
                  origin (if (< a start) a (takes/origin item))
                  op {:op :set-automation-points :clip-id (:id item)}
                  edit (run-edit op origin [(- a origin) (- b origin)] pts [0.0 Double/POSITIVE_INFINITY])]
              [(cond-> extends
                 (or (< a start) (> b (takes/end-of item))) (conj {:op :extend-curve :clip-id (:id item) :start a :end b}))
               (cond-> edits edit (conj edit))]))
          [[] []]
          (curve-claims cue lane (nth (first pts) 0) (nth (peek pts) 0))))

(defn- drawn
  [op own [w0 w1] from-u]
  (let [lo (max (double (nth (first own) 0)) (double w0))
        hi (min (double (nth (peek own) 0)) (double w1))]
    (when (<= lo hi)
      (let [cut (if (< lo hi) (cut-to own lo hi) (filterv #(== lo (double (nth % 0))) own))
            start? (>= (double (nth (first own) 0)) (double w0))]
        (assoc op :edit :draw :points (cond->> cut start? (into [[lo from-u]])))))))

(defn pass-writes
  "The model ops that write a pass's runs into show cue, thinned: each
   replaces its parameter's points over its span, a new curve added first;
   [] for nothing to write."
  [cue runs mint]
  (let [owners (model/track-effect-owners (:tracks cue))
        unbounded [0.0 Double/POSITIVE_INFINITY]
        [adds edits]
        (reduce-kv
         (fn [[adds edits] [e k] rs]
           (let [clip (clip-of cue e)
                 {fx :effect env-spec :spec} (when clip (automation/envelope-of cue (:id clip) e k))
                 owner (get owners e)
                 spec (if clip env-spec (model/curve-param-spec owners {:effect e :key k}))
                 rs (keep (fn [r] (when (seq (:points r)) (assoc r :points (replay/thin (:points r) replay/thin-epsilon)))) rs)
                 from-u (fn [r] (curves/unscaled (:from r) spec))]
             (cond
               (or (nil? spec) (empty? rs)) [adds edits]

               clip
               (let [lane (automation/envelope-lane (:id clip) e k)
                     window (automation/envelope-window clip)
                     [r & more] rs
                     first-edits (if (empty? (get-in fx [:automation k]))
                                   (let [{:keys [op origin]} (automation/lane-target cue lane nil)]
                                     (into [] (keep identity) [(drawn op (own-points (:points r) origin) window (from-u r))]))
                                   (run-edits cue lane (:points r) window))]
                 [adds (-> edits (into first-edits) (into (mapcat #(run-edits cue lane (:points %) window)) more))])

               :else
               (if-let [lane (curve-track cue e k)]
                 (let [[extends curve-edits] (reduce (fn [[xs es] r] (let [[x ed] (curve-run-ops cue lane (:points r))] [(into xs x) (into es ed)]))
                                                     [[] []] rs)]
                   [(into adds extends) (into edits curve-edits)])
                 (let [[r & more] rs
                       clip-id (mint)
                       op {:op :set-automation-points :clip-id clip-id}]
                   [(conj adds {:op :add-param-curve :owner-id (:track-id owner) :effect-instance-id e :param-key k
                                :value (:from r) :track-id (mint) :clip-id clip-id})
                    (-> edits
                        (into (keep identity) [(drawn op (:points r) unbounded (from-u r))])
                        (into (keep (fn [{:keys [points]}]
                                      (run-edit op 0.0 [(nth (first points) 0) (nth (peek points) 0)] points unbounded)))
                              more))])))))
         [[] []]
         runs)]
    (cond-> adds (seq edits) (conj {:op :edit-automation :edits edits}))))
