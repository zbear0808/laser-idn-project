(ns laser-show.output.recording-driver
  "A driver for tests that records every call made to it
   (plans/2026-11-19-output-drivers/02@639000ae D1). Not a -test namespace: tests
   require it.")

(defn- answers
  [ready]
  (if (fn? ready)
    ready
    (let [left (atom (seq ready))]
      (fn []
        (let [[old _] (swap-vals! left next)]
          (if old (boolean (first old)) true))))))

(defn- fail!
  [fail? kind i]
  (when-let [failed (and fail? (fail? i))]
    (throw (ex-info (str "test: " kind " " i " failed") (if (map? failed) failed {})))))

(defn- conj-kept
  [v n x]
  (let [v (conj v x)
        c (count v)]
    (if (and n (> c (long n)))
      (into [] (subvec v (- c (long n))))
      v)))

(defn- of-session
  [session call]
  (with-meta call {:session (:session (meta session))}))

(defn recording-driver
  "{:driver d :calls :frames :threads}: d a valid driver recording each call
   (before it blocks or throws), with sessions numbered in metadata. opts
   script failures and blocks per call: :fail-open? :block-send-ms :ready :status :keep …"
  ([] (recording-driver {}))
  ([{:keys [id ready fail-open? block-open-ms on-open fail-send? block-send-ms fail-ready?
            block-close-ms result status]
     keep-n :keep
     :or {id :test/recording}}]
   {:pre [(or (nil? keep-n) (pos-int? keep-n))]}
   (let [calls (atom [])
         frames (atom [])
         threads (atom [])
         opens (atom -1)
         sends (atom -1)
         readies (atom -1)
         ready-fn (when ready (answers ready))
         record! (fn [call]
                   (swap! threads conj [(first call) (.getName (Thread/currentThread))])
                   (swap! calls conj call))]
     {:calls calls
      :frames frames
      :threads threads
      :driver (cond-> {:id id
                       :name "Recording driver"
                       :transport :other
                       :fields []
                       :open (fn [config ctx]
                               (let [i (swap! opens inc)]
                                 (record! (with-meta [:open config ctx] {:session i}))
                                 (when-let [ms (and block-open-ms (block-open-ms i))]
                                   (Thread/sleep (long ms)))
                                 (when on-open
                                   (on-open i config ctx))
                                 (fail! fail-open? "open" i)
                                 (with-meta {:config config} {:session i})))
                       :send-frame! (fn [session frame]
                                      (let [i (swap! sends inc)]
                                        (swap! frames conj-kept keep-n frame)
                                        (record! (of-session session [:send (count frame)]))
                                        (when-let [ms (and block-send-ms (block-send-ms i))]
                                          (Thread/sleep (long ms)))
                                        (fail! fail-send? "send" i)
                                        (when result (result frame))))
                       :on-error (fn [session _throwable]
                                   (record! (of-session session [:on-error])))
                       :close! (fn [session]
                                 (record! (of-session session [:close]))
                                 (when block-close-ms
                                   (Thread/sleep (long block-close-ms))))}
                ready-fn (assoc :ready? (fn [session]
                                          (let [i (swap! readies inc)
                                                answer (boolean (ready-fn))]
                                            (record! (of-session session [:ready? answer]))
                                            (fail! fail-ready? "ready?" i)
                                            answer)))
                status (assoc :status (fn [session]
                                        (record! (of-session session [:status]))
                                        (status session))))})))
