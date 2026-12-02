(ns laser-show.test-support.walk
  "What the seeded walks share (agent practices 08 §4, §5): their seeds
   from the environment, ids that come out the same every run, and one
   shrinker for a failure.

   A walk records the steps it took. Replaying a list of them on a new
   world says whether it still fails, so shrink cuts the failing list down
   without test.check: to the steps up to the failure, then by taking out
   chunks, halves first, then quarters and so on to single steps, keeping
   each cut that still fails. A step that names something a cut took out is
   replayed as it is: the handlers ignore what isn't there."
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
  "A stand-in for random-uuid (with-redefs) whose nth call gives the same
   id every run, of random-uuid's version and variant: a walk's maps keyed
   by ids then iterate in the same order, so a seed is the same walk each
   time, and so is a replay."
  []
  (let [n (atom 0)]
    (fn [] (UUID. (bit-or 0x4000 (bit-shift-left (long (swap! n inc)) 16)) (bit-or Long/MIN_VALUE 0x5eed)))))

(defn shrink
  "{:steps :failure :replayed}: a shorter list of steps, in their order,
   that still fails, and its failure. replay is (fn [steps] failure-or-nil);
   a failure with :step, the index of the step that broke, drops the steps
   after it. A cut counts only when (same? first-failure its-failure), by
   default any failure does. Stops once budget steps were replayed (default
   60,000), with the shortest list so far. :failure nil: steps didn't fail
   when replayed, and come back as they are."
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
