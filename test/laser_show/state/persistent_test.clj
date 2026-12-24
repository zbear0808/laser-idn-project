(ns laser-show.state.persistent-test
  "Tests for the persistence system refactoring.
   
   Verifies that:
   - All critical state is saved
   - Files are organized correctly
   - Load/save round-trips work"
  (:require [laser-show.state.grid :as grid-layout]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.grid :as tg] [clojure.edn]
            [clojure.walk]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as ilda-store]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.animation.keyframes :as kf]
            [laser-show.output.jar-builder :as jar]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.state.rig-store :as rig-store]
            [laser-show.state.serialization :as ser]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.timeline.model :as model]
            [laser-show.vibes.engine :as engine]
            [clojure.java.io :as io])
  (:import [clojure.lang ExceptionInfo]
           [java.io File IOException]
           [java.nio.file AtomicMoveNotSupportedException Files]
           [javafx.event ActionEvent]))

(def test-project-file "test-output/test-project.zip")

(defn cleanup-test-files [f]
  (let [file (io/file test-project-file)
        dir (io/file "test-output")]
    (when (.exists file)
      (.delete file))
    (when-not (.exists dir)
      (.mkdirs dir)))
  (f)
  (let [file (io/file test-project-file)]
    (when (.exists file)
      (.delete file))))

(use-fixtures :each cleanup-test-files ilda-support/with-empty-store)

(defn test-state []
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 140.0)
      (tg/assoc-cue-in [0 0] [:items] [{:type :preset
                                        :id #uuid "11111111-1111-1111-1111-111111111111"
                                        :preset-id :test-preset
                                        :params {:size 1.0}
                                        :effects []
                                        :enabled? true}])
      (tg/assoc-fx-in [0 0] [:items] [{:type :effect
                                        :id #uuid "22222222-2222-2222-2222-222222222222"
                                        :effect-id :test-effect
                                        :params {:amount 0.5}
                                        :enabled? true}])
      (assoc-in [:projectors :test-proj]
                {:name "Test Projector"
                 :host "192.168.1.100"
                 :port 7255
                 :enabled? true
                 :zone-groups []
                 :exclude-from-all? false})))

(defn- save!
  [state zip-path]
  (when (:saved? (persistent/write-project! zip-path (persistent/project-files state)))
    (persistent/mark-saved state zip-path (System/currentTimeMillis))))

(defn- open
  [state zip-path]
  (when-let [contents (persistent/read-project zip-path)]
    (persistent/apply-loaded-project state contents zip-path)))

(deftest test-file-structure
  (testing "Zip file structure uses 3 internal files"
    (is (= 3 (count persistent/zip-filenames)))
    (is (contains? persistent/zip-filenames :project-metadata))
    (is (contains? persistent/zip-filenames :hardware))
    (is (contains? persistent/zip-filenames :content))))

(deftest test-persistence-mapping
  (testing "Persistence mapping includes all critical state"
    (let [mapping persistent/persistent-state-mapping]
      
      (testing "project-metadata includes config, timing, and grid"
        (let [paths (get-in mapping [:project-metadata :paths])]
          (is (some #(= (:path %) [:config]) paths))
          (is (some #(= (:path %) [:timing]) paths))
          (is (some #(= (:path %) [:grid]) paths))))
      
      (testing "hardware includes projectors, virtual-projectors, and zone-groups"
        (let [paths (get-in mapping [:hardware :paths])]
          (is (some #(= (:path %) [:projectors]) paths))
          (is (some #(= (:path %) [:virtual-projectors]) paths))
          (is (some #(= (:path %) [:zone-groups]) paths))))
      
      (testing "content includes all chain types"
        (let [paths (get-in mapping [:content :paths])]
          (is (some #(= (:path %) [:chains :cue-chains]) paths))
          (is (some #(= {:path [:chains :shows] :owner :show} %) paths) "the timeline show library")
          (is (some #(= (:path %) [:chains :effect-chains]) paths))
          (is (some #(= (:path %) [:chains :projector-effects]) paths)))))))

(deftest test-save-project
  (testing "Save project creates zip file with correct contents"
    (is (save! (test-state) test-project-file))
    
    (testing "Zip file is created"
      (is (.exists (io/file test-project-file))))
    
    (testing "Zip contains all 3 EDN files"
      (let [zip-contents (ser/load-from-zip test-project-file)]
        (is (contains? zip-contents "project-metadata.edn"))
        (is (contains? zip-contents "hardware.edn"))
        (is (contains? zip-contents "content.edn"))))
    
    (testing "project-metadata.edn contains expected data"
      (let [zip-contents (ser/load-from-zip test-project-file)
            data (get zip-contents "project-metadata.edn")]
        (is (contains? data :config))
        (is (contains? data :timing))
        (is (= 140.0 (get-in data [:timing :bpm])))
        (is (contains? data :grid))
        (is (not (contains? (:grid data) :size)) "the grid's size follows from its cues")))
    
    (testing "hardware.edn contains expected data"
      (let [zip-contents (ser/load-from-zip test-project-file)
            data (get zip-contents "hardware.edn")]
        (is (contains? data :projectors))
        (is (contains? (:projectors data) :test-proj))
        (is (= [] (get-in data [:projectors :test-proj :zone-groups])))))
    
    (testing "content.edn contains expected data"
      (let [zip-contents (ser/load-from-zip test-project-file)
            data (get zip-contents "content.edn")]
        (is (contains? data :chains))
        (is (contains? (get-in data [:chains :cue-chains]) (tg/cid 0 0)))
        (is (= 1 (count (get-in data (tg/cue-path data [0 0] :items)))))
        (is (contains? (get-in data [:chains :effect-chains]) (tg/fid 0 0)))
        (is (= 1 (count (get-in data [:chains :effect-chains (tg/fid 0 0) :items]))))))))

(deftest a-filled-show-round-trips-test
  (let [macros {[:midi 0 7] :slider-1 [:osc "/fader/2"] :slider-2 [:gamepad 0 :trigger-left] :slider-2}
        reroute {:id #uuid "00000000-0000-0000-0000-0000000000a1" :effect-id :reroute :enabled? true
                 :params {:table {:auto/left :auto/right}}}
        steps {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right] []]
               :rate 2.0 :offset 0.0 :step-on :hit :clock :cue :restart-on :own}
        cell-reroute {:id #uuid "00000000-0000-0000-0000-0000000000c1" :effect-id :reroute :enabled? true
                      :params {:table {:all :auto/odd}}}
        saved (-> (test-state)
                  (starter/apply-starter-vibes)
                  (starter/apply-starter-effects)
                  (assoc-in [:config :vibes :settings :quick-tap-ms] 120)
                  (assoc-in [:config :vibes :library :vibe-2 :hit :mode] :sustain)
                  (assoc-in [:config :input :macro-map] macros)
                  (assoc-in [:grid :column-targets] {0 :auto/left 2 [:auto/right :graphics]})
                  (assoc-in [:grid :one-at-a-time] #{2})
                  (assoc-in [:config :default-target] :auto/center)
                  (tg/assoc-cue-in [0 0] [:reroutes] [reroute])
                  (tg/with-cue [1 0] {:items [] :target-steps steps})
                  (tg/with-fx [2 1] {:active? false :items [cell-reroute]}))
        _ (is (save! saved test-project-file))
        loaded (open (domains/build-initial-state) test-project-file)]
    (doseq [path [[:timing :bpm] [:grid :column-targets] [:grid :one-at-a-time] [:grid :cues] [:grid :effects] [:config :default-target]
                  [:config :vibes] [:config :input :macro-map]
                  (tg/cue-path saved [0 0]) (tg/cue-path saved [1 0]) [:chains :effect-chains]]]
      (is (= (get-in saved path) (get-in loaded path)) (pr-str path)))
    (is (false? (get-in loaded [:project :dirty?])))
    (is (= {} (:projectors loaded)) "the rig the load found: none")
    (is (= (get-in saved [:projectors :test-proj]) (get-in (ser/load-from-zip test-project-file) ["hardware.edn" :projectors :test-proj]))
        "and the zip's copy of the projector, as it was")))

(deftest show-config-keys-pin-test
  (is (= #{:preview :input :cue :default-target :vibes}
         (set (keys (get-in (persistent/default-show-files (persistent/default-show-state (domains/build-initial-state)))
                            ["project-metadata.edn" :config]))))))

(deftest no-machine-key-ships-in-a-show-test
  (let [s (-> (test-state)
              (assoc-in [:config :timecode] {:source :ltc})
              (assoc-in [:config :osc :enabled?] true)
              (assoc-in [:config :djlink :enabled?] true)
              (assoc-in [:ui :window-size] {:width 1300.0 :height 850.0}))]
    (doseq [[what files] [["a show" (persistent/project-files s)] ["the default show" (persistent/default-show-files s)]]
            [member data] files]
      (is (not-any? #(contains? (:config data) %) (conj domains/machine-config-keys :grid :idn)) (str what " " member)))))

(deftest a-file-without-targets-has-none-test
  (let [show (-> (domains/build-initial-state)
                 (assoc-in [:grid :column-targets] {0 :auto/left})
                 (assoc-in [:config :default-target] :auto/center))
        without (-> (persistent/project-files show)
                    (update-in ["project-metadata.edn" :grid] dissoc :column-targets)
                    (update-in ["project-metadata.edn" :config] dissoc :default-target))
        loaded (persistent/apply-loaded-project show without "without.zip")]
    (is (= {} (get-in loaded [:grid :column-targets])))
    (is (nil? (get-in loaded [:config :default-target])))))

(deftest one-at-a-time-round-trips-test
  (let [saved (-> (test-state) (assoc-in [:grid :one-at-a-time] #{2 5}))
        _ (is (save! saved test-project-file))
        loaded (open (domains/build-initial-state) test-project-file)]
    (is (= #{2 5} (get-in (ser/load-from-zip test-project-file) ["project-metadata.edn" :grid :one-at-a-time]))
        "in the [:grid] row of project-metadata.edn")
    (is (= #{2 5} (get-in loaded [:grid :one-at-a-time])))
    (is (false? (get-in loaded [:project :dirty?])))
    (is (= #{} (get-in (persistent/default-show-state loaded) [:grid :one-at-a-time])) "File > New: none")
    (is (= #{} (get-in (persistent/default-show-state loaded nil) [:grid :one-at-a-time])) "an empty show: none")))

(deftest opened-columns-keeps-only-columns-test
  (let [files (persistent/project-files (test-state))
        opened (fn [v] (get-in (persistent/apply-loaded-project
                                (domains/build-initial-state)
                                (assoc-in files ["project-metadata.edn" :grid :one-at-a-time] v)
                                test-project-file)
                               [:grid :one-at-a-time]))]
    (is (= #{2} (opened #{2 "x" -1 2.5})))
    (is (= #{2} (opened [2 2])) "any collection opens as a set")
    (is (= #{} (opened "x")))
    (is (= #{} (opened nil)))
    (is (= #{} (opened 3)) "a number is no collection")
    (is (= #{} (get-in (persistent/apply-loaded-project
                        (domains/build-initial-state)
                        (update-in files ["project-metadata.edn" :grid] dissoc :one-at-a-time)
                        test-project-file)
                       [:grid :one-at-a-time]))
        "a file without the key: none")))

(deftest a-saved-bpm-that-is-not-a-finite-positive-number-opens-as-the-default-test
  (let [files (persistent/project-files (test-state))
        opened (fn [bpm] (get-in (persistent/apply-loaded-project
                                  (domains/build-initial-state)
                                  (assoc-in files ["project-metadata.edn" :timing :bpm] bpm)
                                  test-project-file)
                                 [:timing :bpm]))]
    (doseq [bad [##NaN ##Inf ##-Inf "140" nil 0.0 -90.0]]
      (is (= domains/default-bpm (opened bad)) (pr-str bad)))
    (is (= 140.0 (opened 140.0)))
    (is (= 128.0 (opened 128)) "a whole number opens as a double")))

(deftest rig-is-saved-with-the-hardware-test
  (let [rig {:order [:p2 :p1] :middle :both :split-width 0.6}
        here {:order [:p9] :middle :none :split-width 0.9}
        saved (assoc (domains/build-initial-state) :rig rig)
        files (persistent/project-files saved)]
    (is (= rig (get-in files ["hardware.edn" :rig])) "in hardware.edn, beside the projectors")
    (is (:saved? (persistent/write-project! test-project-file files)))
    (testing "Open leaves this machine's rig as it is: the zip's is only a copy"
      (let [on-another-rig (history/mark-clean (assoc (domains/build-initial-state) :rig here))
            loaded (persistent/apply-loaded-project on-another-rig
                                                    (persistent/read-project test-project-file)
                                                    test-project-file)]
        (is (identical? (:rig on-another-rig) (:rig loaded)))
        (is (false? (get-in loaded [:project :dirty?])))))
    (testing "File > New keeps the rig"
      (is (identical? (:rig saved) (:rig (persistent/default-show-state saved)))))))

(deftest test-obsolete-domains-removed
  (testing "Obsolete domains are not in registered domains"
    (let [domains (domains/build-initial-state)]
      (is (not (contains? domains :cues)))
      (is (not (contains? domains :cue-lists)))
      (is (not (contains? domains :effect-registry))))))

(def ^:private u1 #uuid "00000000-0000-0000-0000-000000000001")
(def ^:private u2 #uuid "00000000-0000-0000-0000-000000000002")
(def ^:private track-1 #uuid "00000000-0000-0000-0000-0000000000f1")
(def ^:private track-2 #uuid "00000000-0000-0000-0000-0000000000f2")

(deftest load-normalizes-timeline-cues-and-stays-clean-test
  (let [track-id #uuid "33333333-3333-3333-3333-333333333333"
        untimed {:editor-type :timeline
                 :tracks [{:id track-id :type :track :name "T" :muted? true}]
                 :items [{:type :preset :id #uuid "44444444-4444-4444-4444-444444444444"
                          :preset-id :circle :effects [] :enabled? true}]}
        saved (tg/with-cue (domains/build-initial-state) [0 0] untimed)]
    (is (:saved? (persistent/write-project! test-project-file (persistent/project-files saved))))
    (let [loaded (persistent/apply-loaded-project (domains/build-initial-state)
                                                  (persistent/read-project test-project-file)
                                                  test-project-file)
          cue (get-in loaded (tg/cue-path loaded [0 0]))]
      (is (= 0.0 (get-in cue [:items 0 :timeline/start])))
      (is (= 4.0 (get-in cue [:items 0 :timeline/duration])))
      (is (= track-id (get-in cue [:items 0 :track-id])))
      (is (true? (get-in cue [:tracks 0 :muted?])) "a muted track stays muted")
      (is (false? (get-in loaded [:project :dirty?])) "loading doesn't make the project unsaved"))
    (testing "an untimed show in the library opens normalized, and clean"
      (let [saved (assoc-in (domains/build-initial-state) [:chains :shows u1] (assoc untimed :name "Untimed"))]
        (is (:saved? (persistent/write-project! test-project-file (persistent/project-files saved))))
        (let [loaded (persistent/apply-loaded-project (domains/build-initial-state)
                                                      (persistent/read-project test-project-file)
                                                      test-project-file)
              show (get-in loaded [:chains :shows u1])]
          (is (= "Untimed" (:name show)))
          (is (= 0.0 (get-in show [:items 0 :timeline/start])))
          (is (= 4.0 (get-in show [:items 0 :timeline/duration])))
          (is (= track-id (get-in show [:items 0 :track-id])))
          (is (true? (get-in show [:tracks 0 :muted?])))
          (is (false? (get-in loaded [:project :dirty?])) "normalized before the saved baseline")
          (is (empty? (get-in loaded [:history :undo-stack]))))))))

(def ^:private library
  {u1 {:name "One More Time" :editor-type :timeline
       :show/info {:artist "Daft Punk" :album "Discovery" :key "F#m" :genre "House"}
       :timeline/tempo-bpm 122.7 :timeline/tc-start 3600.0 :timeline/tc-fps 25 :timeline/chase :mtc
       :tracks [{:id track-1 :type :track :name "Track 1" :muted? true}]
       :items [{:id #uuid "00000000-0000-0000-0000-0000000000c1" :type :preset :preset-id :circle
                :track-id track-1 :timeline/start 0.0 :timeline/duration 16.0}]}
   u2 {:name "Around the World" :editor-type :timeline
       :show/info {:artist "Daft Punk"}
       :tracks [{:id track-2 :type :track :name "Track 1"}]
       :items []}})

(deftest shows-survive-save-and-load-test
  (let [saved (-> (test-state)
                  (assoc-in [:chains :shows] library)
                  history/mark-clean)
        files (persistent/project-files saved)]
    (is (= library (get-in files ["content.edn" :chains :shows])) "in content.edn, beside the grids")
    (is (:saved? (persistent/write-project! test-project-file files)) "#uuid keys print and read back")
    (is (= files (persistent/read-project test-project-file)))
    (let [loaded (persistent/apply-loaded-project (domains/build-initial-state)
                                                  (persistent/read-project test-project-file)
                                                  test-project-file)]
      (is (= library (get-in loaded [:chains :shows])))
      (is (every? uuid? (keys (get-in loaded [:chains :shows]))))
      (is (true? (get-in loaded [:chains :shows u1 :tracks 0 :muted?])) "a track's mute is saved, though it is live")
      (is (false? (get-in loaded [:project :dirty?])))
      (is (empty? (get-in loaded [:history :undo-stack]))))
    (testing "a file without the library: none, and clean"
      (let [without (update-in files ["content.edn" :chains] dissoc :shows)
            loaded (persistent/apply-loaded-project saved without "without.zip")]
        (is (not (contains? (get-in without ["content.edn" :chains]) :shows)))
        (is (= {} (get-in loaded [:chains :shows])) "the outgoing show's library goes")
        (is (false? (get-in loaded [:project :dirty?])))))))

(def ^:private recorded-show-file
  "test-resources/recorded-shows/recorded-show.edn")

(deftest recorded-show-round-trips-test
  (let [recorded (clojure.edn/read-string (slurp recorded-show-file))
        saved (-> (test-state)
                  (assoc-in [:chains :shows] recorded)
                  history/mark-clean)]
    (is (= 1 (count recorded)))
    (doseq [[id show] recorded]
      (is (identical? show (model/normalize-timeline-cue show)) (str id ": in normal form")))
    (is (:saved? (persistent/write-project! test-project-file (persistent/project-files saved))))
    (let [loaded (persistent/apply-loaded-project (domains/build-initial-state)
                                                  (persistent/read-project test-project-file)
                                                  test-project-file)]
      (is (= recorded (get-in loaded [:chains :shows])) "saved and opened, every key as it was")
      (is (false? (get-in loaded [:project :dirty?])) "clean")
      (is (empty? (get-in loaded [:history :undo-stack])) "no undo entry")
      (doseq [[id show] (get-in loaded [:chains :shows])]
        (is (identical? show (model/normalize-timeline-cue show)) (str id ": opened, still in normal form"))))))

(deftest recorded-show-holds-the-record-keys-test
  (testing "the shared fixture holds every key the record phase writes, so its round trip pins them"
    (let [[_ show] (first (clojure.edn/read-string (slurp recorded-show-file)))
          leaves (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks show)})
          items (:items show)
          of-type (fn [t] (filter #(= t (:type %)) items))]
      (is (some #(set? (get-in % [:record :input])) leaves) "a track's :record :input, a set of roles")
      (is (some #(contains? #{:wrap :jump :stop :punch-out :paused} (get-in % [:recorded :ended]))
                (mapcat :takes leaves))
          "a take's :recorded with how its pass ended")
      (is (some #(every? (set (keys (:recorded %))) [:role :voice :cell :vibe :session :pass :allow-audience?])
                (of-type :group))
          "a voice clip's :recorded, every key")
      (is (some :target (of-type :group)) "a voice clip's resolved :target")
      (is (some #(get-in % [:press :continued?]) (of-type :press)) "a hold carried over")
      (is (some #(and (= :vibe (:role %)) (contains? (:press %) :to) (contains? (:press %) :from)) (of-type :press))
          "a vibe change")
      (is (some #(false? (get-in % [:press :pulse?])) (of-type :press)) "a vibe change that pulsed nothing live")
      (is (some #(and (= #{:session :pass} (set (keys (:recorded %)))) (number? (:timeline/duration %)))
                (of-type :blackout))
          "a recorded BLACKOUT, a span with its session and pass"))))

(deftest recorded-show-holds-the-replay-shapes-test
  (testing "the shared fixture's :fx and :automation items have the replay's shapes, and the recorded-shows doc names them"
    (let [[_ show] (first (clojure.edn/read-string (slurp recorded-show-file)))
          of-type (fn [t] (filter #(= t (:type %)) (:items show)))
          doc (slurp "docs/RECORDED_SHOWS.md")]
      (is (some #(and (string? (:name %)) (vector? (:effects %)) (vector? (:fx/cell %)) (number? (:fx/beat-offset %))
                      (= #{:vibe :by :session :pass} (set (keys (:recorded %))))
                      (contains? #{:set :flash} (get-in % [:recorded :by])))
                (of-type :fx))
          "an FX item: a name, the cell's point effects, its cell, its beat offset, and :recorded {:vibe :by :session :pass}")
      (is (some #(and (contains? #{:slider-1 :slider-2} (:slot %)) (string? (:name %))
                      (every? (fn [[b v]] (and (number? b) (<= 0.0 (double v) 1.0))) (:points %))
                      (apply <= (map first (:points %)))
                      (= #{:session :pass} (set (keys (:recorded %)))))
                (of-type :automation))
          "an automation item: a slot, ascending [own beat, value] points, :recorded {:session :pass}")
      (doseq [k [":fx/cell" ":fx/beat-offset" ":slot" ":points" ":pulse? false"]]
        (is (.contains ^String doc k) (str "the contract doc names " k))))))

(deftest takes-shown-is-saved-test
  (let [recorded (clojure.edn/read-string (slurp recorded-show-file))
        [id show] (first recorded)
        hit (get-in show [:tracks 0 :items 0])
        saved (-> (test-state) (assoc-in [:chains :shows] recorded) history/mark-clean)]
    (is (true? (:takes-shown? hit)))
    (is (:saved? (persistent/write-project! test-project-file (persistent/project-files saved))))
    (let [loaded (open (domains/build-initial-state) test-project-file)]
      (is (true? (get-in loaded [:chains :shows id :tracks 0 :items 0 :takes-shown?])) "saved, though it is live")
      (is (false? (get-in loaded [:project :dirty?]))))))

(deftest session-reset-keeps-show-search-test
  (testing "the Shows tab's search and sort survive New and Open; its selection, edit and manual show, and the editor's views, go"
    (let [busy (-> (test-state)
                   (assoc-in [:chains :shows] library)
                   (assoc-in [:ui :shows] {:query "daft" :scope :artist :sort {:column :bpm :dir :desc}
                                           :selected #{u1} :editing {:show-id u1 :column :title :text "One"}
                                           :manual u1})
                   (assoc-in [:ui :timeline-editor] {u1 {:selection #{} :cursor-beat 4.0}}))
          expected {:query "daft" :scope :artist :sort {:column :bpm :dir :desc}
                    :selected #{} :editing nil :manual nil}]
      (is (= {:query "" :scope :all :sort {:column :title :dir :asc} :selected #{} :editing nil :manual nil}
             (get-in (domains/build-initial-state) [:ui :shows])) "the defaults")
      (doseq [[label s] [["New" (persistent/default-show-state busy)]
                         ["Open" (persistent/apply-loaded-project busy (persistent/project-files busy) "x.zip")]]]
        (testing label
          (is (= expected (get-in s [:ui :shows])))
          (is (= {} (get-in s [:ui :timeline-editor])))))
      (testing "nothing set yet: the defaults"
        (is (= (get-in (domains/build-initial-state) [:ui :shows])
               (get-in (persistent/default-show-state (update busy :ui dissoc :shows)) [:ui :shows])))))))

(defn- with-starter-vibes []
  (vibe-starter/state))

(deftest a-file-without-vibes-gets-the-default-vibes-test
  (let [files (update-in (persistent/project-files (domains/build-initial-state))
                         ["project-metadata.edn" :config] dissoc :vibes)
        loaded (persistent/apply-loaded-project (with-starter-vibes) files "without.zip")]
    (is (not (contains? (get-in files ["project-metadata.edn" :config]) :vibes)) "a file without :vibes")
    (is (= (:vibes domains/config-initial) (get-in loaded [:config :vibes])) "no vibes, the default settings")
    (is (false? (get-in loaded [:project :dirty?])))))

(deftest new-project-has-the-default-shows-vibes-test
  (let [fresh (persistent/default-show-state (-> (domains/build-initial-state)
                                                (assoc-in [:config :vibes :library :mine] {:id :mine})))]
    (is (= (get-in @persistent/default-show ["project-metadata.edn" :config :vibes]) (get-in fresh [:config :vibes])))
    (is (false? (get-in fresh [:project :dirty?])))))

(deftest session-reset-clears-vibe-runtime-test
  (let [busy (-> (with-starter-vibes)
                 (assoc-in [:vibe-runtime :current] :vibe-2)
                 (assoc-in [:vibe-runtime :blackout?] true)
                 (assoc-in [:vibe-runtime :held :hit] {:at 1000 :src :input}))
        initial (assoc (:vibe-runtime (domains/build-initial-state)) :blackout? true)]
    (is (= initial (:vibe-runtime (persistent/default-show-state busy))) "File > New: BLACKOUT stays on (dark-means-dark R16)")
    (is (= initial (:vibe-runtime (persistent/apply-loaded-project busy (persistent/project-files busy) "x.zip")))
        "File > Open")
    (is (false? (:blackout? (:vibe-runtime (persistent/default-show-state (assoc-in busy [:vibe-runtime :blackout?] false))))))))

(deftest vibe-switched-fx-cells-are-saved-off-test
  (let [fx {:items [{:effect-id :scale}] :active? false}
        cells [[0 3] [1 3] [2 3]]
        on (fn [state] (mapv #(get-in state [:chains :effect-chains (apply tg/fid %) :active?]) cells))
        playing (-> (with-starter-vibes)
                    (tg/set-fxs (zipmap cells (repeat fx)))
                    (assoc-in [:config :vibes :library :vibe-2 :fx] [(tg/fk 0 3)])
                    (assoc-in [:config :vibes :library :vibe-2 :flash] {:cue nil :fx [(tg/fk 1 3)] :solo? false})
                    (tg/assoc-fx-in [2 3] [:active?] true)
                    (#(:state (engine/select % {:vibe :vibe-2 :time 1000})))
                    (#(:state (engine/press % {:role :flash :time 1100}))))
        files (persistent/project-files playing)]
    (is (= [true true true] (on playing)) "the FX set's, the held flash's, and one switched on by hand")
    (is (= [false false true] (on (get files "content.edn")))
        "vibe mode's switches are the session's: after a load or New nothing would switch them off")
    (is (= [true true true] (on playing)) "the live state stays as it is")
    (testing "so a project loads with them off"
      (is (:saved? (persistent/write-project! test-project-file files)))
      (is (= [false false true] (on (persistent/apply-loaded-project (domains/build-initial-state)
                                                                     (persistent/read-project test-project-file)
                                                                     test-project-file)))))))

(deftest new-project-has-the-master-test
  (let [fresh (persistent/default-show-state (-> (domains/build-initial-state)
                                                (tg/with-fx [4 1] {:items [{:effect-id :scale}]})))]
    (is (= (set (keys (get-in @persistent/default-show ["content.edn" :chains :effect-chains])))
           (set (keys (get-in fresh [:chains :effect-chains]))))
        "File > New: the old cells go, the default show's come")
    (is (= [[0 3]] (keep (fn [[at id]] (when (:active? (get-in fresh [:chains :effect-chains id])) at)) (get-in fresh [:grid :effects])))
        "only the Master on")
    (is (= ["Master" true] ((juxt :name :active?) (get-in fresh (tg/fx-path fresh [0 3])))))
    (is (= {} (get-in fresh [:config :input :macro-map])) "no fader learned yet")
    (is (false? (get-in fresh [:project :dirty?])))))

(deftest session-reset-clears-the-vibes-tab-selection-test
  (testing "the Vibes tab's selection names the old project's vibes: New and Open reset it with the rest of the session"
    (let [busy (-> (with-starter-vibes)
                   (assoc-in [:ui :vibes] {:selected :vibe-2 :slot :fx}))
          initial (get-in (domains/build-initial-state) [:ui :vibes])]
      (is (= {:selected nil :slot :hit} initial))
      (is (= initial (get-in (persistent/default-show-state busy) [:ui :vibes])) "File > New")
      (is (= initial (get-in (persistent/apply-loaded-project busy (persistent/project-files busy) "x.zip") [:ui :vibes]))
          "File > Open"))))

(deftest session-reset-clears-the-calibration-editors-ui-state-test
  (let [path [:ui :projector-effect-ui-state]
        initial (get-in (domains/build-initial-state) path)
        busy (assoc-in (with-starter-vibes) (conj path :p1) {:ui-modes {:a :numeric} :selected-keyframes {:a 2}})]
    (is (= initial (get-in (persistent/default-show-state busy) path)) "File > New")
    (is (= initial (get-in (persistent/apply-loaded-project busy (persistent/project-files busy) "x.zip") path))
        "File > Open")))

(deftest session-reset-ends-learning-test
  (testing "a learn attempt (Learn all's too) and Settings' cards are the old show's session: New and Open start them afresh"
    (let [busy (-> (with-starter-vibes)
                   (persistent/begin-document)
                   (assoc-in [:ui :input-learn] {:active {:learn-id #uuid "00000000-0000-0000-0000-0000000024f1"
                                                          :owner :learn-all :capture :press
                                                          :target-action {:type :vibe :role :accent}
                                                          :wizard {:queue [:accent] :done [:hit]}}
                                                 :settings {:midi {:status :timeout}}}))
          initial (get-in (domains/build-initial-state) [:ui :input-learn])]
      (is (= {:active nil :settings {}} initial))
      (is (= initial (get-in (persistent/default-show-state busy) [:ui :input-learn])) "File > New")
      (is (= initial (get-in (persistent/apply-loaded-project busy (persistent/project-files busy) "x.zip") [:ui :input-learn]))
          "File > Open")
      (is (not (re-find #"input-learn|learn-id" (pr-str (persistent/project-files busy)))) "and none of it is saved"))))

(deftest open-and-new-stop-the-test-pattern-test
  (let [testing-pattern (-> (laser-show.state.domains/build-initial-state)
                            (assoc-in [:projector-ui :calibrating-projector-id] :p)
                            (assoc-in [:projector-ui :identify :p] 12345))]
    (doseq [[label after] [["New" (persistent/default-show-state testing-pattern)]
                           ["Open" (persistent/apply-loaded-project testing-pattern
                                                                    {"content.edn" {:chains {:cue-chains {} :effect-chains {}}}}
                                                                    "/tmp/show.zip")]]]
      (is (nil? (get-in after [:projector-ui :calibrating-projector-id])) label)
      (is (= {} (get-in after [:projector-ui :identify])) label))))

(deftest safety-round-trips-test
  (let [zone {:limit [-0.9 -0.8 0.9 0.95] :blocked [[-0.2 -1.0 0.2 -0.4] [0.5 0.5 0.6 0.6]]}
        saved (save! (-> (domains/build-initial-state)
                         (assoc-in [:projectors :p] {:name "Laser L" :host "10.0.0.5" :safety zone}))
                     test-project-file)]
    (is (= zone (get-in (ser/load-from-zip test-project-file) ["hardware.edn" :projectors :p :safety]))
        "Save writes the zone into the zip's copy of the rig")
    (let [loaded (open (assoc-in saved [:projectors :p :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
                       test-project-file)]
      (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (get-in loaded [:projectors :p :safety]))
          "and Open never puts it back over this machine's"))))

(def ^:private unit-l "0A 1B 2C 3D 4E 5F 60 71 82 93 A4 B5 C6 D7 E8 F9")

(defn- on-a-rig
  []
  (-> (with-starter-vibes)
      (assoc :projectors {:projector-10-0-0-57-1 {:name "Laser L" :host "10.0.0.57" :port 7255 :service-id 1
                                                  :unit-id unit-l :stable-id [:unit unit-l 1] :enabled? true
                                                  :zone-groups [:group-beams] :exclude-from-all? false
                                                  :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}})
      (assoc :virtual-projectors {:vp-1 {:name "VP" :parent-projector-id :projector-10-0-0-57-1 :zone-groups []}})
      (assoc :rig {:order [:projector-10-0-0-57-1] :middle :both :split-width 0.6})
      (assoc-in [:chains :projector-effects :projector-10-0-0-57-1] {:items [{:effect-id :rgb-curves :id #uuid "11111111-1111-1111-1111-111111111111"}]})
      (assoc-in [:zone-groups :group-beams] {:id :group-beams :name "Beams" :color "#123456"})
      (history/mark-clean)))

(defn- friday
  []
  (-> (domains/build-initial-state)
      (assoc :projectors {:projector-10-0-0-5-1 {:name "Laser L (Friday)" :host "10.0.0.5" :port 7255 :service-id 1
                                                 :unit-id unit-l :stable-id [:unit unit-l 1] :enabled? true
                                                 :zone-groups [] :exclude-from-all? false
                                                 :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []}}
                          :projector-10-0-0-9-1 {:name "SR Beam" :host "10.0.0.9" :port 7255 :service-id 1
                                                 :stable-id [:host "10.0.0.9" 1] :enabled? true :zone-groups []}})
      (assoc :rig {:order [:projector-10-0-0-9-1 :projector-10-0-0-5-1] :middle :none :split-width 0.9})
      (assoc-in [:chains :projector-effects :projector-10-0-0-5-1] {:items [{:effect-id :corner-pin :id #uuid "22222222-2222-2222-2222-222222222222"}]})
      (tg/with-cue [0 0] {:items [{:type :preset :preset-id :circle}]
                                             :target :auto.laser/projector-10-0-0-5-1})
      (assoc-in [:timing :bpm] 128.0)
      (persistent/project-files)))

(def ^:private rig-paths [[:projectors] [:virtual-projectors] [:rig] [:chains :projector-effects]])

(deftest open-keeps-the-rig-test
  (let [here (on-a-rig)
        loaded (persistent/apply-loaded-project here (friday) "shows/friday.zip")]
    (doseq [path rig-paths]
      (is (identical? (get-in here path) (get-in loaded path)) (str path " is this machine's, as it was")))
    (is (= 128.0 (get-in loaded [:timing :bpm])) "the show is friday's")
    (is (= :auto.laser/projector-10-0-0-57-1 (get-in loaded (tg/cue-path loaded [0 0] :target)))
        "its cue pinned to Laser L follows the unit to its id here")
    (is (false? (get-in loaded [:project :dirty?])) "renamed before the baseline: not unsaved")))

(deftest open-never-changes-safety-or-calibration-test
  (let [here (on-a-rig)
        loaded (persistent/apply-loaded-project here (friday) "shows/friday.zip")]
    (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (get-in loaded [:projectors :projector-10-0-0-57-1 :safety]))
        "the show's full-area zone for the same unit never comes in")
    (is (= [:rgb-curves] (mapv :effect-id (get-in loaded [:chains :projector-effects :projector-10-0-0-57-1 :items])))
        "nor its calibration")
    (is (not (contains? (:projectors loaded) :projector-10-0-0-9-1)) "nor a laser this rig doesn't have")))

(deftest new-project-keeps-the-rig-test
  (let [here (tg/with-cue (on-a-rig) [3 3] {:items [{:type :preset :preset-id :star}]})
        fresh (persistent/default-show-state here)]
    (doseq [path rig-paths]
      (is (identical? (get-in here path) (get-in fresh path)) (str path ": the same, so no engine restarts")))
    (is (= (get-in @persistent/default-show ["content.edn" :chains :cue-chains]) (get-in fresh [:chains :cue-chains]))
        "the show is new: the default show's cues")
    (is (= (get-in @persistent/default-show ["project-metadata.edn" :grid :cues]) (get-in fresh [:grid :cues]))
        "where the default show places them")
    (is (= (get-in @persistent/default-show ["content.edn" :chains :effect-chains]) (get-in fresh [:chains :effect-chains]))
        "and its effects, the Master among them")
    (is (= {} (get-in fresh [:config :input :trigger-map])) "and nothing learned yet")
    (is (false? (get-in fresh [:project :dirty?])))))

(deftest new-project-brings-the-rigs-groups-test
  (let [here (on-a-rig)
        fresh (persistent/default-show-state here)]
    (is (= {:id :group-beams :name "Beams" :color "#123456"} (get-in fresh [:zone-groups :group-beams]))
        "Laser L is in Beams: the group comes into the new show")
    (is (= #{:graphics :crowd :group-beams} (set (keys (:zone-groups fresh)))) "beside the default groups")
    (testing "a group no laser is in stays behind"
      (is (not (contains? (:zone-groups (persistent/default-show-state (assoc-in here [:zone-groups :group-old] {:id :group-old :name "Old"})))
                          :group-old))))
    (testing "one the open show doesn't define comes from the rig's copy"
      (let [elsewhere (-> here
                          (update :zone-groups dissoc :group-beams)
                          (assoc-in [:rig-file :group-copy :group-beams] {:id :group-beams :name "Beams (copy)" :color "#123456"}))]
        (is (= "Beams (copy)" (get-in (persistent/default-show-state elsewhere) [:zone-groups :group-beams :name])))))
    (testing "a rig group named like a default wins over it"
      (let [renamed (-> here
                        (assoc-in [:projectors :projector-10-0-0-57-1 :zone-groups] [:graphics])
                        (assoc-in [:zone-groups :graphics :name] "Gfx"))]
        (is (= "Gfx" (get-in (persistent/default-show-state renamed) [:zone-groups :graphics :name])))))))

(deftest save-still-writes-the-rig-copy-test
  (let [here (on-a-rig)
        files (persistent/project-files here)]
    (is (= (:projectors here) (get-in files ["hardware.edn" :projectors])) "the set-up question and the match report read it")
    (is (= (:virtual-projectors here) (get-in files ["hardware.edn" :virtual-projectors])))
    (is (= (:rig here) (get-in files ["hardware.edn" :rig])))
    (is (= (get-in here [:chains :projector-effects]) (get-in files ["content.edn" :chains :projector-effects])))))

(def ^:private nova-laser
  {:name "Nova 00123" :driver :acme/nova :driver-config {:serial "NV-00123" :output 0 :lead-ms 40}
   :stable-id [:device :acme/nova "NV-00123" 0] :enabled? true :zone-groups [] :exclude-from-all? false
   :tags #{:graphics} :scan-rate 30000 :lead-ms 60 :safety {:limit [-0.9 -0.8 0.9 0.9] :blocked []}})

(deftest unknown-driver-projector-round-trips-test
  (let [state (-> (domains/build-initial-state)
                  (assoc :projectors {:projector-acme-nova-NV-00123-0 nova-laser})
                  (assoc :rig {:order [:projector-acme-nova-NV-00123-0] :middle :split :split-width 0.75}))]
    (is (nil? (get-in state [:backend :output :drivers :acme/nova])) "not installed")
    (testing "through rig.edn: written, read and applied as it was"
      (let [dir (test-files/temp-dir! "unknown-driver")
            path (str (io/file dir "rig.edn"))]
        (try
          (rig-store/write! path (rig-file/rig-document state))
          (let [{:keys [status doc]} (rig-store/read! path)
                applied (rig-file/apply-rig-document (domains/build-initial-state) doc)]
            (is (= :ok status))
            (is (= nova-laser (get-in applied [:projectors :projector-acme-nova-NV-00123-0]))))
          (finally
            (test-files/delete-tree! dir)))))
    (testing "through the show's zip: its copy of the rig, and set up on an empty rig from it"
      (save! state test-project-file)
      (let [hardware (get (ser/load-from-zip test-project-file) "hardware.edn")
            set-up (rig-file/set-up-from-show (domains/build-initial-state) hardware {}
                                              (rig-file/pin-map (domains/build-initial-state) hardware))]
        (is (= nova-laser (get-in hardware [:projectors :projector-acme-nova-NV-00123-0])))
        (is (= (assoc nova-laser :enabled? false) (get-in set-up [:projectors :projector-acme-nova-NV-00123-0]))
            "set up on an empty rig, it comes in off")))))

(defn- pinned-places
  [pin]
  {:cue {:rows [:auto/center pin] :steps [[] [:auto/center pin] [pin] []]
         :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own}
   :cell [{:id #uuid "00000000-0000-0000-0000-0000000000b2" :type :group :enabled? false
           :items [{:id #uuid "00000000-0000-0000-0000-0000000000b3" :effect-id :reroute :enabled? true
                    :params {:table {pin :all}}
                    :keyframe-modulator (assoc kf/default-config
                                               :enabled? false
                                               :keyframes [{:position 0.0 :params {:table {:auto/left pin}}}
                                                           {:position 1.0 :params {:table {pin :auto/right}}}])}]}]})

(defn- with-pinned-places [state pin]
  (let [{:keys [cue cell]} (pinned-places pin)]
    (-> state
        (tg/with-cue [2 0] {:items [{:type :preset :id #uuid "00000000-0000-0000-0000-0000000000b4" :preset-id :circle}]
                            :target-steps cue})
        (tg/with-fx [2 0] {:active? false :items cell}))))

(deftest steps-and-reroute-pins-round-trip-across-rigs-test
  (let [rig-a (-> (domains/build-initial-state)
                  (assoc :projectors {:projector-10-0-0-5-1 {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1
                                                             :unit-id unit-l :stable-id [:unit unit-l 1] :enabled? true
                                                             :zone-groups [] :exclude-from-all? false}})
                  (history/mark-clean))
        pin-a :auto.laser/projector-10-0-0-5-1
        pin-b :auto.laser/projector-10-0-0-57-1
        zip (fn [n] (doto (java.io.File/createTempFile (str "place-pins-" n) ".zip") (.deleteOnExit)))
        [zip-1 zip-2] [(zip 1) (zip 2)]
        places (fn [s] {:cue (get-in s (tg/cue-path s [2 0] :target-steps))
                        :cell (get-in s (tg/fx-path s [2 0] :items))})
        opened-clean (fn [here loaded label]
                       (doseq [path rig-paths]
                         (is (identical? (get-in here path) (get-in loaded path)) (str label ": " path " is this machine's")))
                       (is (empty? (get-in loaded [:history :undo-stack])) label)
                       (is (false? (get-in loaded [:project :dirty?])) (str label ": renamed before the baseline")))]
    (try
      (is (some? (save! (with-pinned-places rig-a pin-a) (str zip-1))) "made on rig A, where Laser L is .5")
      (let [rig-b (on-a-rig)
            on-b (open rig-b (str zip-1))]
        (testing "opened on rig B, where the same unit is .57: both grids, every keyframe, order and rests kept"
          (is (= (pinned-places pin-b) (places on-b)))
          (opened-clean rig-b on-b "on B"))
        (is (some? (save! on-b (str zip-2))) "saved again on B: its copy of the rig is B's now")
        (testing "reopened on B: as it was"
          (let [again (open rig-b (str zip-2))]
            (is (= (pinned-places pin-b) (places again)))
            (opened-clean rig-b again "again on B")))
        (testing "and opened on A again: back on the unit's id there"
          (let [back (open rig-a (str zip-2))]
            (is (= (pinned-places pin-a) (places back)))
            (opened-clean rig-a back "back on A"))))
      (finally
        (.delete zip-1)
        (.delete zip-2)))))

(deftest zone-step-presses-are-not-saved-test
  (let [show (assoc-in (domains/build-initial-state) [:playback :pulses :zone-step] {:id 7})
        files (persistent/project-files show)]
    (is (not-any? #(= :zone-step %) (tree-seq coll? seq files)) "the Zone step key's presses aren't saved")))

(deftest session-reset-clears-the-zone-step-count-test
  (let [busy (assoc-in (domains/build-initial-state) [:playback :pulses :zone-step] {:id 7})]
    (doseq [[label s] [["Open" (persistent/apply-loaded-project busy (persistent/project-files busy) "x.zip")]
                       ["New" (persistent/default-show-state busy)]]]
      (testing label
        (is (nil? (get-in s [:playback :pulses :zone-step])) "the Zone step key's count starts again")))))

(def ^:private empty-grids
  {:chains {:cue-chains {} :effect-chains {}}})

(def ^:private png-bytes
  (byte-array (map unchecked-byte [0x89 0x50 0x4E 0x47 0x0D 0x0A 0x1A 0x0A 0xFF 0xFE 0x00])))

(defn- names-in [^File dir]
  (set (.list dir)))

(defn- file-bytes [path]
  (vec (Files/readAllBytes (.toPath (io/file path)))))

(deftest a-layout-naming-a-missing-cue-is-refused-test
  (let [good (persistent/project-files (test-state))
        c1 (tg/cid 0 0)
        c3 #uuid "00000000-0000-0000-0000-0000000000c3"
        refused (fn [files]
                  (try
                    (persistent/checked-project-files files)
                    ::accepted
                    (catch ExceptionInfo e
                      [(select-keys (ex-data e) [:member :path]) (ex-message e)])))]
    (is (= {[0 0] c1} (get-in good ["project-metadata.edn" :grid :cues])) "the layout is saved with the grid")
    (doseq [[label files expected]
            [["a slot naming no cue" (assoc-in good ["project-metadata.edn" :grid :cues [1 0]] c3)
              [{:member "project-metadata.edn" :path [:grid :cues [1 0]]}
               "project-metadata.edn at [:grid :cues [1 0]] names no cue"]]
             ["a cue placed twice" (assoc-in good ["project-metadata.edn" :grid :cues [1 0]] c1)
              [{:member "project-metadata.edn" :path [:grid :cues]}
               (str "project-metadata.edn at [:grid :cues] places cue " c1 " twice")]]
             ["a cue with items on no slot" (assoc-in good ["content.edn" :chains :cue-chains c3] {:items [{:type :preset :preset-id :circle}]})
              [{:member "content.edn" :path [:chains :cue-chains c3]}
               (str "content.edn at " (pr-str [:chains :cue-chains c3]) " is not on the grid")]]
             ["a slot outside the grid's bounds" (update-in good ["project-metadata.edn" :grid :cues] #(assoc (dissoc % [0 0]) [-1 0] c1))
              [{:member "project-metadata.edn" :path [:grid :cues [-1 0]]}
               "project-metadata.edn at [:grid :cues [-1 0]] is not a [col row] slot"]]
             ["a slot that isn't whole" (update-in good ["project-metadata.edn" :grid :cues] #(assoc (dissoc % [0 0]) [0.5 0] c1))
              [{:member "project-metadata.edn" :path [:grid :cues [0.5 0]]}
               "project-metadata.edn at [:grid :cues [0.5 0]] is not a [col row] slot"]]
             ["a slot past the grid's eight columns" (update-in good ["project-metadata.edn" :grid :cues] #(assoc (dissoc % [0 0]) [8 0] c1))
              [{:member "project-metadata.edn" :path [:grid :cues [8 0]]}
               "project-metadata.edn at [:grid :cues [8 0]] is not a [col row] slot"]]]]
      (is (= expected (refused files)) label))
    (testing "a slot past the rows shown opens, and the grid grows to show it"
      (let [files (update-in good ["project-metadata.edn" :grid :cues] #(assoc (dissoc % [0 0]) [0 9] c1))
            opened (persistent/apply-loaded-project (domains/build-initial-state) files "x.zip")]
        (is (= ::accepted (refused files)))
        (is (= [8 11] (ex/grid-size opened)))
        (is (= (tg/ck 0 0) (tg/key-at opened [0 9])))))
    (testing "an empty cue nothing names isn't written"
      (let [[s _] (grid-layout/ensure-at (test-state) :cues [5 3])]
        (is (= good (persistent/project-files s)))))))

(deftest checked-project-files-test
  (let [good (persistent/project-files (test-state))
        refused (fn [files]
                  (try
                    (persistent/checked-project-files files)
                    ::accepted
                    (catch ExceptionInfo e
                      (select-keys (ex-data e) [:member :path]))))]
    (is (identical? good (persistent/checked-project-files good)) "a show comes back as it is")
    (is (= ::accepted (refused {"content.edn" empty-grids})) "content.edn alone")
    (is (= ::accepted (refused (assoc good "thumbnail.png" png-bytes))) "another member isn't looked at")
    (testing "content.edn is required, and holds a show"
      (doseq [[label files path]
              [["missing" (dissoc good "content.edn") []]
               ["nil" (assoc good "content.edn" nil) []]
               ["a vector" (assoc good "content.edn" []) []]
               ["no :chains" (assoc good "content.edn" {}) [:chains]]
               ["no effects grid" (update-in good ["content.edn" :chains] dissoc :effect-chains) [:chains :effect-chains]]
               ["cues in a vector" (assoc-in good ["content.edn" :chains :cue-chains] []) [:chains :cue-chains]]
               ["a cue key that isn't a cue id" (assoc-in good ["content.edn" :chains :cue-chains [0 0]] {:items []}) [:chains :cue-chains [0 0]]]
               ["a cell that isn't a map" (assoc-in good ["content.edn" :chains :effect-chains (tg/fid 0 1)] [:scale]) [:chains :effect-chains (tg/fid 0 1)]]
               ["items that aren't maps" (assoc-in good ["content.edn" :chains :cue-chains (tg/cid 0 0) :items] [:circle]) [:chains :cue-chains (tg/cid 0 0) :items]]
               ["calibration that isn't a map" (assoc-in good ["content.edn" :chains :projector-effects] []) [:chains :projector-effects]]
               ["shows in a vector" (assoc-in good ["content.edn" :chains :shows] []) [:chains :shows]]
               ["a show id that isn't a uuid" (assoc-in good ["content.edn" :chains :shows] {"abc" {:editor-type :timeline}}) [:chains :shows "abc"]]
               ["a show that isn't a map" (assoc-in good ["content.edn" :chains :shows] {u1 [:x]}) [:chains :shows u1]]
               ["a show that isn't a timeline" (assoc-in good ["content.edn" :chains :shows] {u1 {:name "x"}}) [:chains :shows u1 :editor-type]]
               ["a show's items that aren't maps" (assoc-in good ["content.edn" :chains :shows] {u1 {:editor-type :timeline :items [:circle]}}) [:chains :shows u1 :items]]
               ["a show's tracks that aren't maps" (assoc-in good ["content.edn" :chains :shows] {u1 {:editor-type :timeline :tracks {:a 1}}}) [:chains :shows u1 :tracks]]
               ["a show's info that isn't text" (assoc-in good ["content.edn" :chains :shows] {u1 {:editor-type :timeline :show/info {:artist 3}}}) [:chains :shows u1 :show/info]]
               ["a show's info that isn't a map" (assoc-in good ["content.edn" :chains :shows] {u1 {:editor-type :timeline :show/info "Daft Punk"}}) [:chains :shows u1 :show/info]]]]
        (is (= {:member "content.edn" :path path} (refused files)) label)))
    (testing "shows: absent, empty, or {uuid timeline}; what normalizing fixes is accepted"
      (is (= ::accepted (refused (update-in good ["content.edn" :chains] dissoc :shows))) "absent")
      (is (= ::accepted (refused (assoc-in good ["content.edn" :chains :shows] {}))))
      (is (= ::accepted (refused (assoc-in good ["content.edn" :chains :shows]
                                           {u1 {:editor-type :timeline :items [{:id "c" :timeline/start -4}]}})))
          "clip timing is normalize-timeline-cue's, and item ids may be strings")
      (is (= ::accepted (refused (assoc-in good ["content.edn" :chains :shows]
                                           {u1 {:editor-type :timeline :show/info {:artist "Daft Punk" :album "Discovery"}
                                                :tracks [{:id track-1 :type :track}] :items []}})))))
    (testing "the others may be missing; one that is there is a map, with a map (or nothing) at its paths"
      (is (= ::accepted (refused (-> good (dissoc "hardware.edn" "project-metadata.edn") (assoc-in ["content.edn" :chains] {:cue-chains {} :effect-chains {}})))))
      (is (= ::accepted (refused (update good "hardware.edn" dissoc :rig :zone-groups))) "a missing member's paths default")
      (doseq [[label files member path]
              [["hardware.edn nil" (assoc good "hardware.edn" nil) "hardware.edn" []]
               ["hardware.edn a string" (assoc good "hardware.edn" "{:projectors {}}") "hardware.edn" []]
               ["groups in a vector" (assoc-in good ["hardware.edn" :zone-groups] [:graphics]) "hardware.edn" [:zone-groups]]
               ["settings in a vector" (assoc-in good ["project-metadata.edn" :config] []) "project-metadata.edn" [:config]]
               ["timing a number" (assoc-in good ["project-metadata.edn" :timing] 120.0) "project-metadata.edn" [:timing]]]]
        (is (= {:member member :path path} (refused files)) label)))
    (testing "apply-loaded-project checks first, so what isn't a show replaces nothing"
      (is (thrown? ExceptionInfo (persistent/apply-loaded-project (test-state) {"project-metadata.edn" {}} "x.zip"))))))

(deftest checked-open-accepts-saved-and-empty-shows-test
  (let [^File dir (test-files/temp-dir! "checked-open")
        zip-of! (fn [file-name files]
                  (let [path (str (io/file dir file-name))]
                    (ser/save-to-zip! path files {})
                    path))]
    (try
      (testing "the six rig shows"
        (doseq [show rig-shows/show-names]
          (testing show
            (let [files (rig-shows/show-file show)
                  read (persistent/read-project (zip-of! (str show ".zip") files))
                  opened (persistent/apply-loaded-project (rig-shows/rig-state) read (str show ".zip"))]
              (is (= files read) "read as written")
              (is (= (history/extract-document-state (rig-shows/open-show show)) (history/extract-document-state opened))
                  "and opened as rig-shows opens it")
              (is (false? (get-in opened [:project :dirty?])))
              (is (empty? (get-in opened [:history :undo-stack])))))))
      (testing "content.edn alone, both grids empty, beside a thumbnail: an empty show, the rest as a new one has it"
        (let [path (str (jar/write-jar! (io/file dir "empty.zip") {"content.edn" (pr-str empty-grids)
                                                                    "thumbnail.png" png-bytes}))
              read (persistent/read-project path)
              here (test-state)
              opened (persistent/apply-loaded-project here read path)]
          (is (= {"content.edn" empty-grids} read))
          (is (= {} (get-in opened [:chains :cue-chains])))
          (is (= {} (get-in opened [:chains :effect-chains])))
          (is (= 120.0 (get-in opened [:timing :bpm])) "test-state's 140 BPM was the old show's")
          (is (identical? (:projectors here) (:projectors opened)) "this machine's rig stays")
          (is (= path (get-in opened [:project :current-file])))
          (is (false? (get-in opened [:project :dirty?])))))
      (finally
        (test-files/delete-tree! dir)))))

(deftest rejected-save-preserves-existing-archive-test
  (let [^File dir (test-files/temp-dir! "rejected-save")
        path (str (io/file dir "A.zip"))
        good (persistent/project-files (test-state))
        newer (persistent/project-files (assoc-in (test-state) [:timing :bpm] 99.0))]
    (try
      (is (:saved? (persistent/write-project! path good)))
      (let [saved-bytes (file-bytes path)
            saved (persistent/read-project path)
            kept? (fn [label]
                    (is (= saved-bytes (file-bytes path)) (str label ": A.zip's bytes as they were"))
                    (is (= saved (persistent/read-project path)) (str label ": and its show"))
                    (is (= #{"A.zip"} (names-in dir)) (str label ": no temporary file left")))]
        (is (= good saved) "a save reads back as written")
        (testing "a Java object in any member"
          (doseq [[member at] [["project-metadata.edn" [:config :cue :on-enter]]
                               ["hardware.edn" [:projectors :test-proj :handle]]
                               ["content.edn" [:chains :effect-chains (tg/fid 0 0) :items 0 :params :amount]]]]
            (is (false? (:saved? (persistent/write-project! path (assoc-in newer (into [member] at) (ActionEvent.))))) member)
            (kept? member)))
        (testing "a member left out"
          (is (false? (:saved? (persistent/write-project! path (dissoc newer "hardware.edn")))))
          (kept? "without hardware.edn"))
        (testing "a writer that fails, having written half a file"
          (with-redefs [ser/save-to-zip! (fn [zip-path _files & _]
                                           (spit zip-path "PK half a zip")
                                           (throw (IOException. "No space left on device")))]
            (is (false? (:saved? (persistent/write-project! path newer)))))
          (kept? "the write threw"))
        (testing "a writer that says it wrote the show, but wrote another, readable one"
          (let [save-to-zip! ser/save-to-zip!]
            (with-redefs [ser/save-to-zip! (fn [zip-path files & opts]
                                             (apply save-to-zip! zip-path (assoc-in files ["content.edn" :chains :cue-chains] {}) opts))]
              (is (false? (:saved? (persistent/write-project! path newer))))))
          (kept? "read back as another show"))
        (testing "the move onto A.zip fails"
          (let [moves (atom 0)]
            (with-redefs-fn {#'persistent/publish-project! (fn [& _]
                                                             (swap! moves inc)
                                                             (throw (AtomicMoveNotSupportedException. "A.zip.tmp" "A.zip" "can't replace it in one step")))}
              #(is (false? (:saved? (persistent/write-project! path newer)))))
            (is (= 1 @moves) "written and read back: it got as far as the move"))
          (kept? "the move failed"))
        (testing "Save As to a new file, refused: there is still no file"
          (let [b (str (io/file dir "B.zip"))]
            (is (false? (:saved? (persistent/write-project! b (assoc-in newer ["content.edn" :chains :cue-chains (tg/cid 0 0) :items 0 :params :size] (Object.))))))
            (is (not (.exists (io/file b))))
            (kept? "B.zip refused")))
        (testing "a save that reads back replaces A.zip"
          (is (:saved? (persistent/write-project! path newer)))
          (is (= newer (persistent/read-project path)))
          (is (= #{"A.zip"} (names-in dir)))))
      (finally
        (test-files/delete-tree! dir)))))

(deftest a-save-is-forced-to-disk-before-it-replaces-the-show-test
  (let [^File dir (test-files/temp-dir! "forced-save")
        path (str (io/file dir "A.zip"))
        good (persistent/project-files (test-state))
        newer (persistent/project-files (assoc-in (test-state) [:timing :bpm] 99.0))
        staged #(first (remove #{"A.zip"} (names-in dir)))
        calls (atom [])
        force! @#'ser/force-to-disk!
        publish! @#'persistent/publish-project!]
    (try
      (is (:saved? (persistent/write-project! path good)))
      (testing "the whole zip is forced, then moved"
        (with-redefs-fn {#'ser/force-to-disk! (fn [out]
                                                (swap! calls conj [:force (persistent/read-project (str (io/file dir (staged))))])
                                                (force! out))
                         #'persistent/publish-project! (fn [from to]
                                                         (swap! calls conj [:move])
                                                         (publish! from to))}
          #(is (= {:saved? true} (persistent/write-project! path newer))))
        (is (= [[:force newer] [:move]] @calls)))
      (testing "a disk that can't be forced keeps the old show"
        (with-redefs-fn {#'ser/force-to-disk! (fn [_] (throw (IOException. "Input/output error")))}
          #(is (= {:saved? false :reason "Input/output error"} (persistent/write-project! path good))))
        (is (= newer (persistent/read-project path)))
        (is (= #{"A.zip"} (names-in dir)) "no temporary file left"))
      (finally
        (test-files/delete-tree! dir)))))

(deftest write-project-says-why-test
  (let [^File dir (test-files/temp-dir! "says-why")
        path (str (io/file dir "friday.zip"))
        good (persistent/project-files (test-state))
        newer (persistent/project-files (assoc-in (test-state) [:timing :bpm] 99.0))]
    (try
      (is (= {:saved? true} (persistent/write-project! path good)))
      (let [saved-bytes (file-bytes path)
            kept? #(is (= saved-bytes (file-bytes path)) (str % ": friday.zip as it was"))]
        (testing "a folder it may not write in"
          (.setWritable dir false)
          (try
            (is (= {:saved? false :reason "no permission to write friday.zip"} (persistent/write-project! path newer))
                "named by the show's name, not the staging file's")
            (finally (.setWritable dir true)))
          (kept? "no permission"))
        (testing "a full disk"
          (with-redefs [ser/save-to-zip! (fn [& _] (throw (IOException. "No space left on device")))]
            (is (= {:saved? false :reason "No space left on device"} (persistent/write-project! path newer))))
          (kept? "disk full"))
        (testing "a zip that doesn't read back as the show"
          (let [save-to-zip! ser/save-to-zip!]
            (with-redefs [ser/save-to-zip! (fn [zip-path files & opts]
                                             (apply save-to-zip! zip-path (assoc-in files ["content.edn" :chains :cue-chains] {}) opts))]
              (is (= {:saved? false :reason "what was written didn't read back the same, so the old file was kept"}
                     (persistent/write-project! path newer)))))
          (kept? "read back as another show")))
      (finally
        (test-files/delete-tree! dir)))))

(defn- diag-bad-crc!
  [path]
  (let [file (.toPath (io/file path))
        bytes (Files/readAllBytes file)
        at-bytes (fn [at n] (mapv #(bit-and 0xff (aget bytes (+ at %))) (range n)))
        named (mapv #(bit-and 0xff %) (.getBytes "content.edn" "UTF-8"))
        at (some #(when (and (= [0x50 0x4b 0x01 0x02] (at-bytes % 4)) (= named (at-bytes (+ % 46) (count named)))) %)
                 (range (- (alength bytes) 46 (count named))))
        crc (+ at 16)]
    (aset-byte bytes crc (unchecked-byte (bit-xor 0xff (aget bytes crc))))
    (Files/write file bytes (make-array java.nio.file.OpenOption 0))))

(deftest open-project-says-why-test
  (let [^File dir (test-files/temp-dir! "open-says-why")
        at #(str (io/file dir %))]
    (try
      (is (= {:reason "it isn't there"} (persistent/open-project (at "gone.zip"))))
      (spit (at "notes.zip") "a text file renamed")
      (is (= {:reason "it isn't a show file (not a zip)"} (persistent/open-project (at "notes.zip"))))
      (jar/write-jar! (io/file (at "bare.zip")) {"hardware.edn" "{}"})
      (is (= {:reason "content.edn is missing"} (persistent/open-project (at "bare.zip"))))
      (jar/write-jar! (io/file (at "crc.zip")) {"content.edn" (pr-str empty-grids)})
      (diag-bad-crc! (at "crc.zip"))
      (is (= {:reason "content.edn: its CRC-32 isn't the one its zip records"} (persistent/open-project (at "crc.zip"))))
      (jar/write-jar! (io/file (at "fine.zip")) {"content.edn" (pr-str empty-grids)})
      (is (= {:files {"content.edn" empty-grids}} (persistent/open-project (at "fine.zip"))))
      (finally
        (test-files/delete-tree! dir)))))

(deftest default-show-reads-from-the-classpath-test
  (is (= "file" (.getProtocol ^java.net.URL (io/resource (str persistent/default-show-resource "content.edn"))))
      "a checkout: resources/ is on the classpath (deps.edn :paths)")
  (let [show (persistent/read-default-show)]
    (is (= #{"content.edn" "project-metadata.edn" "hardware.edn"} (set (keys show))))
    (is (= show @persistent/default-show))))

(deftest default-show-reads-from-a-jar-test
  (let [dir (test-files/temp-dir! "default-show-jar")]
    (try
      (let [members (for [m (keys @persistent/default-show)
                          :let [entry (str persistent/default-show-resource m)]]
                      [entry (slurp (io/resource entry))])
            file (jar/write-jar! (io/file dir "app.jar") (into {} members))]
        (with-open [loader (java.net.URLClassLoader. (into-array java.net.URL [(.toURL (.toURI file))]) nil)]
          (let [url (.getResource loader (str persistent/default-show-resource "content.edn"))]
            (is (= "jar" (.getProtocol url)) "found inside the jar")
            (is (= @persistent/default-show
                   (persistent/read-default-show #(.getResource loader ^String %)))
                "the jar's show is the checkout's"))))
      (finally (test-files/delete-tree! dir)))))

(deftest default-show-round-trips-test
  (is (= @persistent/default-show
         (persistent/default-show-files (persistent/default-show-state (domains/build-initial-state))))
      "resources/default-show/ isn't what this build writes for it: run (laser-show.default-show/export!) on it (dev/laser_show/default_show.clj)"))

(deftest default-show-has-no-file-and-is-clean-test
  (let [s (persistent/default-show-state (-> (domains/build-initial-state)
                                             (assoc-in [:project :current-file] "/old.zip")))]
    (is (nil? (get-in s [:project :current-file])) "Save asks where: the jar is never written")
    (is (false? (get-in s [:project :dirty?])))
    (is (empty? (get-in s [:history :undo-stack])))
    (is (seq (get-in s [:chains :cue-chains])))))

(deftest default-show-fills-the-grid-test
  (let [show (persistent/default-show-state (domains/build-initial-state))
        cues (get-in show [:chains :cue-chains])
        vibes (vals (get-in show [:config :vibes :library]))]
    (is (= (set (for [c (range 8) r (range 4)] [c r])) (set (keys (get-in show [:grid :cues])))) "a cue on each of the first four rows' pads")
    (is (= [8 5] (ex/grid-size show)) "and the empty row under them")
    (is (every? (comp seq :name) (vals cues)) "each named")
    (is (= ["Shapes" "Lines" "Rings"] (mapv #(get-in show [:config :vibes :library % :name]) (get-in show [:config :vibes :order]))))
    (is (every? #(some? (tg/cue-at show %)) (mapcat (fn [{:keys [hit accent flash]}] (concat (:cells hit) (:cells accent) [(:cue flash)])) vibes))
        "every vibe plays cells that have cues")
    (is (= "Master" (:name (tg/fx-at show [0 3]))))
    (is (= [["Red" "Orange" "Yellow" "Green" "Cyan" "Blue" "Magenta" "White"]
            ["L / R" "Up / down" "Rock" "Throb" "Zoom" "Bounce" "Circle" "Beat Bounce"]
            ["Pulse" "Flash" "Strobe" "Hue Scroll" "RGB Cycle" "RGB" "Red White" "Red Green"]
            ["Master" nil nil nil nil nil nil nil]]
           (for [row (range 4)] (for [col (range 8)] (:name (tg/fx-at show [col row])))))
        "BEYOND's QuickFX colours, motion, intensity and chases (dev/laser_show/quickfx_import.clj default-effects), beside the Master")
    (is (= [[0 3]] (keep (fn [[at id]] (when (:active? (get-in show [:chains :effect-chains id])) at)) (get-in show [:grid :effects])))
        "every one off but the Master")
    (is (every? empty? (mapcat (juxt :fx (comp :fx :flash)) vibes)) "no vibe plays an effects cell")
    (is (= #{:graphics :crowd} (set (keys (:zone-groups show)))) "no group of the BEYOND zones it came from")))

(deftest unreadable-default-show-starts-empty-test
  (is (nil? (persistent/read-default-show (constantly nil))) "no content.edn: nothing to open")
  (is (nil? (persistent/read-default-show
             #(when (= % (str persistent/default-show-resource "content.edn"))
                (.toURL (.toURI (doto (File/createTempFile "content" ".edn") (spit "{:chains")))))))
      "a member cut short")
  (let [s (persistent/default-show-state (-> (domains/build-initial-state)
                                             (tg/with-cue [0 0] {:items []}))
                                         nil)]
    (is (= {} (get-in s [:chains :cue-chains])) "an empty show")
    (is (false? (get-in s [:project :dirty?])))))

(deftest new-keeps-the-rig-and-its-groups-test
  (let [rigged (-> (domains/build-initial-state)
                   (assoc-in [:projectors :p1] {:name "Left" :zone-groups [:mine]})
                   (assoc-in [:zone-groups :mine] {:id :mine :name "Mine"}))
        fresh (persistent/default-show-state rigged)]
    (is (= (:projectors rigged) (:projectors fresh)) "the rig stays")
    (is (= {:id :mine :name "Mine"} (get-in fresh [:zone-groups :mine])) "its lasers' groups come into the new show")))

(defn- persistent-ilda-file! [file-name]
  (assoc (ilda-support/load-fixture! file-name) :bytes (ilda-support/fixture-bytes file-name)))

(defn- ilda-item [id file]
  {:type :preset :id id :preset-id :ilda :effects [] :enabled? true
   :params {:file (dissoc file :bytes) :playback :loop :timing :fps :fps 30.0 :beats 4.0}})

(defn- ilda-show-state [grid-file clip-file]
  (-> (test-state)
      (tg/assoc-cue-in [1 0] [:items] [(ilda-item #uuid "a0000000-0000-4000-8000-000000000001" grid-file)])
      (assoc-in [:chains :shows #uuid "a0000000-0000-4000-8000-0000000000aa"]
                (model/normalize-timeline-cue
                 {:editor-type :timeline :name "ILDA show"
                  :tracks [{:id #uuid "a0000000-0000-4000-8000-0000000000bb" :type :track :name "T"}]
                  :items [(assoc (ilda-item #uuid "a0000000-0000-4000-8000-000000000002" clip-file)
                                 :track-id #uuid "a0000000-0000-4000-8000-0000000000bb"
                                 :timeline/start 0.0 :timeline/duration 8.0)]}))))

(defn- zip-member-names [path]
  (with-open [zip (java.util.zip.ZipFile. (io/file path))]
    (set (map #(.getName ^java.util.zip.ZipEntry %) (enumeration-seq (.entries zip))))))

(deftest ilda-show-round-trip-test
  (let [ghost (persistent-ilda-file! "GHOST.ild")
        dac (persistent-ilda-file! "laser-dac-test.ild")
        state (ilda-show-state ghost dac)
        files (persistent/project-files state)]
    (is (= {(:sha ghost) "GHOST.ild" (:sha dac) "laser-dac-test.ild"} (persistent/referenced-ilda files)))
    (is (:saved? (persistent/write-project! test-project-file files)))
    (is (= #{"project-metadata.edn" "hardware.edn" "content.edn"
             (ilda-files/zip-member (:sha ghost)) (ilda-files/zip-member (:sha dac))}
           (zip-member-names test-project-file)))
    (ilda-support/empty-store!)
    (is (= files (persistent/read-project test-project-file)) "the document reads back as it was")
    (is (nil? (ilda-store/entry (:sha ghost))) "a read changes nothing")
    (let [contents (:files (persistent/open-project test-project-file))]
      (is (= files contents) "the document comes back as it was")
      (is (java.util.Arrays/equals ^bytes (:bytes ghost) ^bytes (:bytes (ilda-store/entry (:sha ghost)))) "GHOST.ild's bytes are in the store again")
      (is (java.util.Arrays/equals ^bytes (:bytes dac) ^bytes (:bytes (ilda-store/entry (:sha dac)))))
      (is (= 916 (count (:frames (:index (ilda-store/entry (:sha ghost))))))))
    (is (pos? (frame/n (ilda/ilda-frame (get-in (ilda-item nil ghost) [:params]) {:time-ms 0.0 :effective-beats 0.0})))
        "and its clips play")))

(deftest svg-clip-round-trips-test
  (let [club (:file (ilda-files/read-file "test-resources/svg/rect.svg"))
        frame (ilda/ilda-frame {:file club} {:time-ms 0.0 :effective-beats 0.0})
        files (persistent/project-files (ilda-show-state club club))]
    (is (= {(:sha club) "rect.svg"} (persistent/referenced-ilda files)))
    (is (:saved? (persistent/write-project! test-project-file files)))
    (is (contains? (zip-member-names test-project-file) (ilda-files/zip-member (:sha club))) "an ilda/ member, as any clip's")
    (ilda-support/empty-store!)
    (is (= files (:files (persistent/open-project test-project-file))))
    (is (= 288 (count frame)))
    (is (= frame (ilda/ilda-frame {:file club} {:time-ms 0.0 :effective-beats 0.0})) "the same frame after open")))

(deftest save-refuses-missing-ilda-bytes-test
  (let [ghost (persistent-ilda-file! "GHOST.ild")
        gone {:sha (apply str (repeat 64 "0")) :name "gone.ild" :frames 3}]
    (is (false? (:saved? (persistent/write-project! test-project-file (persistent/project-files (ilda-show-state ghost gone))))))
    (is (not (.exists (io/file test-project-file))) "nothing written")
    (is (= "its clips play gone.ild, not read in this session; import it again, or delete those clips"
           (persistent/save-problem (persistent/project-files (ilda-show-state ghost gone)))))
    (is (nil? (persistent/save-problem (persistent/project-files (ilda-show-state ghost ghost)))))))

(deftest unreferenced-ilda-dropped-on-save-test
  (let [ghost (persistent-ilda-file! "GHOST.ild")
        unused (persistent-ilda-file! "TEST_12K.ILD")]
    (is (:saved? (persistent/write-project! test-project-file (persistent/project-files (ilda-show-state ghost ghost)))))
    (is (contains? (zip-member-names test-project-file) (ilda-files/zip-member (:sha ghost))))
    (is (not (contains? (zip-member-names test-project-file) (ilda-files/zip-member (:sha unused)))))))

(defn- rewrite-zip! [path f]
  (let [members (with-open [zip (java.util.zip.ZipFile. (io/file path))]
                  (into {} (map (fn [^java.util.zip.ZipEntry e]
                                  [(.getName e) (with-open [in (.getInputStream zip e)] (.readAllBytes in))]))
                        (enumeration-seq (.entries zip))))]
    (with-open [out (java.util.zip.ZipOutputStream. (io/output-stream path))]
      (doseq [[n ^bytes data] (f members)]
        (.putNextEntry out (java.util.zip.ZipEntry. ^String n))
        (.write out data)
        (.closeEntry out)))))

(deftest tampered-or-missing-ilda-member-refuses-open-test
  (let [ghost (persistent-ilda-file! "GHOST.ild")
        member (ilda-files/zip-member (:sha ghost))]
    (testing "a member whose bytes aren't the hash it's named by"
      (is (:saved? (persistent/write-project! test-project-file (persistent/project-files (ilda-show-state ghost ghost)))))
      (rewrite-zip! test-project-file #(update % member (fn [^bytes b] (doto (aclone b) (aset-byte 100 (unchecked-byte 7))))))
      (is (nil? (persistent/read-project test-project-file))))
    (testing "a member left out"
      (is (:saved? (persistent/write-project! test-project-file (persistent/project-files (ilda-show-state ghost ghost)))))
      (rewrite-zip! test-project-file #(dissoc % member))
      (is (nil? (persistent/read-project test-project-file))))
    (testing "a member longer than an ILDA file can be"
      (is (:saved? (persistent/write-project! test-project-file (persistent/project-files (ilda-show-state ghost ghost)))))
      (with-redefs [ilda-files/max-bytes 1000]
        (is (nil? (persistent/read-project test-project-file)))
        (is (nil? (:files (persistent/open-project test-project-file))))))))

(deftest a-read-back-that-differs-refuses-test
  (let [^File dir (test-files/temp-dir! "differs")
        path (str (io/file dir "A.zip"))
        good (persistent/project-files (test-state))
        newer (persistent/project-files (assoc-in (test-state) [:timing :bpm] 99.0))
        read-project persistent/read-project]
    (try
      (is (:saved? (persistent/write-project! path good)))
      (let [saved-bytes (file-bytes path)]
        (with-redefs [persistent/read-project (fn [p] (some-> (read-project p) (update-in ["content.edn" :chains :cue-chains] dissoc (tg/cid 0 0))))]
          (is (false? (:saved? (persistent/write-project! path newer))) "one cue missing from the read-back"))
        (is (= saved-bytes (file-bytes path)) "A.zip as it was")
        (with-redefs [persistent/read-project (fn [p] (some-> (read-project p) (assoc-in ["content.edn" :sr-pin] {:a 0.0})))]
          (is (false? (:saved? (persistent/write-project! path (assoc-in newer ["content.edn" :sr-pin] {:a ##NaN}))))
              "a NaN that reads back as 0.0"))
        (is (= saved-bytes (file-bytes path)) "A.zip as it was"))
      (finally
        (test-files/delete-tree! dir)))))

(defn- sr-nan-at?
  [files path]
  (let [v (get-in files path)]
    (and (double? v) (Double/isNaN v))))

(deftest a-show-holding-nan-saves-test
  (let [^File dir (test-files/temp-dir! "nan-saves")
        path (str (io/file dir "A.zip"))
        at [:chains :cue-chains (tg/cid 0 0) :items 0 :params :x :values]
        files (persistent/project-files (assoc-in (test-state) at [##NaN 1.0]))
        infinite (persistent/project-files (assoc-in (test-state) at [##Inf ##-Inf]))
        keyed (persistent/project-files (tg/assoc-cue-in (test-state) [0 0] [:items 0 :params :x :sr-keys] {##NaN #{##NaN 2.0}}))]
    (try
      (is (= {:saved? true} (persistent/write-project! path files)) "a NaN in a cue")
      (is (sr-nan-at? (persistent/read-project path) (into ["content.edn"] (conj at 0))) "read back with the NaN where it was")
      (is (= 1.0 (get-in (persistent/read-project path) (into ["content.edn"] (conj at 1)))))
      (is (= {:saved? true} (persistent/write-project! path infinite)) "infinities")
      (is (= [##Inf ##-Inf] (get-in (persistent/read-project path) (into ["content.edn"] at))))
      (is (= {:saved? true} (persistent/write-project! path keyed)) "a NaN as a map key and a set member")
      (is (= #{"A.zip"} (names-in dir)))
      (finally
        (test-files/delete-tree! dir)))))
