(ns laser-show.timeline.replay-test
  "A recorded show's replay, the pure part: the index, presses at a beat, the
   look, a recorded BLACKOUT, what a pass's look changes become. Fixture:
   test-resources/recorded-shows/replay-show.edn. REPLAY_FUZZ_SEED=<n> runs
   one seed of the live-stamps sweep, REPLAY_FUZZ_SEEDS=<n> 1 to n."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.pulses :as pulses]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.replay :as replay]
            [laser-show.vibes.faders :as faders])
  (:import [java.util Random]))

(def ^:private f-file "test-resources/recorded-shows/replay-show.edn")
(def ^:private golden-file "test-resources/recorded-shows/replay-golden.edn")

(defn- fixture [] (model/normalize-timeline-cue (edn/read-string (slurp f-file))))

(defn- index-of
  ([cue] (index-of cue {}))
  ([cue opts] (replay/index cue (model/playing-items cue opts))))

(defn- close? [a b]
  (cond
    (and (number? a) (number? b)) (< (Math/abs (- (double a) (double b))) 1e-6)
    (and (map? a) (map? b)) (and (= (set (keys a)) (set (keys b)))
                                 (every? #(close? (get a %) (get b %)) (keys a)))
    (and (sequential? a) (sequential? b)) (and (= (count a) (count b)) (every? true? (map close? a b)))
    :else (= a b)))

(defn- at [idx beat & {:as opts}]
  (replay/pulses-at idx beat (merge {:bpm 120.0} opts)))

(defn- press [id role start dur & {:as more}]
  (merge {:id id :type :press :role role :track-id :t :timeline/start (double start) :timeline/duration (double dur)
          :press {:src :input}}
         more))

(defn- show [items & {:as more}]
  (model/normalize-timeline-cue (merge {:editor-type :timeline :tracks [{:id :t :type :track}] :items items} more)))

(deftest a-show-with-nothing-recorded-has-no-index-test
  (testing "a show with no press, :fx, :automation or :blackout item and no recorded clip has no index"
    (let [plain (show [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                      :timeline/start 0.0 :timeline/duration 4.0}])]
      (is (nil? (index-of plain)))
      (is (= {} (replay/pulses-at nil 1.0 {:bpm 120.0})))
      (is (false? (replay/look? nil)))
      (is (false? (replay/dark? nil 1.0)))
      (is (nil? (replay/look-at nil 1.0 #{}))))))

(deftest pulses-at-a-beat-test
  (let [idx (index-of (fixture))]
    (testing "the presses' pulses of F at each beat, a muted track's left out"
      (is (= {} (at idx 0.5)) "nothing yet: c0 pulses nothing, and no clip's origin")
      (is (close? {:count 1 :beats 0.1 :ms 50.0 :held? true :since-release nil :recent [0.1]} (:hit (at idx 1.1))))
      (is (close? {:count 1 :beats 0.1 :ms 50.0 :held? false :since-release nil :recent [0.1]} (:cue (at idx 1.1))))
      (is (close? {:count 1 :beats 1.5 :ms 750.0 :held? false :since-release 1.25 :recent [1.5]} (:hit (at idx 2.5)))
          "m1 is on a muted track")
      (is (close? {:count 1 :beats 0.5 :ms 250.0 :held? true :since-release nil :recent [0.5]} (:flash (at idx 2.5))))
      (is (close? {:count 1 :beats 1.75 :ms 875.0 :held? false :since-release nil :recent [1.75]} (:cue (at idx 2.75)))
          "v2 plays from 2.5 but pulses at its origin, 3.0")
      (is (close? {:count 2 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 2.2]} (:hit (at idx 3.2))))
      (is (close? {:count 2 :beats 0.2 :ms 100.0 :held? false :since-release nil :recent [0.2 2.2]} (:cue (at idx 3.2))))
      (is (close? {:count 3 :beats 0.2 :ms 100.0 :held? true :since-release nil :recent [0.2 1.2 2.2]} (:any (at idx 3.2))))
      (is (close? {:count 2 :beats 1.5 :ms 750.0 :held? false :since-release 1.0 :recent [1.5 3.5]} (:hit (at idx 4.5))))
      (is (close? {:count 1 :beats 2.5 :ms 1250.0 :held? false :since-release 0.5 :recent [2.5]} (:flash (at idx 4.5))))
      (is (close? {:count 2 :beats 1.5 :ms 750.0 :held? false :since-release nil :recent [1.5 3.5]} (:cue (at idx 4.5)))
          "v3's origin lies before its start: a cut piece")
      (is (close? {:count 1 :beats 1.0 :ms 500.0 :held? false :since-release nil :recent [1.0]} (:vibe (at idx 9.0)))
          "c1; c0 pulses nothing")
      (is (close? 6.0 (:beats (:hit (at idx 9.0)))))
      (is (close? 7.0 (:beats (:flash (at idx 9.0))))))
    (testing ":ms at the show's tempo"
      (is (close? 100.0 (:ms (:hit (replay/pulses-at idx 1.1 {:bpm 60.0}))))))))

(def ^:private fuzz-seeds (walk/seeds "REPLAY_FUZZ" [20261204 11 97]))

(defn- random-presses
  [^Random r]
  (vec (for [source [:hit :accent :flash :vibe :cue]
             :let [n (.nextInt r 8)]
             p (loop [t (* 0.25 (.nextInt r 8)) acc []]
                 (if (= n (count acc))
                   acc
                   (let [d (if (#{:hit :accent :flash} source) (* 0.0625 (inc (.nextInt r 24))) 0.0)]
                     (recur (+ t d (* 0.0625 (inc (.nextInt r 32)))) (conj acc [source t d])))))]
         p)))

(defn- show-of [presses]
  (show (vec (map-indexed (fn [i [source start dur]]
                            (if (= :cue source)
                              {:id (keyword (str "c" i)) :type :group :track-id :t :enabled? true :items []
                               :timeline/start start :timeline/duration 0.5 :recorded {:role :hit}}
                              (press (keyword (str "p" i)) source start (if (= :vibe source) 0.0625 dur))))
                          presses))))

(defn- live-view
  [presses beat]
  (let [events (sort-by (juxt first #(if (= :release (second %)) 0 1))
                        (for [[i [source start dur]] (map-indexed vector presses)
                              ev (cond-> [[start :press source]]
                                   (#{:hit :accent :flash} source) (conj [(+ start dur) :release source]))
                              :when (<= (first ev) (+ beat 1e-9))]
                          (conj ev i)))
        clock (fn [b] {:accumulated-beats b :accumulated-ms (* b 500.0)})
        [stamps _] (reduce (fn [[stamps app] [b kind source]]
                             (let [app (if (= :press kind)
                                         (assoc app source (cond-> {:id (inc (long (get-in app [source :id] 0)))}
                                                             (#{:hit :accent :flash} source) (assoc :held? true)))
                                         (assoc-in app [source :held?] false))]
                               [(pulses/stamp stamps app (clock b)) app]))
                           [{} {}]
                           events)]
    (pulses/view stamps (clock beat))))

(defn- first-mismatch [presses beats]
  (let [idx (index-of (show-of presses))]
    (some (fn [beat]
            (let [mine (replay/pulses-at idx beat {:bpm 120.0})
                  live (live-view presses beat)]
              (when-not (close? live mine)
                {:beat beat :live live :mine mine})))
          beats)))

(deftest pulses-at-matches-live-stamps-test
  (doseq [seed fuzz-seeds]
    (let [r (Random. (long seed))
          presses (random-presses r)
          beats (vec (repeatedly 24 #(* 0.03125 (.nextInt r 400))))
          failure (first-mismatch presses beats)]
      (is (nil? failure)
          (when failure
            (let [{shrunk :steps} (walk/shrink presses #(first-mismatch % beats))]
              (println (str "REPLAY FUZZ FAILURE, seed " seed " (REPLAY_FUZZ_SEED=" seed "): " (pr-str failure)
                            "\nPresses: " (pr-str presses) "\nShrunk: " (pr-str shrunk)))
              (str "seed " seed)))))))

(deftest continued-holds-and-unpulsed-vibe-changes-test
  (let [p0 (press :p0 :flash 2.0 0.5)
        p8 (press :p8 :flash 6.0 2.0)
        c8 (press :c8 :flash 8.0 1.0 :press {:continued? true :src :input})]
    (testing "a continued hold lasts its press's hold, and adds no count and no age"
      (let [idx (index-of (show [p0 p8 c8]))]
        (is (close? {:count 2 :beats 2.5 :ms 1250.0 :held? true :since-release nil :recent [2.5 6.5]} (:flash (at idx 8.5))))
        (is (close? {:count 2 :beats 3.5 :ms 1750.0 :held? false :since-release 0.5 :recent [3.5 7.5]} (:flash (at idx 9.5))))))
    (testing "its press doesn't play (another lane): a hold from its own start, the count and recent the others'"
      (let [idx (index-of (show [p0 (assoc p8 :track-id :u) c8] :tracks [{:id :t :type :track} {:id :u :type :track :muted? true}]))]
        (is (close? {:count 1 :beats 0.5 :ms 250.0 :held? true :since-release nil :recent [6.5]} (:flash (at idx 8.5))))))
    (testing "alone, a hold counts 0"
      (let [idx (index-of (show [c8]))]
        (is (close? {:count 0 :beats 0.5 :ms 250.0 :held? true :since-release nil :recent []} (:flash (at idx 8.5))))))
    (testing "followed back across two continuations"
      (let [c9 (press :c9 :flash 9.0 1.0 :press {:continued? true :src :input})
            idx (index-of (show [p0 p8 c8 c9]))]
        (is (true? (:held? (:flash (at idx 9.5)))))
        (is (close? 4.0 (:beats (:flash (at idx 10.0)))))))
    (testing "a vibe change pulses unless :pulse? false; :from nil decides nothing"
      (let [idx (index-of (show [(press :v0 :vibe 0.0 0.0625 :press {:to :a :from nil :src :input :pulse? false})
                                 (press :v1 :vibe 2.0 0.0625 :press {:to :b :from nil :src :select})]))]
        (is (close? {:count 1 :beats 1.0 :ms 500.0 :held? false :since-release nil :recent [1.0]} (:vibe (at idx 3.0))))
        (is (nil? (:vibe (at idx 1.0))))))))

(deftest loop-seam-test
  (let [lp {:enabled? true :start 0.0 :duration 4.0}
        idx (index-of (show [(press :a :hit 1.0 0.25) (press :b :hit 3.75 0.25)] :loop lp))
        hit #(:hit (at idx %1 :wrapped? %2 :loop lp))]
    (is (close? {:count 2 :beats 0.15 :ms 75.0 :held? true :since-release nil :recent [0.15 2.9]} (hit 3.9 false)))
    (is (nil? (hit 0.5 false)) "the first time round: no phantom press")
    (is (close? {:count 2 :beats 0.75 :ms 375.0 :held? false :since-release 0.5 :recent [0.75 3.5]} (hit 0.5 true)))
    (is (close? {:count 1 :beats 0.5 :ms 250.0 :held? false :since-release 0.25 :recent [0.5 1.75]} (hit 1.5 true)))
    (testing "a loop switched off after a wrap looks back no further"
      (is (close? {:count 1 :beats 0.5 :ms 250.0 :held? false :since-release 0.25 :recent [0.5]}
                  (:hit (at idx 1.5 :wrapped? true :loop (assoc lp :enabled? false))))))
    (testing "a loop whose start or duration is ##NaN, ##Inf or text is off (model/loop-of)"
      (doseq [bad [(assoc lp :start ##NaN) (assoc lp :start ##-Inf) (assoc lp :start "0")
                   (assoc lp :duration ##NaN) (assoc lp :duration ##Inf) (assoc lp :duration "4")]]
        (let [idx (index-of (show [(press :a :hit 1.0 0.25) (press :b :hit 3.75 0.25)] :loop bad))]
          (is (close? {:count 1 :beats 0.5 :ms 250.0 :held? false :since-release 0.25 :recent [0.5]}
                      (:hit (at idx 1.5 :wrapped? true :loop bad)))
              (pr-str bad))))))
  (testing "a press before the loop's start counts only the first time round"
    (let [lp {:enabled? true :start 4.0 :duration 4.0}
          idx (index-of (show [(press :a :hit 3.9 0.5) (press :b :hit 7.8 0.1)] :loop lp))]
      (is (close? {:count 1 :beats 0.3 :ms 150.0 :held? true :since-release nil :recent [0.3]}
                  (:hit (at idx 4.2 :wrapped? false :loop lp))))
      (is (close? {:count 2 :beats 0.4 :ms 200.0 :held? false :since-release 0.3 :recent [0.4]}
                  (:hit (at idx 4.2 :wrapped? true :loop lp))))))
  (testing "once wrapped, a hold at the loop's start continues the press at its end"
    (let [lp {:enabled? true :start 0.0 :duration 4.0}
          idx (index-of (show [(press :a :flash 3.0 1.0) (press :c :flash 0.0 1.0 :press {:continued? true :src :input})] :loop lp))]
      (is (close? {:count 0 :beats 0.5 :ms 250.0 :held? true :since-release nil :recent []}
                  (:flash (at idx 0.5 :wrapped? false :loop lp)))
          "the first time round, a hold of its own")
      (is (close? {:count 1 :beats 1.5 :ms 750.0 :held? true :since-release nil :recent [1.5]}
                  (:flash (at idx 0.5 :wrapped? true :loop lp)))
          "wrapped: the press at 3.0 is held to 1.0")
      (is (close? {:count 1 :beats 2.5 :ms 1250.0 :held? false :since-release 0.5 :recent [2.5]}
                  (:flash (at idx 1.5 :wrapped? true :loop lp)))))))

(deftest only-playing-items-replay-test
  (let [f (fixture)]
    (testing "a muted track's presses don't replay"
      (let [idx (index-of (update f :tracks (fn [ts] (mapv #(cond-> % (= :t-hit (:id %)) (assoc :muted? true)) ts))))]
        (is (nil? (:hit (at idx 3.2))))
        (is (nil? (:cue (at idx 3.2))) "nor its clips' origins")))
    (testing "a take lane's don't, until auditioned"
      (let [lane (-> (show [(press :p :hit 1.0 0.25)])
                     (model/apply-op {:op :add-take :track-id :t :take {:id :k1 :span [0.0 4.0] :items [(press :q :hit 2.0 0.25)]}})
                     (model/apply-op {:op :add-take :track-id :t :take {:id :k2 :span [0.0 4.0] :items [(press :r :hit 3.0 0.25)]}}))]
        (is (close? 0.5 (:beats (:hit (at (index-of lane) 3.5)))) "the main lane: Take 2's copy at 3.0")
        (is (close? 1.5 (:beats (:hit (at (index-of lane {:audition {:t :k1}}) 3.5)))) "Take 1 auditioned: its 2.0")))
    (testing "a pass quiets what it records"
      (let [idx (index-of f {:pass {:tracks #{} :fx? true :slots #{} :bed? true :blackout? true}})]
        (is (false? (replay/look? idx)) ":fx?")
        (is (false? (:bed? idx)) ":bed?")
        (is (false? (replay/dark? idx 5.5)) ":blackout?")
        (is (some? (:hit (at idx 3.2))) "the presses still replay")))
    (testing "a muted track's :blackout item darkens nothing"
      (let [idx (index-of (update f :tracks (fn [ts] (mapv #(cond-> % (= :t-dark (:id %)) (assoc :muted? true)) ts))))]
        (is (false? (replay/dark? idx 5.5)))))
    (testing "F darkens [5.0, 6.0)"
      (let [idx (index-of f)]
        (is (= [false true true false] (mapv #(replay/dark? idx %) [4.9 5.0 5.5 6.0])))))))

(deftest cue-pulses-come-from-recorded-origins-test
  (let [idx (index-of (fixture))]
    (is (= [1.0 3.0] (vec (get-in idx [:presses :cue :starts])))
        "v1 at 1.0 and v2 at its origin 3.0; v3 (cut), h1 (hand-made) and bd (offset) don't")))

(deftest a-clip-extended-earlier-pulses-at-its-origin-test
  (let [v2 {:id :v2 :type :group :track-id :t :enabled? true :items [] :recorded {:role :hit}
            :timeline/start 2.5 :timeline/duration 1.5 :timeline/offset -0.5}
        origins #(vec (get-in (index-of (show %)) [:presses :cue :starts]))]
    (is (= [3.0] (origins [v2])) "pulses at 3.0, not at its start 2.5")
    (is (= [3.0] (origins (vec (model/split-clip v2 2.75)))) "split at 2.75: only the half holding 3.0")
    (is (= [] (origins [(assoc v2 :timeline/duration 0.5)])) "its end dragged back to 3.0: nothing")))

(defn- effect-ids [chain] (mapv :effect-id (:effects chain)))

(deftest look-at-a-beat-test
  (let [idx (index-of (fixture))
        look (fn [beat live] (mapv (juxt :offset effect-ids) (replay/look-at idx beat live)))]
    (is (true? (replay/look? idx)))
    (is (= [[3.0 [:scale]]] (look 2.0 #{})))
    (is (= [[3.0 [:scale :intensity]]] (look 4.5 #{})) "f1 and f3, one offset")
    (is (= [[3.0 [:scale]]] (look 4.5 #{(tg/fk 2 1)})) "f3's cell applies live: left out")
    (is (= [[7.0 [:hue-shift]]] (look 11.0 #{})) "one cell once: f4, the later start")
    (is (= -90.0 (get-in (first (replay/look-at idx 11.0 #{})) [:effects 0 :params :degrees])))
    (is (= [] (look 16.0 #{})) "the look ended with the pass")
    (testing "of two with one start, the later in the show's items"
      (let [f (update (fixture) :items conj {:id :f5 :type :fx :fx/cell (tg/fk 1 1) :fx/beat-offset 1.0
                                              :effects [{:id :e5 :effect-id :rotation :enabled? true :params {:angle 10.0}}]
                                              :track-id :t-look :timeline/start 10.0 :timeline/duration 2.0})]
        (is (= [[1.0 [:rotation]]] (mapv (juxt :offset effect-ids) (replay/look-at (index-of f) 11.0 #{}))))))
    (testing "its window alone says where it plays"
      (let [f (update (fixture) :items (fn [items] (mapv #(cond-> % (= :f3 (:id %)) (assoc :timeline/offset -2.0)) items)))]
        (is (= [[3.0 [:scale :intensity]]] (mapv (juxt :offset effect-ids) (replay/look-at (index-of f) 4.5 #{}))))))
    (testing "look-ctx: the show's beats and ms moved on by the offset"
      (let [ctx (replay/look-ctx {:accumulated-beats 2.0 :effective-beats 2.0 :accumulated-ms 1000.0 :time-ms 1000.0 :bpm 120.0} 3.0)]
        (is (= [5.0 5.0 2500.0 2500.0] ((juxt :accumulated-beats :effective-beats :accumulated-ms :time-ms) ctx)))))
    (testing "look-ctx of a just-started cue's clock: its constructor gives every field"
      (let [cue-ctx (cue-timing/get-cue-timing-context (cue-timing/create-cue-timing-state 0 0.0) 120.0)
            ctx (replay/look-ctx cue-ctx 1.0)]
        (is (= [1.0 1.0 500.0 500.0] ((juxt :accumulated-beats :effective-beats :accumulated-ms :time-ms) ctx)))))))

(defn- reroute [] {:id :rr :effect-id :reroute :enabled? true :params {:table {:all :auto/left}}})

(deftest look-effects-leave-out-the-master-and-the-zone-stage-test
  (let [master (first (:items (faders/master-cell)))
        scale {:id :s :effect-id :scale :enabled? true :params {:x-scale 1.2 :y-scale 1.2}}
        out (replay/look-effects [master scale (reroute) {:id :g :type :group :items [master]}])]
    (is (= [:scale] (mapv :effect-id out)) "no Master, no Reroute, no empty group")
    (is (not= :s (:id (first out))) "fresh ids")
    (is (nil? (replay/look-effects [master (reroute)])) "nothing left: nil")))

(deftest index-drops-zone-stage-effects-from-fx-items-test
  (let [f (update (fixture) :items (fn [items] (mapv #(cond-> % (= :f1 (:id %)) (update :effects conj (reroute))) items)))]
    (is (= [:scale] (effect-ids (first (replay/look-at (index-of f) 2.0 #{})))))))

(deftest index-drops-masters-from-fx-items-test
  (let [master (first (:items (faders/master-cell)))
        f (update (fixture) :items (fn [items] (mapv #(cond-> % (= :f1 (:id %)) (update :effects conj master)) items)))]
    (is (= [:scale] (effect-ids (first (replay/look-at (index-of f) 2.0 #{})))) "an FX item edited to hold a Master plays without it")))

(deftest fx-items-from-look-changes-test
  (let [punch {:name "Punch size" :items [{:id :e1 :effect-id :scale :enabled? true :params {:x-scale 1.2}}]}
        strobe {:name "Strobe" :items [{:id :e2 :effect-id :intensity :enabled? true :params {:amount 0.5}}]}
        hue {:name "Hue" :items [{:id :e3 :effect-id :hue-shift :enabled? true :params {:degrees 30.0}}]}
        master {:name "Master" :items (:items (faders/master-cell))}
        items (replay/fx-items
               [{:beat 0.0 :on {[0 1] punch [0 3] master} :vibe :v1 :vibe-name "Groove"}
                {:beat 4.2 :on {[2 1] strobe} :by :flash :vibe :v1 :vibe-name "Groove"}
                {:beat 5.1 :off #{[2 1]} :vibe :v1 :vibe-name "Groove"}
                {:beat 8.0 :off #{[0 1]} :on {[1 1] hue} :vibe :v2 :vibe-name "Storm"}]
               {:span [0.0 16.0] :beat-offset 3.0 :session :rec-1 :pass 2})]
    (is (= [["Groove · Punch size" [0 1] 0.0 {:vibe :v1 :by :set :session :rec-1 :pass 2}]
            ["Groove · Strobe" [2 1] 4.2 {:vibe :v1 :by :flash :session :rec-1 :pass 2}]
            ["Storm · Hue" [1 1] 8.0 {:vibe :v2 :by :set :session :rec-1 :pass 2}]]
           (mapv (juxt :name :fx/cell :timeline/start :recorded) items))
        "by start; the Master's cell makes no item")
    (is (close? [8.0 0.9 8.0] (mapv :timeline/duration items)) "each to its switch-off, the last to the span's end")
    (is (every? #(and (= :fx (:type %)) (= 3.0 (:fx/beat-offset %)) (uuid? (:id %))) items))
    (is (not= :e1 (get-in (first items) [:effects 0 :id])) "the effects copied, with fresh ids")))

(deftest an-unnamed-cell-s-fx-item-is-named-as-the-grid-names-it-test
  (let [hue {:items [{:id :e3 :effect-id :hue-shift :enabled? true :params {:degrees 30.0}}] :label "B3"}
        names (fn [vibe-name]
                (mapv :name (replay/fx-items [{:beat 0.0 :on {(tg/fk 2 1) hue} :vibe :v1 :vibe-name vibe-name}]
                                             {:span [0.0 4.0] :beat-offset 0.0 :session :rec-1 :pass 1})))]
    (is (= ["Groove · B3"] (names "Groove")))
    (is (= ["B3"] (names nil)))))

(deftest automation-at-a-beat-test
  (testing "F's fader curves at each beat: a1, a2 (offset 2) and a3 (later, over a1)"
    (let [idx (index-of (fixture))]
      (is (= #{:slider-1 :slider-2} (:slots idx)))
      (doseq [[beat want] [[0.0 {:slider-1 1.0}]
                           [2.0 {:slider-1 0.75}]
                           [5.0 {:slider-1 0.5 :slider-2 0.75}]
                           [6.5 {:slider-1 0.2 :slider-2 1.0}]
                           [14.0 {:slider-1 1.0}]
                           [16.0 {}]]]
        (is (close? want (replay/automation-at idx beat)) (str "at " beat)))))
  (testing "of two items with one start, the later in the show's items wins"
    (let [a (fn [id v] {:id id :type :automation :slot :slider-1 :track-id :t :points [[0.0 v]]
                        :timeline/start 2.0 :timeline/duration 4.0})
          idx (index-of (show [(a :x 0.3) (a :y 0.6)]))]
      (is (close? {:slider-1 0.6} (replay/automation-at idx 3.0)))
      (is (close? {:slider-1 0.3} (replay/automation-at (index-of (show [(a :y 0.6) (a :x 0.3)])) 3.0)))))
  (testing "values clamp to 0..1, a muted track's curve doesn't play, a show with only curves has an index"
    (let [a {:id :a :type :automation :slot :slider-1 :track-id :t :points [[0.0 -0.5] [4.0 1.7]]
             :timeline/start 0.0 :timeline/duration 8.0}
          idx (index-of (show [a]))]
      (is (some? idx))
      (is (close? {:slider-1 0.0} (replay/automation-at idx 0.0)))
      (is (close? {:slider-1 1.0} (replay/automation-at idx 6.0)))
      (is (nil? (index-of (show [a] :tracks [{:id :t :type :track :muted? true}]))))
      (is (= {} (replay/automation-at nil 1.0))))))

(deftest a-cut-item-reads-from-its-offset-test
  (testing "a split's right half reads its curve from its offset, and the halves together are the whole"
    (let [a {:id :a :type :automation :slot :slider-1 :track-id :t :points [[0.0 1.0] [8.0 0.0]]
             :timeline/start 0.0 :timeline/duration 8.0}
          whole (index-of (show [a]))
          halves (index-of (show [(assoc a :timeline/duration 3.0)
                                  (assoc a :id :b :timeline/start 3.0 :timeline/duration 5.0 :timeline/offset 3.0)]))]
      (doseq [beat [0.0 1.0 2.9 3.0 4.5 7.9]]
        (is (close? (replay/automation-at whole beat) (replay/automation-at halves beat)) (str "at " beat)))
      (is (close? {:slider-1 0.5} (replay/automation-at halves 4.0)))))
  (testing "a trimmed start (offset 2) reads from own beat 2; a negative offset reads as 0"
    (let [a {:id :a :type :automation :slot :slider-1 :track-id :t :points [[0.0 1.0] [8.0 0.0]]
             :timeline/start 2.0 :timeline/duration 6.0 :timeline/offset 2.0}]
      (is (close? {:slider-1 0.75} (replay/automation-at (index-of (show [a])) 2.0)))
      (is (close? {:slider-1 1.0} (replay/automation-at (index-of (show [(assoc a :timeline/offset -1.0)])) 2.0))))))

(deftest thin-test
  (doseq [[samples points] [[[[0 0.5] [1 0.5] [2 0.5]] [[0 0.5] [2 0.5]]]
                            [[[0 0.0] [1 0.25] [2 0.5] [3 0.75] [4 1.0]] [[0 0.0] [4 1.0]]]
                            [[[0 0.0] [1 0.0] [1.0167 1.0] [2 1.0]] [[0 0.0] [1 0.0] [1.0167 1.0] [2 1.0]]]
                            [[[0 0.5] [1 0.502] [2 0.5]] [[0 0.5] [2 0.5]]]
                            [[[0 0.5] [1 0.505] [2 0.5]] [[0 0.5] [1 0.505] [2 0.5]]]
                            [[[0 0.0] [0.0333 0.55] [0.0667 1.0]] [[0 0.0] [0.0333 0.55] [0.0667 1.0]]]
                            [[[0 0.3]] [[0 0.3]]]]]
    (is (= points (replay/thin samples 0.004)) (pr-str samples))))

(defn- fader-moves
  [seed]
  (let [r (Random. (long seed))
        n (+ 2 (.nextInt r 600))]
    (loop [i 0 v (.nextDouble r) out []]
      (if (= i n)
        out
        (let [b (* i (/ 1.0 30.0))
              v' (case (.nextInt r 4)
                   0 v
                   1 (+ v (* 0.01 (- (.nextDouble r) 0.5)))
                   2 (+ v (* 0.002 (- (.nextDouble r) 0.5)))
                   3 (if (< (.nextDouble r) 0.1) (.nextDouble r) v))
              v' (-> v' (max 0.0) (min 1.0))
              out (if (and (seq out) (< (Math/abs (- v' (double (second (peek out))))) 1e-6)) out (conj out [b v']))]
          (recur (inc i) v' out))))))

(defn- worst-miss
  [samples points]
  (let [idx (index-of (show [{:id :a :type :automation :slot :slider-1 :track-id :t :points points
                              :timeline/start 0.0 :timeline/duration 1e6}]))]
    (reduce max 0.0 (map (fn [[b v]] (Math/abs (- (double v) (double (:slider-1 (replay/automation-at idx b)))))) samples))))

(deftest thin-keeps-every-sample-within-epsilon-test
  (testing "the first and the last kept, every sample within ε in value of the thinned curve (REPLAY_FUZZ_SEED)"
    (doseq [seed fuzz-seeds]
      (let [samples (fader-moves seed)
            points (replay/thin samples 0.004)
            miss (worst-miss samples points)]
        (when-not (and (= (first samples) (first points)) (= (peek samples) (peek points)) (<= miss (+ 0.004 1e-9)))
          (let [{shrunk :steps} (walk/shrink samples #(when (seq %)
                                                       (let [p (replay/thin % 0.004)]
                                                         (when (> (worst-miss % p) (+ 0.004 1e-9)) %))))]
            (println (str "THIN FUZZ FAILURE, seed " seed " (REPLAY_FUZZ_SEED=" seed "): miss " miss " " (pr-str shrunk)))))
        (is (= (first samples) (first points)) (str "seed " seed))
        (is (= (peek samples) (peek points)) (str "seed " seed))
        (is (<= miss (+ 0.004 1e-9)) (str "seed " seed ": " miss))
        (is (<= (count points) (count samples)))))
    (testing "past thin's chunk (1,024 samples) too: a 40-second sweep at 60 a second"
      (let [samples (mapv (fn [i] [(* i (/ 1.0 30.0)) (+ 0.5 (* 0.4 (Math/sin (* 0.013 i))) (* 0.003 (Math/sin (* 1.7 i))))])
                          (range 4800))
            points (replay/thin samples 0.004)]
        (is (= (first samples) (first points)))
        (is (= (peek samples) (peek points)))
        (is (<= (worst-miss samples points) (+ 0.004 1e-9)))))))

(deftest non-finite-points-play-as-if-absent-test
  (testing "a ##NaN or ##Inf point (beat or value) is dropped: the curve plays as without it, never NaN"
    (let [a (fn [pts] {:id :a :type :automation :slot :slider-1 :track-id :t :points pts
                       :timeline/start 0.0 :timeline/duration 8.0})
          clean (index-of (show [(a [[0.0 0.5] [4.0 0.5]])]))]
      (doseq [bad [[[0.0 0.5] [2.0 ##NaN] [4.0 0.5]]
                   [[0.0 0.5] [##NaN 1.0] [4.0 0.5]]
                   [[0.0 0.5] [2.0 ##Inf] [4.0 0.5]]
                   [[0.0 0.5] [##Inf 1.0] [4.0 0.5]]
                   [[0.0 0.5] [2.0 ##-Inf] [4.0 0.5]]]]
        (let [idx (index-of (show [(a bad)]))]
          (doseq [beat [0.0 1.0 2.0 3.0 6.0]]
            (is (= (replay/automation-at clean beat) (replay/automation-at idx beat)) (pr-str bad beat))))))
    (testing "a curve of only non-finite points plays nothing: the slot follows the live fader"
      (is (nil? (:slider-1 (replay/automation-at (index-of (show [{:id :a :type :automation :slot :slider-1 :track-id :t
                                                                   :points [[0.0 ##NaN]] :timeline/start 0.0
                                                                   :timeline/duration 8.0}]))
                                                 1.0)))))
    (testing "automation-items drops them from a pass's samples"
      (let [[item] (replay/automation-items {:slider-1 [[0.0 1.0] [1.0 ##NaN] [2.0 0.5] [##Inf 0.2] [4.0 0.5]]}
                                            {:span [0.0 4.0] :session :s :pass 1})]
        (is (every? (fn [[b v]] (and (Double/isFinite b) (Double/isFinite v))) (:points item)) (pr-str (:points item)))
        (is (= [[0.0 1.0] [2.0 0.5] [4.0 0.5]] (:points item)))))))

(deftest automation-items-from-samples-test
  (testing "own beats, :recorded {:session :pass}, no item for a fader that didn't move"
    (let [items (replay/automation-items {:slider-1 [[4.0 1.0] [4.0167 0.98] [6.0 0.5] [12.0 0.6] [20.0 0.6]]
                                          :slider-2 [[4.0 0.5] [20.0 0.5]]}
                                         {:span [4.0 20.0] :session :rec-1 :pass 2})
          [a] items]
      (is (= 1 (count items)))
      (is (uuid? (:id a)))
      (is (= {:type :automation :name "Intensity" :slot :slider-1 :timeline/start 4.0 :timeline/duration 16.0
              :recorded {:session :rec-1 :pass 2}}
             (dissoc a :id :points)))
      (is (= [0.0 1.0] (first (:points a))) "own beats from 0")
      (is (= [16.0 0.6] (peek (:points a))))
      (is (apply <= (map first (:points a))) "ascending")
      (is (close? {:slider-1 0.5} (replay/automation-at (index-of (show [(assoc a :track-id :t)])) 6.0)))))
  (testing "nothing sampled, an empty span: no item"
    (is (= [] (replay/automation-items {} {:span [0.0 4.0] :session :s :pass 1})))
    (is (= [] (replay/automation-items {:slider-1 [[0.0 0.0] [1.0 1.0]]} {:span [2.0 2.0] :session :s :pass 1})))))

(defn- golden-row [idx beat]
  {:beat beat
   :pulses (into (sorted-map) (update-vals (replay/pulses-at idx beat {:bpm 120.0})
                                           #(update-vals % (fn [v] (cond (double? v) (/ (Math/round (* 1e6 v)) 1e6)
                                                                         (vector? v) (mapv (fn [x] (/ (Math/round (* 1e6 (double x))) 1e6)) v)
                                                                         :else v)))))
   :look (mapv (fn [c] [(:offset c) (:cells c)]) (replay/look-at idx beat #{}))
   :dark? (replay/dark? idx beat)
   :faders (into (sorted-map) (update-vals (replay/automation-at idx beat) #(/ (Math/round (* 1e6 (double %))) 1e6)))})

(defn- golden-rows []
  (let [idx (index-of (fixture))]
    (mapv #(golden-row idx (* 0.25 %)) (range 65))))

(deftest replay-golden-test
  (testing "the built code at 0, 1/4 … 16 beats of F, as recorded once; the hand-worked tables above are the oracle"
    (let [f (io/file golden-file)]
      (if (.exists f)
        (is (= (edn/read-string (slurp f)) (golden-rows)))
        (do (spit f (str "[" (apply str (interpose "\n " (map pr-str (golden-rows)))) "]\n"))
            (is false (str "recorded " golden-file ": commit it")))))))

(defn- param-curve
  [id e k start dur pts & {:as more}]
  (merge {:id id :type :automation :name "Curve" :param {:effect e :key k} :points pts :track-id :t2
          :timeline/start (double start) :timeline/duration (double dur)}
         more))

(defn- param-show
  [items & {:as more}]
  (model/normalize-timeline-cue
   (merge {:editor-type :timeline
           :tracks [{:id :t1 :type :track :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}
                    {:id :t2 :type :track :curve-of {:effect :e7 :key :hue}}
                    {:id :f :type :group
                     :effects [{:id :g :type :group :items [{:id :e8 :effect-id :scale :enabled? false :params {}}]}]
                     :items [{:id :t3 :type :track}]}]
           :items items}
          more)))

(defn- params-at [cue beat]
  (replay/param-values-at (replay/param-index cue (model/playing-items cue {})) beat))

(deftest param-index-holds-between-curves-test
  (let [a3 (param-curve :a3 :e7 :hue 0 32 [[0.0 0.0] [32.0 1.0]])
        a5 (param-curve :a5 :e7 :hue 40 8 [[0.0 0.5]])
        cue (param-show [a3 a5])]
    (doseq [[beat v] [[0 0.0] [8 0.25] [36 1.0] [44 0.5] [100 0.5] [10 0.3125]]]
      (is (close? {:e7 {:hue v}} (params-at cue beat)) (str "window beat " beat)))
    (testing "before every start: the earliest curve, its first value held"
      (is (close? {:e7 {:hue 0.5}} (params-at (param-show [a5]) 2))))
    (testing "two curves starting together: the later in the show's items"
      (is (close? {:e7 {:hue 0.9}} (params-at (param-show [a3 (param-curve :a6 :e7 :hue 0 8 [[0.0 0.9]])]) 4))))
    (testing "an offset: read at its own beat"
      (is (close? {:e7 {:hue 0.5}} (params-at (param-show [(assoc a3 :timeline/offset 8.0)]) 8))))
    (testing "its curve track muted: nothing plays"
      (let [muted (param-show [a3 a5] :tracks [{:id :t1 :type :track :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {}}]}
                                               {:id :t2 :type :track :muted? true :curve-of {:effect :e7 :key :hue}}])]
        (is (nil? (replay/param-index muted (model/playing-items muted {}))))
        (is (= {} (params-at muted 8)))))))

(deftest param-index-keeps-track-and-folder-effects-only-test
  (let [clip {:id :c1 :type :preset :preset-id :circle :track-id :t3 :enabled? true :timeline/start 0.0 :timeline/duration 8.0
              :effects [{:id :e1 :effect-id :scale :enabled? true :params {}}]}
        cue (param-show [clip
                         (param-curve :a1 :e1 :x-scale 0 8 [[0.0 0.7]])
                         (param-curve :a2 :e8 :x-scale 0 8 [[0.0 0.7]])
                         (param-curve :a3 :e7 :hue 0 8 [[0.0 0.5]])
                         (param-curve :a4 :e8 :uniform? 0 8 [[0.0 1.0]])
                         (param-curve :a5 :gone :hue 0 8 [[0.0 1.0]])])]
    (is (= #{[:e8 :x-scale] [:e7 :hue] [:e8 :uniform?]} (set (keys (replay/param-index cue (model/playing-items cue {})))))
        "a folder's effect (including boolean flag), in an effect group and off, and a track's; not a clip's or a gone effect")
    (is (close? {:e8 {:x-scale 0.7 :uniform? 1.0} :e7 {:hue 0.5}} (params-at cue 4)))))

(deftest index-stays-nil-for-a-param-only-show-test
  (let [cue (param-show [(param-curve :a3 :e7 :hue 0 32 [[0.0 0.0] [32.0 1.0]])])
        playing (model/playing-items cue {})]
    (is (nil? (replay/index cue playing)) "the replay index stays nil")
    (is (some? (replay/param-index cue playing)))
    (is (nil? (replay/param-index (param-show []) [])) "nothing to drive: nil")))

(deftest drawn-fader-curve-plays-as-recorded-test
  (let [cue (-> (model/normalize-timeline-cue
                 {:editor-type :timeline :timeline/length 16.0
                  :tracks [{:id :t1 :type :track :name "Track 1"}]
                  :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :enabled? true :effects []
                           :timeline/start 0.0 :timeline/duration 16.0}]})
                (model/apply-op {:op :add-fader-curve :track-id :t1 :slot :slider-1 :curve-track-id :tf :clip-id :af})
                (model/apply-op {:op :set-automation-points :clip-id :af :edit :add :point [8.0 0.0]})
                (model/apply-op {:op :trim-end :clip-id :af :to 12.0}))
        idx (replay/index cue (model/playing-items cue {}))]
    (is (some? idx) "the replay index is built")
    (is (= #{:slider-1} (:slots idx)))
    (is (= {:slider-1 1.0} (replay/automation-at idx 0.0)))
    (is (= {:slider-1 0.5} (replay/automation-at idx 4.0)))
    (is (= {:slider-1 0.0} (replay/automation-at idx 10.0)) "held after its last point, inside its span")
    (is (= {} (replay/automation-at idx 12.0)) "past its end it hands back to the live fader")))

(deftest a-recorded-press-ages-in-real-time-test
  (let [idx (index-of (show-of [[:hit 6.0 0.5]]))
        tempos [{:beat 0.0 :ms 0.0 :ms-per-beat 500.0} {:beat 8.0 :ms 4000.0 :ms-per-beat 1000.0}]
        hit (fn [beat opts] ((juxt :beats :ms) (:hit (replay/pulses-at idx beat (merge {:bpm 60.0} opts)))))]
    (is (= [2.0 1000.0] (hit 8.0 {:tempos tempos})) "the tempo has just halved: still a second old")
    (is (= [3.0 2000.0] (hit 9.0 {:tempos tempos})))
    (is (= [2.0 2000.0] (hit 8.0 {})) "one tempo throughout")))
