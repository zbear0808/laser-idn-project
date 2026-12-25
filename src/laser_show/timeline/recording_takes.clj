(ns laser-show.timeline.recording-takes
  "A recorded pass made takes, pure: write-pass turns a pass into takes
   (pass-takes) in one change, capture-plan Capture's phrase; the editor
   draws a pass as it grows (draw-passes, pass-view-spans, fader-spans) by
   the same fold."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.param-recording :as param-recording]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.recording-capture :as capture]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]))

(def ^:private slot-roles (set/map-invert recording/fader-slots))

(def ^:private vibe-change-length 0.0625)

(defn- voice-name [entry cue]
  (let [[col row] (:slot entry)]
    (str (or (:vibe-name entry) "Vibe") " · " (u/cell-name (:name cue) col row))))

(defn- copyable?
  [cue]
  (and (map? cue) (not (recording/stage-effect-on? cue)) (not (cue-chains/timeline-cue? cue))))

(defn voice-clip
  "A voice clip of entry's cue from start to end, offset beats in, its items
   deep-copied at the cue's resolved target (C-2); nil when the cue can't be
   carried (copyable?)."
  [entry start end offset {:keys [session pass]}]
  (let [cue (:cue entry)]
    (when (copyable? cue)
      (let [origin (- (double start) (double offset))]
        (-> {:id (random-uuid) :type :group :enabled? true
             :name (voice-name entry cue)
             :items (:items (model/shift-nested-starts {:items (chains/deep-copy-items (vec (:items cue [])))} origin))
             :target (:target entry)
             :timeline/start (double start) :timeline/duration (- (double end) (double start))
             :recorded {:role (:role entry) :voice (:voice entry) :cell (:cell entry) :vibe (:vibe entry)
                        :session session :pass pass :allow-audience? (boolean (:allow-audience? entry))}}
            (takes/with-offset offset))))))

(defn- press-item [role start end press rec]
  {:id (random-uuid) :type :press :role role
   :timeline/start (double start)
   :timeline/duration (max takes/min-clip-length (- (double end) (double start)))
   :press press :recorded rec})

(defn- carry-of [sess]
  {:open (:open sess {}) :press (:open-press sess {}) :dark? (boolean (:dark? sess)) :look (:look sess {})})

(defn- apply-pre
  [carry {:keys [kind run role on?] :as e}]
  (case kind
    :voice-start (assoc-in carry [:open run] (dissoc e :seq :t))
    :voice-end (update carry :open dissoc run)
    :press (assoc-in carry [:press role] (select-keys e [:src :vibe]))
    :release (update carry :press dissoc role)
    :blackout (assoc carry :dark? (boolean on?))
    :fx-on (assoc-in carry [:look (:cell e)] (select-keys e [:by :chain :label :vibe :vibe-name]))
    :fx-off (update carry :look dissoc (:cell e))
    carry))

(defn- cause-beat
  ^double [stamps entry b]
  (double (or (get stamps (:cause entry)) b)))

(defn- look-change
  [beat {:keys [cell by chain label vibe vibe-name]}]
  {:beat (double beat) :on {cell {:name (:name chain) :items (:items chain) :label label}} :by by
   :vibe vibe :vibe-name vibe-name})

(defn- fold-start
  [carry s offsets]
  (let [s (double s)]
    {:voices (into {} (map (fn [[run entry]] [run {:entry entry :start s :offset (double (get offsets run 0.0))}])) (:open carry))
     :presses (update-vals (:press carry) #(assoc (select-keys % [:src :vibe]) :start s :continued? true))
     :dark (when (:dark? carry) s)
     :ended {}
     :look (:look carry)}))

(defn- fold-close-voice
  [acc run end emit]
  (if-let [{:keys [entry start] :as v} (get-in acc [:voices run])]
    (-> (cond-> acc (> (double end) (double start)) (emit {:piece :voice :voice v :end (double end)}))
        (update :voices dissoc run)
        (assoc-in [:ended (:voice entry)] (max (double start) (double end))))
    acc))

(defn- fold-close-press
  [acc role end emit]
  (if-let [p (get-in acc [:presses role])]
    (-> (emit acc (assoc p :piece :press :role role :end (double end)))
        (update :presses dissoc role))
    acc))

(defn- fold-entry
  [acc stamps {:keys [kind role run on? cell] :as entry} b emit]
  (let [b (double b)]
    (case kind
      :press (-> (fold-close-press acc role b emit)
                 (assoc-in [:presses role] {:start b :src (:src entry) :vibe (:vibe entry)}))
      :release (fold-close-press acc role b emit)
      :voice-start (if (contains? (:voices acc) run)
                     acc
                     (let [start (cause-beat stamps entry b)
                           floor (get-in acc [:ended (:voice entry)])]
                       (assoc-in acc [:voices run] {:entry (dissoc entry :seq :t)
                                                    :start (if (and floor (< start (double floor))) (double floor) start)
                                                    :offset 0.0})))
      :voice-end (fold-close-voice acc run b emit)
      :vibe-change (emit acc {:piece :vibe-change :start b :entry entry})
      :blackout (if on?
                  (cond-> acc (nil? (:dark acc)) (assoc :dark b))
                  (if-let [d (:dark acc)]
                    (cond-> (assoc acc :dark nil)
                      (> b (double d)) (emit {:piece :blackout :start (double d) :end b}))
                    acc))
      :fx-on (-> (emit acc {:piece :look :beat (cause-beat stamps entry b) :entry entry :on? true})
                 (assoc-in [:look cell] (select-keys entry [:by :chain :label :vibe :vibe-name])))
      :fx-off (-> (emit acc {:piece :look :beat (cause-beat stamps entry b) :entry entry :on? false})
                  (update :look dissoc cell))
      acc)))

(defn- fold-close
  [acc end emit]
  (let [end (double end)
        acc (reduce #(fold-close-voice %1 %2 end emit) acc (keys (:voices acc)))
        acc (reduce #(fold-close-press %1 %2 end emit) acc (keys (:presses acc)))]
    (if-let [d (:dark acc)]
      (cond-> acc (> end (double d)) (emit {:piece :blackout :start (double d) :end end}))
      acc)))

(defn- fold-carry
  [acc]
  {:open (update-vals (:voices acc) :entry)
   :press (update-vals (:presses acc) #(select-keys % [:src :vibe]))
   :dark? (some? (:dark acc))
   :look (:look acc)})

(defn- take-piece
  [acc {:keys [piece role start end src vibe continued? entry beat on? voice]} rec]
  (case piece
    :voice (let [{:keys [entry start offset]} voice]
             (if-let [item (voice-clip entry start end offset rec)]
               (update acc :items conj [(:role entry) item])
               (update acc :skipped inc)))
    :press (update acc :items conj [role (press-item role start end
                                                     (assoc (if continued? {:continued? true} {:vibe vibe}) :src (or src :input))
                                                     rec)])
    :vibe-change (update acc :items conj
                         [:vibe (press-item :vibe start (+ (double start) vibe-change-length)
                                            (cond-> {:to (:to entry) :from (:from entry) :src (:src entry)}
                                              (false? (:pulse? entry)) (assoc :pulse? false))
                                            rec)])
    :blackout (update acc :items conj [:blackout {:id (random-uuid) :type :blackout
                                                  :timeline/start (double start)
                                                  :timeline/duration (- (double end) (double start))
                                                  :recorded rec}])
    :look (update acc :changes conj (if on? (look-change beat entry) {:beat beat :off #{(:cell entry)}}))))

(defn pass-takes
  "{:by-role {role [item …]} :carry :skipped} of one pass: the carry and its
   entries in seq order cut at its end, look cells as :fx items, fader samples
   as :automation items, by the fold the overlay draws too (fold-entry)."
  [sess log report]
  (let [{:keys [stamps offsets pass] [s e] :span} report
        rec {:session (:session report) :pass pass}
        es (sort-by :seq (filter #(contains? stamps (:seq %)) log))
        carry (reduce apply-pre (carry-of sess) (filter #(nil? (get stamps (:seq %))) es))
        acc0 (assoc (fold-start carry s offsets)
                    :changes (mapv (fn [[cell e]] (look-change s (assoc e :cell cell))) (:look carry))
                    :items [] :skipped 0)
        emit #(take-piece %1 %2 rec)
        acc (reduce (fn [acc entry] (if-let [b (get stamps (:seq entry))] (fold-entry acc stamps entry b emit) acc)) acc0 es)
        carry' (fold-carry acc)
        acc (fold-close acc e emit)
        fx (replay/fx-items (sort-by :beat (:changes acc))
                            {:span [s e] :beat-offset (:beat-offset report) :session (:session report) :pass pass})
        curves (replay/automation-items (:samples report) {:span [s e] :session (:session report) :pass pass})
        acc (update acc :items #(into % (map (fn [item] [:fx item])) fx))]
    {:by-role (update-vals (group-by first (:items acc)) #(mapv second %))
     :master-curves curves
     :skipped (:skipped acc)
     :carry (set/rename-keys carry' {:press :open-press})}))

(defn- take-number [take]
  (when-let [[_ d] (and (string? (:name take)) (re-find #"^Take (\d+)$" (:name take)))]
    (parse-long d)))

(defn- take-plan
  [show track-ids start]
  (let [by-id (u/map-into :id (recording/leaf-tracks (:tracks show)))
        items (:items show [])
        reusable (u/map-into identity #(takes/reusable-take (:takes (by-id %)) items % start) track-ids)
        origins (into #{} (map #(select-keys (:recorded %) [:session :pass])) (vals reusable))]
    (if (and (seq track-ids) (every? :recorded (vals reusable)) (= 1 (count origins)))
      (into {} (map (fn [[t take]] [t {:id (:id take) :name (:name take)}])) reusable)
      (let [n (inc (long (reduce max 0 (keep take-number (mapcat #(:takes (by-id %)) track-ids)))))
            name (str "Take " n)]
        (into {} (map (fn [t] [t {:id (random-uuid) :name name}])) track-ids)))))

(defn- refresh-ids [item]
  (assoc item :id (random-uuid)))

(defn- pressed?
  [item]
  (and (takes/mark? item) (not (get-in item [:press :continued?]))))

(defn- lay-takes
  [show routes by-role [s e] {:keys [mode recorded quiet plan-of]}]
  (let [leaves (when show (recording/leaf-tracks (:tracks show)))
        leaf-ids (into #{} (map :id) leaves)
        track-index (into {} (map-indexed (fn [i t] [(:id t) i])) leaves)
        dropped (into [] (comp (filter (fn [[_ ts]] (not-any? leaf-ids ts))) (map key)) routes)
        per-track (reduce (fn [acc [role items]]
                            (let [ts (filter leaf-ids (get routes role))]
                              (reduce (fn [acc [i t]]
                                        (update acc t (fnil into []) (if (zero? (long i)) items (mapv refresh-ids items))))
                                      acc
                                      (map-indexed vector (sort-by #(get track-index %) ts)))))
                          {}
                          by-role)
        short? (< (- (double e) (double s)) takes/min-clip-length)
        per-track (if short? (u/filter-vals per-track #(some pressed? %)) per-track)
        take-end (if short? (Math/nextUp (double (+ (double s) takes/min-clip-length))) e)
        order (filterv #(contains? per-track %) (map :id leaves))
        plan (when show (plan-of show order))
        show' (when show
                (let [with-takes (reduce (fn [cue t]
                                           (model/apply-op cue {:op :add-take :track-id t
                                                                :take (merge (get plan t)
                                                                             {:span [s take-end] :mode mode :items (get per-track t)
                                                                              :recorded recorded :quiet quiet})}))
                                         show
                                         order)
                      shown (reduce #(model/apply-op %1 {:op :show-takes :track-id %2 :shown? true}) with-takes order)
                      len (:timeline/length shown)]
                  (if (and (number? len) (< (double len) (double e)))
                    (assoc shown :timeline/length (double e))
                    shown)))]
    {:show show' :order order :per-track per-track :plan plan :dropped dropped}))

(defn- quantize-op
  [show per-track grid span loop?]
  (let [lane-ids (into #{} (comp (mapcat val) (map :id)) per-track)]
    {:op :quantize
     :clip-ids (into lane-ids
                     (comp (filter #(contains? lane-ids (get-in % [:take/source :item-id]))) (map :id))
                     (:items show))
     :grid (double grid) :amount 1.0 :starts? true :ends? false
     :pass {:span span :loop? (boolean loop?)}}))

(defn- skipped-notice [skipped]
  (when (pos? (long skipped))
    (str skipped (if (= 1 skipped) " cue" " cues")
         " couldn't be copied (steps, a Reroute or a timeline); its presses are kept.")))

(defn- master-curve-ops
  [show curves routes s e]
  (let [s (double s) e (double e)]
    (into []
          (keep (fn [{:keys [slot points]}]
                  (when (and (contains? routes (slot-roles slot)) (seq points))
                    (let [abs-pts (mapv (fn [[b v]] [(+ s (double b)) (double v)]) points)
                          has? (seq (get-in show [:master :automation slot]))]
                      (if has?
                        {:op :set-master-envelope :slot slot :edit :replace :span [s e] :points abs-pts}
                        {:op :set-master-envelope :slot slot :edit :draw :points abs-pts})))))
          curves)))

(defn write-pass
  "{:state :label :quantize :notice} of the pass handler for report, pure: an
   add-take per recorded track, Master fader automation, and parameter moves,
   written once; nil when it changes nothing."
  [state report]
  (let [sess (recording/session state)
        n (:pass report)
        written (get-in state [:recording :written] #{})]
    (when (and sess (= (:session report) (:id sess)) (not (contains? written [(:id sess) n]))
               (= n (:next-pass sess 1)))
      (let [show-path (shows/show-path (:show-id sess))
            show (get-in state show-path)
            {:keys [by-role master-curves carry skipped]} (pass-takes sess (get-in state [:recording :log]) report)
            [s e] (:span report)
            {show' :show :keys [order per-track plan dropped]}
            (lay-takes show (:routes sess) by-role [s e]
                       {:mode (:mode sess) :quiet (recording/pass-quiet sess)
                        :recorded {:session (:id sess) :pass n :ended (:ended report)}
                        :plan-of #(take-plan %1 %2 s)})
            took? (boolean (and show' (not (identical? show show')) (seq order)))
            laid (if took? show' show)
            ops (when laid
                  (into (master-curve-ops laid master-curves (:routes sess) s e)
                        (param-recording/pass-writes laid (:param-runs report) random-uuid)))
            written-show (reduce model/apply-op laid ops)
            wrote? (boolean (and (seq ops) (not= laid written-show)))
            changed? (or took? wrote?)
            stamped (set (keys (:stamps report)))
            rec' (-> (:recording state)
                     (update :written (fnil conj #{}) [(:id sess) n])
                     (update :log (fn [log] (u/removev #(contains? stamped (:seq %)) log))))
            rec' (if (:last? report)
                   (assoc rec' :session nil :log [] :written #{} :capture-live nil)
                   (update rec' :session merge carry {:next-pass (inc (long n))}))
            state' (cond-> (assoc state :recording rec')
                     changed? (assoc-in show-path written-show))]
        {:state state'
         :label (cond took? (str "Record " (:name (get plan (first order))))
                      wrote? "Record Automation")
         :quantize (when (and took? (number? (:quantize sess)))
                     (quantize-op show' per-track (:quantize sess) [s e] (:loop? report)))
         :notice (not-empty (str/join " " (remove nil? [(when (seq dropped)
                                                          (str "Recorded nothing for " (str/join ", " (map #(recording/role-names % (name %)) dropped))
                                                               ": its track is gone."))
                                                        (skipped-notice skipped)])))}))))

(def ^:private span-lag
  (* recording/max-age-ms (/ 999.0 60000.0)))

(def ^:private span-long
  8.0)

(defn- sp-look-info
  [{:keys [chain label vibe-name]}]
  {:name (replay/fx-name vibe-name (:name chain) label)
   :effects (replay/look-effects (:items chain))})

(defn- sp-add
  [acc span]
  (if (> (double (:timeline/duration span)) span-long)
    (update acc :long conj span)
    (update acc :short conj span)))

(defn- sp-close-cell [acc cell end]
  (if-let [{:keys [start name effects]} (get-in acc [:fx cell])]
    (cond-> (update acc :fx dissoc cell)
      (and effects (> (double end) (double start)))
      (sp-add {:type :fx :role :fx :name name :effects effects
               :timeline/start start :timeline/duration (- (double end) (double start))}))
    acc))

(defn- sp-look-change
  [acc {:keys [beat on off]}]
  (let [acc (reduce #(sp-close-cell %1 %2 beat) acc (concat off (keys on)))]
    (reduce-kv (fn [acc cell info] (assoc-in acc [:fx cell] (assoc info :start (double beat)))) acc on)))

(defn- sp-commit-looks
  [acc limit]
  (let [pending (:pending acc)]
    (if (empty? pending)
      acc
      (let [[due later] (split-with #(<= (double (:beat %)) (double limit)) (sort-by :beat pending))]
        (if (empty? due)
          acc
          (-> (reduce sp-look-change acc due) (assoc :pending (vec later))))))))

(defn- span-piece
  [acc {:keys [piece role start end entry beat on? voice]}]
  (case piece
    :voice (let [{:keys [entry start offset]} voice
                 cue (:cue entry)]
             (if (copyable? cue)
               (sp-add acc (takes/with-offset {:type :group :role (:role entry) :name (voice-name entry cue)
                                               :timeline/start start :timeline/duration (- (double end) (double start))}
                                              offset))
               acc))
    :press (sp-add acc {:type :press :role role :timeline/start start
                        :timeline/duration (max takes/min-clip-length (- (double end) (double start)))})
    :vibe-change (sp-add acc {:type :press :role :vibe :timeline/start start
                              :timeline/duration (max takes/min-clip-length (- (+ (double start) vibe-change-length) (double start)))})
    :blackout (sp-add acc {:type :blackout :role :blackout :timeline/start start
                           :timeline/duration (- (double end) (double start))})
    :look (let [cell (:cell entry)]
            (update acc :pending conj (if on? {:beat beat :on {cell (sp-look-info entry)}} {:beat beat :off #{cell}})))))

(defn- sp-start
  [carry s offsets]
  (let [s (double s)]
    (assoc (fold-start carry s offsets)
           :max s
           :fx (into {} (map (fn [[cell e]] [cell (assoc (sp-look-info e) :start s)])) (:look carry))
           :pending []
           :short []
           :long [])))

(defn- sp-step
  [acc stamps entry b]
  (let [b (double b)
        top (max (double (:max acc)) b)
        acc (sp-commit-looks (assoc acc :max top) (- top span-lag))]
    (fold-entry acc stamps entry b span-piece)))

(defn- sp-cut
  [acc end]
  (let [end (double end)
        looked (reduce sp-look-change (assoc acc :short [] :long [] :pending []) (sort-by :beat (:pending acc)))
        cut (as-> (fold-close (assoc looked :short [] :long []) end span-piece) a
              (reduce #(sp-close-cell %1 %2 end) a (keys (:fx a))))]
    (-> (into (:short looked) (:long looked))
        (into (map #(assoc % :open? true)) (:short cut))
        (into (map #(assoc % :open? true)) (:long cut)))))

(defn- sp-first-ending-after
  ^long [spans ^double x]
  (loop [lo 0 hi (count spans)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (takes/end-of (nth spans mid)) x) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn pass-view-spans
  "The spans of a pass's :acc in [b0 b1] beats, open ones cut at end, as the
   pass's write makes them (pass-takes), faders aside; costs what is in view."
  [acc b0 b1 end]
  (let [b0 (double b0) b1 (double b1)
        margin (* 2.0 span-lag)
        in? (fn [span] (and (< (double (:timeline/start span)) b1) (> (takes/end-of span) b0)))
        short (:short acc)
        long (:long acc)
        n (count short)
        stop (+ b1 span-long margin)
        out (loop [i (sp-first-ending-after short (- b0 margin)) out (transient [])]
              (if (< i n)
                (let [span (nth short i)]
                  (if (> (takes/end-of span) stop)
                    out
                    (recur (inc i) (cond-> out (in? span) (conj! span)))))
                out))
        out (loop [i (sp-first-ending-after long (- b0 margin)) out out]
              (if (< i (count long))
                (let [span (nth long i)]
                  (recur (inc i) (cond-> out (in? span) (conj! span))))
                out))]
    (persistent! (reduce (fn [out span] (cond-> out (in? span) (conj! span))) out (sp-cut acc end)))))

(defn- sp-log-after
  ^long [log ^long sq]
  (loop [lo 0 hi (count log)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (long (:seq (nth log mid))) sq) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn- sp-fold
  [carry {:keys [start stamps offsets]} log limit]
  (let [es (filterv #(and (<= (long (:seq %)) (long limit)) (contains? stamps (:seq %))) log)
        acc (sp-start (reduce apply-pre carry (filter #(nil? (get stamps (:seq %))) es)) start offsets)]
    {:carry carry :start (double start) :offsets offsets :upto (long limit)
     :acc (reduce (fn [acc e] (if-let [b (get stamps (:seq e))] (sp-step acc stamps e b) acc)) acc es)}))

(defn- sp-advance
  [{:keys [upto] :as c} stamps log limit]
  (if (>= (long upto) (long limit))
    c
    (loop [i (sp-log-after log upto) acc (:acc c)]
      (let [e (when (< i (count log)) (nth log i))]
        (cond
          (or (nil? e) (> (long (:seq e)) (long limit))) (assoc c :acc acc :upto (long limit))
          (not (contains? stamps (:seq e))) (recur (inc i) acc)
          (nil? (get stamps (:seq e))) nil
          :else (recur (inc i) (sp-step acc stamps e (get stamps (:seq e)))))))))

(defn draw-passes
  "[cache' passes] the editor draws while recording: each unwritten pass of
   rec {:pass :start :end :open? :acc}, the open one ending at playhead,
   folded from cache only by the entries stamped since."
  [cache {:keys [session log written]} rec playhead]
  (let [sid (:id session)]
    (if (nil? sid)
      [nil []]
      (let [cache (when (= sid (:session cache)) cache)
            rec (when (= sid (:session rec)) rec)
            next-pass (long (:next-pass session 1))
            unwritten? (fn [n] (and (number? n) (>= (long n) next-pass) (not (contains? written [sid n]))))
            listed (as-> (sorted-map) m
                     (reduce-kv (fn [m n {[s e] :span :as r}]
                                  (cond-> m (unwritten? n) (assoc n {:start (double s) :end e :stamps (:stamps r) :offsets (:offsets r)})))
                                m (:reports rec))
                     (reduce-kv (fn [m n p]
                                  (let [open? (= n (:current rec))]
                                    (cond-> m (unwritten? n) (assoc n {:start (double (:start p)) :end (when-not open? (:end p)) :open? open?
                                                                       :stamps (:stamps p) :offsets (:offsets p)}))))
                                m (:passes rec))
                     (reduce-kv (fn [m n c]
                                  (cond-> m (and (unwritten? n) (not (contains? m n))) (assoc n (assoc (:info c) :open? false :end (:end c)))))
                                m (:passes cache)))
            limit (min (long (or (:stamped-to rec) (:limit cache) 0)) (long (or (:seq (peek log)) 0)))]
        (loop [[[n info] & more] (seq listed) prev nil folds {} out []]
          (if (nil? n)
            [{:session sid :limit limit :passes folds} out]
            (let [carry (if (and prev (= (dec (long n)) (:pass prev)) (> (long n) next-pass))
                          (fold-carry (:acc prev))
                          (carry-of session))
                  c (get-in cache [:passes n])
                  c (or (when (and c (= carry (:carry c)) (== (double (:start info)) (double (:start c)))
                                   (identical? (:offsets info) (:offsets c)))
                          (sp-advance c (:stamps info) log limit))
                        (sp-fold carry info log limit))
                  acc (:acc c)
                  end (cond
                        (:open? info) (max (double (or playhead (:start info))) (double (:max acc)))
                        (number? (:end info)) (double (:end info))
                        :else (double (:max acc)))
                  p {:pass n :start (:start info) :end end :open? (boolean (:open? info)) :acc acc}]
              (recur more p (assoc folds n (assoc c :info (dissoc info :open?) :end end)) (conj out p)))))))))

(defn- first-sample-at
  ^long [samples ^double b]
  (loop [lo 0 hi (count samples)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (< (double (nth (nth samples mid) 0)) b) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(def ^:private curve-epsilon
  0.004)

(defn- samples-in-view
  [samples b0 b1 zoom]
  (let [b0 (double b0) b1 (double b1) zoom (double zoom)]
    (if-not (and (Double/isFinite b0) (Double/isFinite b1) (pos? zoom))
      (filterv curves/finite-point? samples)
      (let [to (min (count samples) (inc (first-sample-at samples b1)))]
        (loop [i (max 0 (dec (first-sample-at samples b0))) col 0 c0 -1 lo -1 lov 0.0 hi -1 hiv 0.0 c1 -1
               out (transient [])]
          (let [end? (>= i to)
                sample (when-not end? (nth samples i))
                ok? (boolean (and sample (curves/finite-point? sample)))
                b (if ok? (double (nth sample 0)) 0.0)
                v (if ok? (double (nth sample 1)) 0.0)
                inside? (and ok? (>= b b0) (< b b1))
                c (if inside? (long (Math/floor (* (- b b0) zoom))) -1)
                joins? (and inside? (>= c0 0) (== c col))
                out (if (and (>= c0 0) (not joins?) (or end? ok?))
                      (let [x (min lo hi) z (max lo hi)]
                        (cond-> out
                          (> x c0) (conj! (nth samples x))
                          (> z x) (conj! (nth samples z))
                          (> c1 z) (conj! (nth samples c1))))
                      out)]
            (cond
              end? (persistent! out)
              (not ok?) (recur (inc i) col c0 lo lov hi hiv c1 out)
              (not inside?) (recur (inc i) 0 -1 -1 0.0 -1 0.0 -1 (conj! out sample))
              joins? (recur (inc i) col c0 (if (< v lov) i lo) (min v lov) (if (> v hiv) i hi) (max v hiv) i out)
              :else (recur (inc i) c i i v i v i (conj! out sample)))))))))

(defn fader-spans
  "The :automation items a pass's fader samples will make (automation-items),
   thinned as the write thins them, of the samples about [b0 b1] at zoom:
   what the overlay draws. end is the pass's end or the playhead."
  [samples routes s end b0 b1 zoom]
  (let [s (double s)
        len (- (double end) s)]
    (if-not (and (seq samples) (some #(contains? routes %) (keys recording/fader-slots)))
      []
      (into []
            (keep (fn [slot]
                    (let [role (slot-roles slot)
                          raw (get samples slot)]
                      (when (and (contains? routes role) (pos? len)
                                 (replay/moved? (filter curves/finite-point? raw)))
                        {:type :automation :role role :slot slot :name (automation/fader-slots slot)
                         :timeline/start s :timeline/duration len
                         :points (replay/curve-points (replay/thin (samples-in-view raw b0 b1 zoom) curve-epsilon) s len)}))))
            (sort (keys automation/fader-slots))))))

(defn pass-spans
  "Every span of report's pass, cut at its end, faders' curves among them:
   the items its write lays, in pass-view-spans' shape."
  [sess log report]
  (let [[s e] (:span report)
        {:keys [acc]} (sp-fold (carry-of sess) {:start s :stamps (:stamps report) :offsets (:offsets report)}
                               log Long/MAX_VALUE)]
    (into (pass-view-spans acc ##-Inf ##Inf e)
          (fader-spans (:samples report) (:routes sess) s e ##-Inf ##Inf 1.0))))

(def ^:private phrase-gap-beats
  8.0)

(defn- capture-refusal
  [state show rts]
  (let [bpm (ex/bpm state)
        off (recording/off-tempo state show)]
    (cond
      (recording/session state) "Stop recording first: Capture keeps what you played without Record."
      (nil? show) "Open a show in the timeline editor to capture."
      (empty? rts) "Arm a track to capture into (Record ▸ Add performance tracks)."
      (playback/chases? show)
      "This show follows the CDJs or timecode, so Capture can't place what you played: record it instead."
      off
      (format "This show's tempo is locked at %.1f BPM and the BPM is %.1f. Match them to capture." off bpm)
      (recording/stage-effect-on? show) "This show moves its pictures with steps or a Reroute, so it can't be captured into.")))

(defn- press-intervals
  [es stamps now-beat]
  (loop [[e & more] es held {} out []]
    (if (nil? e)
      (into out (map (fn [[_ [b sq]]] [b now-beat sq])) held)
      (let [b (double (get stamps (:seq e)))
            close #(if-let [[hb hs] (get held (:role e))] (conj out [hb b hs]) out)]
        (case (:kind e)
          :press (recur more (assoc held (:role e) [b (:seq e)]) (close))
          :release (recur more (dissoc held (:role e)) (close))
          :vibe-change (recur more held (if (#{:pad :input :select} (:src e)) (conj out [b b (:seq e)]) out))
          :blackout (recur more held (conj out [b b (:seq e)]))
          (recur more held out))))))

(defn- phrase-start
  [intervals]
  (when (seq intervals)
    (let [[i0 & more] (sort-by first intervals)]
      (first (reduce (fn [[cs ce] [s e]]
                       (if (< (- (double s) (double ce)) phrase-gap-beats)
                         [cs (max (double ce) (double e))]
                         [s e]))
                     [(first i0) (second i0)]
                     more)))))

(defn- capture-mark
  [state]
  (or (some (fn [{:keys [id show-id seq]}]
              (let [show (shows/show-at state show-id)]
                (when (some #(= id (get-in % [:recorded :session])) (mapcat :takes (recording/leaf-tracks (:tracks show))))
                  seq)))
            (rseq (vec (get-in state [:recording :captures]))))
      0))

(def ^:private kept-captures 32)

(defn capture-plan
  "{:state :label :quantize :notice} of Capture for show-id at clock, or
   {:refusal text}: the always-on log's last phrase written on the armed
   tracks as a take \"Capture\", at the show's beats or the cursor's bar."
  [state show-id {:keys [stamps stamped-to tick-beats runs]} {:keys [t id]}]
  (let [show (shows/show-at state show-id)
        rts (when show (recording/routes show (recording/armed state show-id)))]
    (if-let [why (capture-refusal state show rts)]
      {:refusal why}
      (let [tick-beats (double tick-beats)
            log (get-in state [:recording :log])
            stamps (if (number? stamped-to)
                     (into (or stamps {})
                           (comp (filter #(> (long (:seq %)) (long stamped-to))) (map (fn [e] [(:seq e) tick-beats])))
                           log)
                     (or stamps {}))
            cut (- (double t) (double capture/capture-window-ms))
            es (filterv #(contains? stamps (:seq %)) log)
            in-window? #(or (not (number? (:t %))) (>= (double (:t %)) cut))
            captured-to (capture-mark state)
            g-now (reduce max tick-beats (map #(double (get stamps (:seq %))) es))
            gs (phrase-start (filter #(> (long (nth % 2)) captured-to) (press-intervals (filterv in-window? es) stamps g-now)))]
        (if (nil? gs)
          {:refusal "Nothing to capture yet: play the pads, then Capture."}
          (let [k (shows/play-key show-id)
                intent (get-in state [:playback :active-cues k])
                run (get runs (:run intent))
                playing? (and run (not (:paused? intent)) (true? (get-in state [:playback :playing?])))
                g-bar (recording/bar-floor gs)
                off (if playing?
                      (- (double (:accumulated-beats run 0.0)) tick-beats)
                      (- (recording/bar-floor (recording/cursor-beat state show-id)) g-bar))
                lp (model/loop-of show)
                jumped? (and playing? (some #(and (= :jump (:kind %)) (= k (:key %))
                                                  (>= (double (get stamps (:seq %))) (double gs)))
                                            es))
                wrapped? (and playing? lp (< (+ (double gs) off) (double (first lp))))
                s (max 0.0 (+ g-bar off))
                g-s (- s off)
                e (max (+ s takes/min-clip-length) (+ g-now off))
                show-beats (into {} (map (fn [x] (let [b (+ (double (get stamps (:seq x))) off)]
                                                   [(:seq x) (when (and (>= b s) (in-window? x)) b)])))
                                 es)
                starts (into {} (keep #(when (= :voice-start (:kind %)) [(:run %) %])) es)
                logged (into #{} (keep #(when (= :voice-start (:kind %)) (:run %))) log)
                open (into {} (remove (fn [[r _]] (contains? logged r))) (recording/live-voices state))
                first-dark (u/seek #(= :blackout (:kind %)) es)
                offsets (into {} (map (fn [r]
                                        [r (if-let [rt-run (get runs r)]
                                             (- (+ (double (:accumulated-beats rt-run 0.0)) (double (:phase-offset rt-run 0.0)))
                                                (- tick-beats g-s))
                                             (if-let [v (get starts r)]
                                               (- g-s (double (get stamps (:cause v) (get stamps (:seq v)))))
                                               0.0))]))
                              (concat (keys open) (keys starts)))
                cap-id (or id (random-uuid))
                {:keys [by-role skipped]} (pass-takes {:open open :open-press {}
                                                       :dark? (if first-dark
                                                                (not (:on? first-dark))
                                                                (true? (get-in state [:vibe-runtime :blackout?])))}
                                                      es
                                                      {:session cap-id :pass 1 :span [s e] :stamps show-beats :offsets offsets})
                settings (merge recording/default-settings (get-in state [:recording :settings]))
                mode (if (:overdub? settings) :overdub :replace)
                {show' :show :keys [order per-track]}
                (lay-takes show rts by-role [s e]
                           {:mode mode :quiet (some-> (recording/pass-quiet {:routes rts :mode mode})
                                                      (assoc :fx? false :slots #{}))
                            :recorded {:session cap-id :pass 1}
                            :plan-of (fn [_ order] (into {} (map (fn [tr] [tr {:id (random-uuid) :name "Capture"}])) order))})
                grid (get-in state [:ui :timeline-prefs :quantize :record])]
            (cond
              jumped? {:refusal "The show jumped since you played this: stop it and Capture, or Record."}
              wrapped? {:refusal "Capture with the loop off, or Record: what you played crosses the loop's wrap."}
              (empty? order) {:refusal "Nothing you played goes to the armed tracks."}
              :else
              {:state (-> state
                          (assoc-in (shows/show-path show-id) show')
                          (update-in [:recording :captures]
                                     (fn [cs] (vec (take-last kept-captures
                                                              (conj (vec cs)
                                                                    {:id cap-id :show-id show-id
                                                                     :seq (reduce max captured-to
                                                                                  (keep (fn [[sq b]] (when (and b (< (double b) e)) sq))
                                                                                        show-beats))}))))))
               :label "Capture"
               :quantize (when (number? grid) (quantize-op show' per-track grid [s e] false))
               :notice (skipped-notice skipped)})))))))
