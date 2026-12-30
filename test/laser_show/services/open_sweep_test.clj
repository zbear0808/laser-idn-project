(ns laser-show.services.open-sweep-test
  "Every number a saved show, cue or effect file holds, one per path shape, made each of
   sweep/bad-values, opened as Open (or a file's load) opens it and played on the clock:
   nothing may throw, the editor's still included, darken every laser or stop the status, and no tick may pass
   tick-limits. A field the fixture doesn't hold isn't swept; settings.edn's are in
   settings-file-test/every-bad-number-reads-safe-test."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.show-time :as show-time]
            [laser-show.app]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.handlers.effects :as effects-handlers]
            [laser-show.events.handlers.grid :as grid]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.mtc :as mtc]
            [laser-show.services.editor-picture :as editor-picture]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.grid :as grid-layout]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.alloc :as alloc]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.open-sweep :as sweep]
            [laser-show.timeline.shows :as shows])
  (:import [java.lang.management ManagementFactory]))

(def ^:private darkening-keys
  #{[:show-clock] [:routing] [:show-clock-status] [:vibe-step]})

(def ^:private zone-stage-keys
  #{[:reroutes :cue sweep/cue-reroute-id] [:reroutes :effects sweep/cell-reroute-id]})

(def ^:private tick-times-ns [0 100000000 1000000000 4000000000])

(def ^:private tick-limits
  {:bytes 64000000 :cpu-ns 2000000000})

(defn- cpu-ns
  ^long []
  (.getCurrentThreadCpuTime (ManagementFactory/getThreadMXBean)))

(defn- tick-trouble
  [t]
  (let [bytes-before (alloc/allocated-bytes)
        cpu-before (cpu-ns)
        thrown (try (show-clock/tick! t) nil
                    (catch Throwable e
                      (str (.getSimpleName (class e)) " at "
                           (first (filter #(str/includes? (str %) "laser_show") (.getStackTrace e))))))
        took {:bytes (- (alloc/allocated-bytes) bytes-before) :cpu-ns (- (cpu-ns) cpu-before)}]
    (or thrown
        (when (some (fn [[k limit]] (< limit (took k))) tick-limits)
          (str "a tick took " took)))))

(defn- play
  [st]
  (reduce (fn [s [k opts]] (update s :playback cue-timing/activate-cue k (random-uuid) opts))
          st
          (concat (for [id (vals (get-in st [:grid :cues]))] [(grid-layout/cue-key id) {}])
                  (for [id [sweep/replay-show sweep/recorded-show sweep/mtc-show sweep/cdj-show]] [(shows/play-key id) {:timeline? true :start-beat 0.0}]))))

(defn- still-trouble
  [st]
  (some (fn [[id show]]
          (let [st (assoc-in st [:ui :timeline-editor id] {:cursor-beat 1.0 :selection (set (map :id (:items show)))})
                {:keys [beat]} (try (editor-picture/picture st nil id nil)
                                    (catch Throwable _ nil))]
            (when-not (number? beat) (str "a still of " id " throws"))))
        (get-in st [:chains :shows])))

(defn- trouble
  [st]
  (state/init-state! st)
  (show-time/reset-runtime!)
  (output-errors/clear!)
  (or (try (input-handlers/handle {:event/type :input/sync :state st}) nil
           (catch Throwable e (str ":input/sync: " (.getSimpleName (class e)))))
      (some tick-trouble tick-times-ns)
      (still-trouble st)
      (some (fn [id]
              (let [lead ((me/lead-ms-of id))]
                (when-not (and (int? lead) (<= 5 lead 250)) (str id "'s lead is " (pr-str lead)))))
            (keys (:projectors st)))
      (not-empty (filterv (some-fn darkening-keys zone-stage-keys) (keys (output-errors/snapshot))))))

(defn- trouble-or-a-dark-cue
  [st]
  (or (trouble st)
      (not-empty (filterv #(= :render (first %)) (keys (output-errors/snapshot))))))

(deftest every-saved-number-made-bad-keeps-the-clock-running-test
  (with-redefs [mtc/decoder (constantly {:synced? true :heard-ns 0 :anchor-ns 0 :anchor-seconds 3602.0 :fps 25 :direction :forward})
                djlink/positions (constantly {1 {:ms 2000 :at-ns 0 :pitch 1.0 :playing? true :precise? true}})]
    (try
      (let [base (sweep/base-state)
            files (persistent/project-files base)
            swept (sweep/swept-paths files)
            leaves (vals swept)
            failures (for [p leaves b sweep/bad-values
                           :let [r (trouble (play (persistent/apply-loaded-project base (assoc-in files p b) "/tmp/x.zip")))]
                           :when r]
                       [p b r])]
        (is (< 80 (count leaves)) "the fixture holds the saved numbers")
        (is (every? (fn [kind] (some #(str/includes? % kind) (keys swept)))
                    ["[:group true]" "[:press true]" "[:press false]" "[:fx true]" "[:fx false]"
                     "[:blackout true]" "[:blackout false]" ":spans" ":timeline/offset"
                     ":reroutes :i :params :table :auto/right"
                     ":cue-chains :id :target-steps :rate" ":cue-chains :id :target-steps :offset"
                     ":keyframe-modulator :period" ":keyframe-modulator :repeats" ":keyframe-modulator :scroll"
                     ":master :automation :slider-1" ":master :automation :slider-2"
                     "[:track false] :effects :i :automation :hue"
                     "[:preset false] :effects :i :automation :x-scale" ":tracks [:track false] :effects :i :params :hue"
                     ":cue-chains :id :items [:preset false] :params :fps"
                     "[:preset false] :params :beats" "[:preset false] :params :file :frames"
                     "[:preset false] :params :scroll-speed" "[:preset false] :params :window"
                     "[:preset false] :params :phase-speed" "[:preset false] :params :x2-freq"
                     "[:preset false] :params :b2-x-ofs"
                     "[:preset false] :params :num-points" "[:preset false] :params :spikes"
                     "[:preset false] :params :repeats-per-beam"
                     ":projector-effects :p1 :items :i :params :mesh :points :i :i"])
            "every item a pass writes, on a take's lane and the main one, a take's spans and an offset, a cue's Reroute's table and a cue's steps' numbers, a keyframe animation's period, repeats and scroll, the Master's and a clip's and a track's envelope's points, a track effect's param, a Grid Warp's mesh and a shape's counts")
        (is (nil? (trouble (play (persistent/apply-loaded-project base files "/tmp/x.zip")))) "the show as saved")
        (is (empty? failures) (str/join "\n" (map pr-str failures)))
        (is (empty? (for [b sweep/bad-values
                          :let [r (trouble (play (assoc-in (persistent/apply-loaded-project base files "/tmp/x.zip")
                                                           [:timing :bpm] b)))]
                          :when r]
                      [b r]))
            "a bad BPM in app state, past the one Open reads (persistent/opened-bpm)")
        (is (empty? (for [b [nil "GHOST.ild" 7 {:sha 7} {:sha "not-a-file"} {:sha nil :name 3}]
                          :let [r (trouble (play (persistent/apply-loaded-project
                                                  base (assoc-in files ["content.edn" :chains :cue-chains (tg/cid 2 2) :items 0 :params :file] b)
                                                  "/tmp/x.zip")))]
                          :when r]
                      [b r]))
            "an ILDA clip's file made bad costs only its own cue")
        (is (empty? (for [b [nil "x" 7 {:rows 7 :steps "x"} {:rows [:auto/left] :steps [7 [8] nil]} {:rate {:type :sine}}
                             {:rows [:auto/left] :steps [[:auto/left]] :step-on "hit" :clock 3 :restart-on 9}
                             {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 1e300}
                             {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate -1e300}
                             {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :offset 1e19}]
                          :let [r (trouble-or-a-dark-cue (play (persistent/apply-loaded-project
                                                  base (assoc-in files ["content.edn" :chains :cue-chains (tg/cid 3 2) :target-steps] b)
                                                  "/tmp/x.zip")))]
                          :when r]
                      [b r]))
            "a cue's target steps made bad, whole or in part, cost nothing")
        (is (empty? (for [b [nil 7 ##NaN {:text "x"} ["A"] (apply str (repeat 5000 "W")) "A𠀡B🏴󠁧󠁢󠁥󠁮󠁧󠁿"]
                          :let [r (trouble (play (persistent/apply-loaded-project
                                                  base (assoc-in files ["content.edn" :chains :cue-chains (tg/cid 6 5) :items 0 :params :text] b)
                                                  "/tmp/x.zip")))]
                          :when r]
                      [b r]))
            "a Text item's text made bad costs nothing: it draws the default, or its first 64 characters")
        (is (empty? (for [b [#{##NaN ##Inf "7" nil -1 2.5 2} [##NaN 2] "x" 7 ##NaN nil {2 true}]
                          :let [r (try (trouble (play (persistent/apply-loaded-project
                                                       base (assoc-in files ["project-metadata.edn" :grid :one-at-a-time] b)
                                                       "/tmp/x.zip")))
                                       (catch Exception e (str "Open: " (.getSimpleName (class e)))))]
                          :when r]
                      [b r]))
            "one-at-a-time columns made bad, whole or in part, cost nothing")
        (is (empty? (for [b [nil 7 ##NaN "simplex" :comic {:font :simplex} ["A"]]
                          :let [r (trouble (play (persistent/apply-loaded-project
                                                  base (assoc-in files ["content.edn" :chains :cue-chains (tg/cid 6 5) :items 0 :params :font] b)
                                                  "/tmp/x.zip")))]
                          :when r]
                      [b r]))
            "a Text item's font made bad costs nothing: it draws in NewStroke")
        (is (empty? (let [items (get-in files ["content.edn" :chains :shows sweep/recorded-show :items])
                          i (first (keep-indexed (fn [i item] (when (some :automation (:effects item)) i)) items))]
                      (for [b [5 "x" [:x-scale] {:x-scale true} ##NaN]
                            p [["content.edn" :chains :shows sweep/recorded-show :items i :effects 0 :automation-off]
                               ["content.edn" :chains :shows sweep/recorded-show :tracks 3 :effects 0 :automation-off]]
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
      (let [base (sweep/base-state)
            docs (for [at [[0 1] [2 2] [6 5]]
                       :let [cell (tg/cue-at base at)]]
                   (cell-file/cue-doc cell "Sweep" (update-vals (ilda/files-in cell) :name)))
            leaves (for [doc docs [_ p] (sweep/number-paths doc [] [])] [doc p])
            failures (for [[doc p] leaves b sweep/bad-values
                           :let [r (trouble (play (load-cue-text base (pr-str (assoc-in doc p b)))))]
                           :when r]
                       [p b r])]
        (is (< 20 (count leaves)) "the cue files hold numbers: a keyframe animation, an ILDA clip, a text")
        (is (every? #(some? (tg/cue-at (load-cue-text base (pr-str %)) [3 3])) docs) "each loads as saved")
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
          (tg/assoc-fx-in [4 4] [:active?] true)))))

(deftest every-effect-file-number-made-bad-keeps-the-clock-running-test
  (try
    (let [base (sweep/base-state)
          docs (for [at [[5 5] [1 3]]]
                 (cell-file/effects-doc (tg/fx-at base at) "Sweep"))
          leaves (for [doc docs [_ p] (sweep/number-paths doc [] [])] [doc p])
          failures (for [[doc p] leaves b sweep/bad-values
                         :let [r (trouble (play (load-effects-text base (pr-str (assoc-in doc p b)))))]
                         :when r]
                     [p b r])]
      (is (< 10 (count leaves)) "the effect files hold numbers: a spatial keyframe animation, a Reroute")
      (is (every? #(some? (tg/fx-at (load-effects-text base (pr-str %)) [4 4])) docs) "each loads as saved")
      (is (empty? failures) (str/join "\n" (map pr-str failures))))
    (finally
      (output-errors/clear!)
      (show-time/reset-runtime!))))

(deftest every-swept-show-saves-again-test
  (let [dir (test-files/temp-dir! "sweep-saves")
        base (sweep/base-state)
        files (persistent/project-files base)
        leaves (vals (sweep/swept-paths files))]
    (try
      (doseq [b [##NaN ##Inf]
              :let [opened (persistent/apply-loaded-project base (reduce #(assoc-in %1 %2 b) files leaves) "/tmp/x.zip")]]
        (is (= {:saved? true} (persistent/write-project! (str (io/file dir "swept.zip")) (persistent/project-files opened)))
            (str "every swept number " b ", opened and saved again")))
      (finally
        (test-files/delete-tree! dir)))))
