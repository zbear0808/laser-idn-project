(ns laser-show.services.open-sweep-test
  "Every number a saved show, cue or effect file holds, one per path shape, made ##NaN,
   ##Inf, text or nil, opened as Open (or a file's load) opens it and played on the show
   clock: no tick nor :input/sync may throw, and nothing that darkens every laser or
   stops the status may fail. A saved field the fixture doesn't hold isn't swept;
   settings.edn's are in settings-file-test/every-bad-number-reads-safe-test."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.show-time :as show-time]
            [laser-show.app]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.effects :as effects-handlers]
            [laser-show.events.handlers.grid :as grid]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.mtc :as mtc]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def ^:private replay-show #uuid "00000000-0000-4000-8000-0000000005f1")
(def ^:private recorded-show #uuid "00000000-0000-4000-8000-0000000005ec")
(def ^:private mtc-show #uuid "00000000-0000-4000-8000-0000000005f2")
(def ^:private cdj-show #uuid "00000000-0000-4000-8000-0000000005f3")
(def ^:private session #uuid "00000000-0000-4000-8000-0000000005d1")
(def ^:private zone-pattern-id #uuid "00000000-0000-4000-8000-0000000005f4")
(def ^:private cell-pattern-id #uuid "00000000-0000-4000-8000-0000000005f5")
(def ^:private cue-reroute-id #uuid "00000000-0000-4000-8000-0000000005f6")
(def ^:private cell-reroute-id #uuid "00000000-0000-4000-8000-0000000005f7")

(defn- sweep-reroute [id]
  {:id id :effect-id :reroute :enabled? true
   :params {:table {:auto/left :auto/odd :group/gone :auto/right :auto/right 7 "text" :auto/left}}})
(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})

(def ^:private bad-values [##NaN ##Inf "7" nil])

(def ^:private darkening-keys
  #{[:show-clock] [:routing] [:show-clock-status] [:vibe-step]})

(def ^:private zone-stage-keys
  #{[:zone-patterns :cue zone-pattern-id] [:zone-patterns :effects cell-pattern-id]
    [:zone-patterns :cue cue-reroute-id] [:zone-patterns :effects cell-reroute-id]})

(def ^:private tick-times-ns [0 100000000 1000000000 4000000000])

(defn- timeline [extra]
  (model/normalize-timeline-cue
   (merge {:editor-type :timeline
           :tracks [{:id :t :type :track}]
           :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                    :timeline/start 0.0 :timeline/duration 8.0}]}
          extra)))

(defn- sweep-ilda-file []
  (ilda-support/load-fixture! "laser-dac-test.ild"))

(defn- sweep-ilda-item [timing]
  (assoc (cue-chains/create-preset-instance :ilda {:params {:file (sweep-ilda-file) :timing timing}})
         :id (if (= :beats timing) #uuid "5a5a5a5a-0000-0000-0000-0000000001da" #uuid "5a5a5a5a-0000-0000-0000-0000000000da")))

(defn- base-state []
  (let [rig (rigs/rig-state 3 :groups {1 [:graphics] 3 [:crowd]})
        st (-> (domains/build-initial-state)
               (merge (select-keys rig [:projectors]))
               (update :zone-groups merge (:zone-groups rig))
               starter/apply-starter-cue-chains starter/apply-starter-vibes starter/apply-starter-effects
               (assoc-in [:timing :bpm] 120.0)
               (assoc-in [:chains :cue-chains [0 1]]
                         {:items [(cue-chains/create-preset-instance :circle)
                                  (cue-chains/create-preset-instance
                                   :circle {:effects [{:id #uuid "5a5a5a5a-0000-0000-0000-000000000001" :effect-id :translate
                                                       :enabled? true :params {:x 0.0 :y 0.0}
                                                       :keyframe-modulator {:enabled? true :driver :time :period 2.0
                                                                            :time-unit :beats :loop-mode :loop
                                                                            :edge-behavior :clamp :normalize? true
                                                                            :keyframes [{:position 0.0 :params {:x 0.0}}
                                                                                        {:position 1.0 :params {:x 0.5}}]}}]})]
                          :zone-patterns [(assoc (zone-patterns/preset-instance :random :cue) :id zone-pattern-id)
                                          (sweep-reroute cue-reroute-id)]})
               (assoc-in [:chains :cue-chains [2 2]] {:items [(sweep-ilda-item :fps)]})
               (assoc-in [:chains :cue-chains [6 5]] {:items [(cue-chains/create-preset-instance
                                                               :text {:params {:text "SWEEP" :motion :scroll :scroll-speed 0.5 :window 1.5}})]})
               (assoc-in [:chains :effect-chains [5 5]]
                         {:active? true :items [{:id #uuid "5a5a5a5a-0000-0000-0000-000000000002" :effect-id :set-color
                                                 :enabled? true :params {:red 1.0 :green 0.0 :blue 0.0}
                                                 :keyframe-modulator {:enabled? true :driver :point-index :period 4.0
                                                                      :time-unit :beats :loop-mode :loop
                                                                      :edge-behavior :clamp :normalize? true
                                                                      :repeats 2.0 :scroll 0.5
                                                                      :keyframes [{:position 0.0 :params {:red 1.0 :green 0.0 :blue 0.0}}
                                                                                  {:position 1.0 :params {:red 0.0 :green 0.0 :blue 1.0}}]}}]})
               (assoc-in [:chains :effect-chains [1 3]]
                         {:active? true :items [(assoc (zone-patterns/preset-instance :chase :cell) :id cell-pattern-id)
                                                (sweep-reroute cell-reroute-id)]})
               (assoc-in [:chains :shows]
                         (merge {replay-show (model/normalize-timeline-cue
                                              (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn")))
                                 mtc-show (timeline {:name "TC" :timeline/chase :mtc :timeline/tc-start 3600.0 :timeline/tc-fps 25
                                                     :timeline/tempo-bpm 120.0 :timeline/length 16.0})
                                 cdj-show (timeline {:name "Strobe" :timeline/chase :djlink :timeline/tempo-bpm 128.0
                                                     :show/anchor-ms 120 :show/track strobe :timeline/length 64.0
                                                     :items [(assoc (sweep-ilda-item :beats) :track-id :t
                                                                    :timeline/start 0.0 :timeline/duration 8.0)]})}
                                (update-vals (edn/read-string (slurp "test-resources/recorded-shows/recorded-show.edn"))
                                             model/normalize-timeline-cue)))
               (assoc-in [:backend :djlink :session] session))
        decks {:event/type :djlink/decks :session session :mixer? false :state st :time 0
               :decks {1 {:player 1 :loaded? true :track strobe :playing? true :on-air? true :master? true
                          :caps {:precise? true :metadata? true :beats? true}}}}]
    (:state (events/handle-event-pipeline decks))))

(defn- fold
  [k]
  (cond (integer? k) :i
        (#{replay-show recorded-show mtc-show cdj-show} k) k
        (uuid? k) :id
        (vector? k) :cell
        :else k))

(defn- number-paths
  [x path shape]
  (cond (number? x) [[shape path]]
        (map? x) (mapcat (fn [[k v]] (number-paths v (conj path k) (conj shape (fold k)))) x)
        (vector? x) (mapcat (fn [i v] (number-paths v (conj path i)
                                                    (conj shape (if (and (map? v) (keyword? (:type v)))
                                                                  [(:type v) (contains? v :take-id)]
                                                                  :i))))
                            (range) x)
        :else []))

(defn- swept-paths
  [files]
  (into (sorted-map)
        (for [[f data] files [shape p] (number-paths data [] [])]
          [(pr-str (into [f] shape)) (into [f] p)])))

(defn- play
  [st]
  (reduce (fn [s [k opts]] (update s :playback cue-timing/activate-cue k (random-uuid) opts))
          st
          (concat (for [cell (keys (get-in st [:chains :cue-chains]))] [cell {}])
                  (for [id [replay-show recorded-show mtc-show cdj-show]] [(shows/play-key id) {:timeline? true :start-beat 0.0}]))))

(defn- trouble
  [st]
  (state/init-state! st)
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (or (try (input-handlers/handle {:event/type :input/sync :state st}) nil
           (catch Throwable e (str ":input/sync: " (.getSimpleName (class e)))))
      (some (fn [t]
              (try (show-clock/tick! t) nil
                   (catch Throwable e
                     (str (.getSimpleName (class e)) " at "
                          (first (filter #(str/includes? (str %) "laser_show") (.getStackTrace e)))))))
            tick-times-ns)
      (not-empty (filterv (some-fn darkening-keys zone-stage-keys) (keys (output-errors/snapshot))))))

(deftest every-saved-number-made-bad-keeps-the-clock-running-test
  (with-redefs [mtc/decoder (constantly {:synced? true :heard-ns 0 :anchor-ns 0 :anchor-seconds 3602.0 :fps 25 :direction :forward})
                djlink/positions (constantly {1 {:ms 2000 :at-ns 0 :pitch 1.0 :playing? true :precise? true}})]
    (try
      (let [base (base-state)
            files (persistent/project-files base)
            swept (swept-paths files)
            leaves (vals swept)
            failures (for [p leaves b bad-values
                           :let [r (trouble (play (persistent/apply-loaded-project base (assoc-in files p b) "/tmp/x.zip")))]
                           :when r]
                       [p b r])]
        (is (< 80 (count leaves)) "the fixture holds the saved numbers")
        (is (every? (fn [kind] (some #(str/includes? % kind) (keys swept)))
                    ["[:group true]" "[:press true]" "[:press false]" "[:fx true]" "[:fx false]" "[:automation true]"
                     "[:automation false]" "[:blackout true]" "[:blackout false]" ":spans" ":timeline/offset"
                     ":zone-patterns :i :params :rate" ":zone-patterns :i :params :offset"
                     ":zone-patterns :i :params :width" ":zone-patterns :i :params :seed"
                     ":effect-chains :cell :items :i :params :rate" ":effect-chains :cell :items :i :params :offset"
                     ":zone-patterns :i :params :table :auto/right"
                     ":keyframe-modulator :period" ":keyframe-modulator :repeats" ":keyframe-modulator :scroll"
                     "[:preset false] :effects :i :automation :x-scale" ":tracks [:track false] :effects :i :params :hue"
                     ":cue-chains :cell :items [:preset false] :params :fps"
                     "[:preset false] :params :beats" "[:preset false] :params :file :frames"
                     "[:preset false] :params :scroll-speed" "[:preset false] :params :window"])
            "every item a pass writes, on a take's lane and the main one, a take's spans and an offset, a cue's and a cell's zone pattern's numbers, a keyframe animation's period, repeats and scroll, an envelope's points and a track effect's param")
        (is (nil? (trouble (play (persistent/apply-loaded-project base files "/tmp/x.zip")))) "the show as saved")
        (is (empty? failures) (str/join "\n" (map pr-str failures)))
        (is (empty? (for [b bad-values
                          :let [r (trouble (play (assoc-in (persistent/apply-loaded-project base files "/tmp/x.zip")
                                                           [:timing :bpm] b)))]
                          :when r]
                      [b r]))
            "a bad BPM in app state, past the one Open reads (persistent/opened-bpm)")
        (is (empty? (for [b [nil "GHOST.ild" 7 {:sha 7} {:sha "not-a-file"} {:sha nil :name 3}]
                          :let [r (trouble (play (persistent/apply-loaded-project
                                                  base (assoc-in files ["content.edn" :chains :cue-chains [2 2] :items 0 :params :file] b)
                                                  "/tmp/x.zip")))]
                          :when r]
                      [b r]))
            "an ILDA clip's file made bad costs only its own cue")
        (is (empty? (for [b [nil 7 ##NaN {:text "x"} ["A"] (apply str (repeat 5000 "W")) "A𠀡B🏴󠁧󠁢󠁥󠁮󠁧󠁿"]
                          :let [r (trouble (play (persistent/apply-loaded-project
                                                  base (assoc-in files ["content.edn" :chains :cue-chains [6 5] :items 0 :params :text] b)
                                                  "/tmp/x.zip")))]
                          :when r]
                      [b r]))
            "a Text item's text made bad costs nothing: it draws the default, or its first 64 characters")
        (is (empty? (let [items (get-in files ["content.edn" :chains :shows recorded-show :items])
                          i (first (keep-indexed (fn [i item] (when (some :automation (:effects item)) i)) items))]
                      (for [b [5 "x" [:x-scale] {:x-scale true} ##NaN]
                            p [["content.edn" :chains :shows recorded-show :items i :effects 0 :automation-off]
                               ["content.edn" :chains :shows recorded-show :tracks 3 :effects 0 :automation-off]]
                            :let [r (trouble (play (persistent/apply-loaded-project base (assoc-in files p b) "/tmp/x.zip")))]
                            :when r]
                        [p b r])))
            "an :automation-off that isn't a set of keywords, on a clip's effect or a track's, costs nothing")
        (is (empty? (for [b ["abc" 5 [1200 800] nil]
                          :let [r (try (trouble (play (persistent/apply-loaded-project
                                                       base (assoc-in files ["project-metadata.edn" :config :window] b)
                                                       "/tmp/x.zip")))
                                       (catch Exception e (str "Open: " (.getSimpleName (class e)))))]
                          :when r]
                      [b r]))
            "a window a show still holds, of any kind, opens"))
      (finally
        (output-errors/clear!)
        (show-time/reset-runtime!)))))

(defn- load-cue-text
  [st text]
  (let [{:keys [cell error]} (cell-file/cue-of text "Sweep.edn")]
    (if error
      st
      (:state (grid/handle {:event/type :grid/cue-file-read :col 3 :row 3 :cell cell
                                     :document-id (get-in st [:project :document-id]) :state st})))))

(deftest every-cue-file-number-made-bad-keeps-the-clock-running-test
  (with-redefs [mtc/decoder (constantly {:synced? true :heard-ns 0 :anchor-ns 0 :anchor-seconds 3602.0 :fps 25 :direction :forward})
                djlink/positions (constantly {1 {:ms 2000 :at-ns 0 :pitch 1.0 :playing? true :precise? true}})]
    (try
      (let [base (base-state)
            docs (for [at [[0 1] [2 2] [6 5]]
                       :let [cell (get-in base [:chains :cue-chains at])]]
                   (cell-file/cue-doc cell "Sweep" (update-vals (ilda/files-in cell) :name)))
            leaves (for [doc docs [_ p] (number-paths doc [] [])] [doc p])
            failures (for [[doc p] leaves b bad-values
                           :let [r (trouble (play (load-cue-text base (pr-str (assoc-in doc p b)))))]
                           :when r]
                       [p b r])]
        (is (< 20 (count leaves)) "the cue files hold numbers: a keyframe animation, an ILDA clip, a text")
        (is (every? #(some? (get-in (load-cue-text base (pr-str %)) [:chains :cue-chains [3 3]])) docs) "each loads as saved")
        (is (nil? (trouble (play (reduce load-cue-text base (map pr-str docs))))) "the cues as saved")
        (is (empty? failures) (str/join "\n" (map pr-str failures))))
      (finally
        (output-errors/clear!)
        (show-time/reset-runtime!)))))

(defn- load-effects-text
  [st text]
  (let [{:keys [cell error]} (cell-file/effects-of text "Sweep.edn")]
    (if error
      st
      (-> (:state (effects-handlers/handle {:event/type :effects/file-read :col 4 :row 4 :cell cell
                                            :document-id (get-in st [:project :document-id]) :state st}))
          (assoc-in [:chains :effect-chains [4 4] :active?] true)))))

(deftest every-effect-file-number-made-bad-keeps-the-clock-running-test
  (try
    (let [base (base-state)
          docs (for [at [[5 5] [1 3]]]
                 (cell-file/effects-doc (get-in base [:chains :effect-chains at]) "Sweep"))
          leaves (for [doc docs [_ p] (number-paths doc [] [])] [doc p])
          failures (for [[doc p] leaves b bad-values
                         :let [r (trouble (play (load-effects-text base (pr-str (assoc-in doc p b)))))]
                         :when r]
                     [p b r])]
      (is (< 10 (count leaves)) "the effect files hold numbers: a spatial keyframe animation, a zone pattern")
      (is (every? #(some? (get-in (load-effects-text base (pr-str %)) [:chains :effect-chains [4 4]])) docs) "each loads as saved")
      (is (empty? failures) (str/join "\n" (map pr-str failures))))
    (finally
      (output-errors/clear!)
      (show-time/reset-runtime!))))

(deftest every-swept-show-saves-again-test
  (let [dir (test-files/temp-dir! "sweep-saves")
        base (base-state)
        files (persistent/project-files base)
        leaves (vals (swept-paths files))]
    (try
      (doseq [b [##NaN ##Inf]
              :let [opened (persistent/apply-loaded-project base (reduce #(assoc-in %1 %2 b) files leaves) "/tmp/x.zip")]]
        (is (= {:saved? true} (persistent/write-project! (str (io/file dir "swept.zip")) (persistent/project-files opened)))
            (str "every swept number " b ", opened and saved again")))
      (finally
        (test-files/delete-tree! dir)))))
