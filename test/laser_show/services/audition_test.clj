(ns laser-show.services.audition-test
  "The file browser's items read as cues, their pictures and their thumbnails."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.services.audition :as audition]
            [laser-show.state.cell-file :as cell-file]
            [laser-show.state.examples :as examples]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(def ^:private red {:id (random-uuid) :effect-id :set-color :enabled? true :params {:red 1.0 :green 0.0 :blue 0.0}})

(def ^:private spin {:id (random-uuid) :effect-id :rotation :enabled? true
                     :params {:angle {:type :sawtooth :min 0.0 :max 360.0 :period 4.0 :phase 0.0}}})

(def ^:private reroute {:id (random-uuid) :effect-id :reroute :enabled? true :params {}})

(def ^:private at-start {:time-ms 0.0 :effective-beats 0.0})

(deftest thin-keeps-ends-and-gaps-test
  (let [line (fn [x0 lit?] (for [i (range 100)] [(+ x0 (* i 0.001)) 0.0 (if lit? 1.0 0.0) 0.0 0.0]))
        points (frame/from-vectors (concat (line -0.5 true) (line 0.0 false) (line 0.5 true)))
        kept (frame/->vectors (audition/thin points 30))]
    (is (< (count kept) 45))
    (is (= (frame/point points 0) (first kept)))
    (is (= (frame/point points 299) (last kept)))
    (testing "each side of a gap is kept, so no line is drawn across it"
      (doseq [i [99 100 199 200]]
        (is (some #{(frame/point points i)} kept) (str "point " i))))
    (is (identical? points (audition/thin points 300)) "few enough: as it is")
    (is (= [] (audition/thin [] 30)))))

(deftest effects-show-on-the-sample-picture-test
  (let [plain (audition/picture (:cue (audition/effects-cue {:items [(assoc red :enabled? false)]} "Off")) at-start 120.0)
        painted (audition/picture (:cue (audition/effects-cue {:items [red]} "Red")) at-start 120.0)]
    (is (frame/any-points? plain))
    (is (some #(pos? (frame/b plain %)) (range (frame/n plain))) "the sample has blue in it")
    (is (not-any? #(pos? (frame/b painted %)) (range (frame/n painted))))
    (is (re-find #"nothing to preview" (:error (audition/effects-cue {:items [reroute]} "Swap"))))))

(deftest thumbnails-move-test
  (let [{:keys [frames still]} (audition/cue-thumbnail (:cue (audition/effects-cue {:items [spin]} "Spin")))]
    (is (= audition/THUMBNAIL_FRAMES (count frames)))
    (is (< 1 (count (distinct (map frame/->vectors frames)))))
    (is (frame/any-points? (nth frames still))))
  (testing "what stands still is drawn once, and each picture is the cue's at its moment"
    (doseq [fx [[] [spin] [red spin]]
            :let [cue (:cue (audition/effects-cue {:items (conj fx (assoc red :enabled? false))} "Cue"))]]
      (is (= (for [i (range audition/THUMBNAIL_FRAMES)]
               (frame/->vectors (audition/thin (audition/picture cue {:effective-beats (* i 0.5) :time-ms (* i 250.0)} 120.0)
                                               audition/THUMBNAIL_POINTS)))
             (map frame/->vectors (:frames (audition/cue-thumbnail cue))))))))

(deftest only-the-wanted-thumbnail-renders-test
  (let [items (for [i (range 60)]
                {:kind :grid-effects :effects {:items [(assoc-in spin [:params :angle :max] (double i))]} :sha (random-uuid)})
        wanted (last items)
        rendered (atom 0)
        delivered (promise)
        cue-thumbnail audition/cue-thumbnail]
    (with-redefs [audition/cue-thumbnail (fn [cue] (swap! rendered inc) (cue-thumbnail cue))]
      (doseq [item items]
        (audition/make-thumbnail! item 20 #(identical? item wanted) #(deliver delivered [item %])))
      (let [[item made] (deref delivered 10000 nil)]
        (is (identical? wanted item))
        (is (:lit? made))
        (is (= made (audition/cached-thumbnail wanted))))
      (is (= 1 @rendered) "a drag's 60 edits render once")
      (is (nil? (audition/cached-thumbnail (first items)))))))

(deftest a-failing-cue-reports-nothing-test
  (let [before (output-errors/snapshot)]
    (audition/picture {:items [{:type :preset :id (random-uuid) :preset-id :no-such :params {} :enabled? true
                                :effects [{:id (random-uuid) :effect-id :no-such :enabled? true :params {}}]}]}
                      at-start 120.0)
    (is (= before (output-errors/snapshot)))))

(deftest every-shipped-example-plays-test
  (doseq [entry (concat (mapcat #(:entries (examples/list-folder (examples/folder (:id %)))) examples/examples)
                        (mapcat #(:entries (examples/list-folder (examples/effect-folder (:id %)))) (examples/effect-banks)))
          :let [{:keys [cue error]} (audition/read-item entry)]]
    (if error
      (is (re-find #"nothing to preview" error) (:name entry))
      (let [{:keys [frames still]} (audition/cue-thumbnail cue)]
        (is (frame/any-points? (nth frames still)) (str (:path entry) " " (:name entry)))))))

(deftest files-read-as-cues-test
  (test-files/with-temp-dir "audition"
    (fn [^File dir]
      (let [cue {:name "Ring" :items [{:type :preset :id (random-uuid) :preset-id :circle :params {} :effects [] :enabled? true}]}
            cue-path (:path (cell-file/write! :cue (str dir) cue))
            effect-path (:path (cell-file/write! :effect (str dir) {:name "Red" :items [red]}))]
        (is (= {:cue cue} (audition/read-item {:kind :cue :path cue-path :name "Ring.edn"})))
        (is (= [red] (get-in (audition/read-item {:kind :effect :path effect-path :name "Red.edn"}) [:cue :items 0 :effects])))
        (is (string? (:error (audition/read-item {:kind :cue :path (str dir "/gone.edn") :name "gone.edn"}))))))))

(deftest every-library-item-plays-test
  (testing "each effect shows its picture, and all but these change it"
    (let [plain (:frames (audition/cue-thumbnail (:cue (audition/effects-cue {:items [(assoc red :enabled? false)]} "Off"))))
          shown (fn [{:keys [id name]}]
                  (:frames (audition/cue-thumbnail (:cue (audition/read-item (audition/library-item {:kind :effect :id id :name name}))))))
          same (into #{} (comp (remove effects/zone-effect?) (filter #(= plain (shown %))) (map :id)) (effects/list-effects))]
      (is (= #{:blackout :decimate :rgb-curves :axis-transform :lens :scanner-geometry :grid-warp} same))))
  (testing "each preset draws"
    (doseq [{:keys [id name]} (remove #(= :ilda (:category %)) presets/all-presets)
            :let [{:keys [frames still]} (audition/cue-thumbnail (:cue (audition/read-item (audition/library-item {:kind :preset :id id :name name}))))]]
      (is (frame/any-points? (nth frames still)) (str id)))))

(deftest effect-demos-name-real-params-test
  (doseq [[id params] audition/effect-demos]
    (is (empty? (remove (set (keys (effects/get-default-params id))) (keys params))) (str id))))
