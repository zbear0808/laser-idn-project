(ns laser-show.test-support.walk
  "What the seeded walks share: seeds from the environment, ids the same every
   run, and one shrinker (no test.check): cut the failing steps to the failure,
   then remove chunks, halves first, keeping each cut that still fails."
  (:import [java.util UUID]))

(defn seeds
  "The seeds a walk runs: <area>_SEED=<seed> for one, <area>_SEEDS=<n> for 1
   to n, else defaults."
  [area defaults]
  (let [one (System/getenv (str area "_SEED"))
        n (System/getenv (str area "_SEEDS"))]
    (cond
      one [(parse-long one)]
      n (range 1 (inc (parse-long n)))
      :else defaults)))

(defn counting-uuids
  "A random-uuid stand-in (with-redefs) whose nth call gives the same id every
   run, so a seed's walk and its replay iterate maps in one order."
  []
  (let [n (atom 0)]
    (fn [] (UUID. (bit-or 0x4000 (bit-shift-left (long (swap! n inc)) 16)) (bit-or Long/MIN_VALUE 0x5eed)))))

(defn shrink
  "{:steps :failure :replayed}: a shorter list of steps that still fails
   ((replay steps) → failure or nil, same? by default any), within budget
   replays (60,000); :failure nil when the steps don't fail again."
  ([steps replay] (shrink steps replay {}))
  ([steps replay {:keys [same? budget] :or {same? (fn [_ _] true) budget 60000}}]
   (let [cut (fn [steps f] (if (:step f) (subvec steps 0 (min (count steps) (inc (:step f)))) steps))
         f0 (replay (vec steps))
         try-without (fn [steps size spent]
                       (reduce (fn [spent i]
                                 (let [cand (into (subvec steps 0 i) (subvec steps (min (count steps) (+ i size))))
                                       f (when (< spent budget) (replay cand))
                                       spent (+ spent (count cand))]
                                   (cond
                                     (and f (same? f0 f)) (reduced {:steps (cut cand f) :failure f :spent spent})
                                     (>= spent budget) (reduced spent)
                                     :else spent)))
                               spent
                               (range 0 (count steps) size)))]
     (if-not f0
       {:steps (vec steps) :failure nil :replayed (count steps)}
       (loop [steps (cut (vec steps) f0) failure f0 n 2 spent 0]
         (let [len (count steps)
               result (when (and (> len 1) (< spent budget))
                        (try-without steps (quot (+ len n -1) n) spent))]
           (cond
             (map? result) (recur (:steps result) (:failure result) (max 2 (dec n)) (:spent result))
             (and (number? result) (< n len) (< result budget)) (recur steps failure (min len (* 2 n)) result)
             :else {:steps steps :failure failure :replayed (if (number? result) result spent)})))))))
