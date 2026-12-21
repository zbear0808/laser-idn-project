(ns laser-show.animation.ilda-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as store]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t]
            [laser-show.services.offline-render :as offline-render]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.test-support.walk :as walk])
  (:import [java.io ByteArrayOutputStream]
           [java.nio ByteBuffer]
           [java.util SplittableRandom]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private record-size {0 8 1 6 2 3 4 10 5 8})

(def ^:private ilda-section-defaults {:projector 0 :total 1})

(def ^:private ilda-record-defaults {:z 0 :status 0 :index 0 :r 0 :g 0 :b 0})

(defn- ilda-section-bytes
  [section]
  (let [{:keys [fmt records projector total]} (merge ilda-section-defaults section)
        buf (ByteBuffer/allocate (+ 32 (* (count records) (get record-size fmt 0))))]
    (.put buf (.getBytes "ILDA" "US-ASCII"))
    (.put buf (byte-array 3))
    (.put buf (unchecked-byte fmt))
    (.put buf (.getBytes "frame   " "US-ASCII"))
    (.put buf (.getBytes "company " "US-ASCII"))
    (.putShort buf (unchecked-short (count records)))
    (.putShort buf (short 0))
    (.putShort buf (unchecked-short total))
    (.put buf (unchecked-byte projector))
    (.put buf (byte 0))
    (doseq [r records]
      (if (= 2 fmt)
        (doseq [c r] (.put buf (unchecked-byte c)))
        (let [{:keys [x y z status index r g b]} (merge ilda-record-defaults r)]
          (.putShort buf (unchecked-short x))
          (.putShort buf (unchecked-short y))
          (when (#{0 4} fmt) (.putShort buf (unchecked-short z)))
          (.put buf (unchecked-byte status))
          (if (#{0 1} fmt)
            (.put buf (unchecked-byte index))
            (do (.put buf (unchecked-byte b)) (.put buf (unchecked-byte g)) (.put buf (unchecked-byte r)))))))
    (.array buf)))

(def ^:private ilda-end-bytes (ilda-section-bytes {:fmt 5 :records []}))

(defn- ilda-bytes-without-end
  ^bytes [sections]
  (let [out (ByteArrayOutputStream.)]
    (doseq [s sections] (.write out ^bytes (ilda-section-bytes s)))
    (.toByteArray out)))

(defn- ilda-file-bytes
  ^bytes [sections]
  (let [out (ByteArrayOutputStream.)]
    (.write out (ilda-bytes-without-end sections))
    (.write out ^bytes ilda-end-bytes)
    (.toByteArray out)))

(defn- decode-all [^bytes data]
  (mapv #(frame/->vectors (ilda/decode-frame data %)) (:frames (ilda/index data))))

(defn- reason-of [^bytes data]
  (try (ilda/index data) nil
       (catch clojure.lang.ExceptionInfo e (select-keys (ex-data e) [:reason :frame :format]))))

(deftest index-reads-each-format-test
  (let [pt {:x 0 :y 0 :status 0 :index 1 :r 255 :g 0 :b 0}]
    (doseq [fmt [0 1 4 5]]
      (testing (str "format " fmt)
        (let [data (ilda-file-bytes [{:fmt fmt :records [pt (assoc pt :x 16384 :y -16384)]}])
              [frame & more] (decode-all data)]
          (is (empty? more))
          (is (= [[0.0 0.0] [0.5 -0.5]] (mapv #(subvec % 0 2) frame)))
          (is (= [1.0 (if (#{0 1} fmt) (/ 16.0 255.0) 0.0) 0.0] (subvec (first frame) 2 5))
              "true colour is b g r in the file; index 1 is Appendix A's [255 16 0]"))))
    (testing "a format-5 example"
      (is (= [[[0.0 0.0 1.0 0.0 0.0] [0.5 -0.5 0.0 0.0 0.0]]]
             (decode-all (ilda-file-bytes [{:fmt 5 :records [{:x 0 :y 0 :status 0 :r 255 :g 0 :b 0}
                                                             {:x 16384 :y -16384 :status 0x40 :r 0 :g 255 :b 0}]}])))))
    (testing "the extremes of a coordinate"
      (is (= [-1.0 (/ 32767.0 32768.0)]
             (mapv first (first (decode-all (ilda-file-bytes [{:fmt 5 :records [{:x -32768 :y 0 :r 255} {:x 32767 :y 0 :r 255}]}])))))))
    (testing "a file with no end header keeps the frames read"
      (is (= 2 (count (decode-all (ilda-bytes-without-end [{:fmt 5 :records [pt]} {:fmt 5 :records [pt]}]))))))
    (testing "the frames are the sections read, whatever total-frames says"
      (is (= 3 (count (:frames (ilda/index (ilda-file-bytes (repeat 3 {:fmt 1 :records [pt] :total 2}))))))))))

(deftest palette-section-replaces-standard-test
  (let [pt (fn [i] {:x 0 :y 0 :status 0 :index i})
        data (ilda-file-bytes [{:fmt 1 :records [(pt 1)]}
                               {:fmt 2 :records [[0 0 255] [0 255 0]]}
                               {:fmt 1 :records [(pt 1) (pt 5) (pt 200)]}])
        [before after] (decode-all data)]
    (is (= [1.0 (/ 16.0 255.0) 0.0] (subvec (first before) 2 5)) "Appendix A before any palette")
    (is (= [0.0 1.0 0.0] (subvec (nth after 0) 2 5)) "the section's colour 1")
    (is (= (nth ilda/standard-palette 5) (subvec (nth after 1) 2 5)) "past the section's end: Appendix A's")
    (is (t/blanked? (nth after 2)) "past every palette's end: dark")
    (is (= 64 (count ilda/standard-palette)))))

(deftest projectors-kept-and-skipped-test
  (let [pt {:x 0 :y 0 :status 0 :index 0}
        idx (ilda/index (ilda-file-bytes [{:fmt 1 :records [pt] :projector 1}
                                          {:fmt 1 :records [pt pt] :projector 0}
                                          {:fmt 1 :records [pt] :projector 1}
                                          {:fmt 1 :records [pt pt pt] :projector 0}]))]
    (is (= [2 3] (mapv :records (:frames idx))))
    (is (= 5 (:points idx)))
    (is (= #{1} (:skipped-projectors idx))))
  (testing "a palette applies to its own projector only"
    (let [pt {:x 0 :y 0 :status 0 :index 0}
          [frame] (decode-all (ilda-file-bytes [{:fmt 2 :records [[0 0 255] [0 0 255]] :projector 3}
                                                {:fmt 1 :records [pt] :projector 0}]))]
      (is (= [1.0 0.0 0.0] (subvec (first frame) 2 5))))))

(deftest status-bits-test
  (let [[frame] (decode-all (ilda-file-bytes [{:fmt 5 :records [{:x 0 :y 0 :status 0x40 :r 255 :g 255 :b 255}
                                                               {:x 0 :y 0 :status 0x3F :r 255 :g 0 :b 0}
                                                               {:x 0 :y 0 :status 0x80 :r 0 :g 0 :b 255}
                                                               {:x 0 :y 0 :status 0xC0 :r 0 :g 0 :b 255}]}]))]
    (is (t/blanked? (nth frame 0)) "bit 6 wins over white")
    (is (= [1.0 0.0 0.0] (subvec (nth frame 1) 2 5)) "bits 0-5 aren't read")
    (is (= [0.0 0.0 1.0] (subvec (nth frame 2) 2 5)) "the last-point bit alone draws")
    (is (t/blanked? (nth frame 3)))))

(deftest bad-files-throw-whole-test
  (let [pt {:x 0 :y 0 :status 0 :r 255}
        good (ilda-file-bytes [{:fmt 5 :records [pt]} {:fmt 5 :records [pt]} {:fmt 5 :records [pt]} {:fmt 5 :records [pt pt]}])
        cut (java.util.Arrays/copyOf good (- (alength good) 32 4))]
    (is (= {:reason :truncated :frame 3} (reason-of cut)))
    (is (= {:reason :not-ilda :frame 0} (reason-of (.getBytes "LAZR and the rest of a file of 32 bytes" "US-ASCII"))))
    (is (= {:reason :format :frame 1 :format 3}
           (reason-of (ilda-file-bytes [{:fmt 5 :records [pt]} {:fmt 3 :records []}]))))
    (is (= {:reason :no-frames :frame 0} (reason-of ilda-end-bytes)))
    (is (= {:reason :no-frames :frame 0} (reason-of (ilda-file-bytes [{:fmt 2 :records [[1 2 3] [4 5 6]]}]))))
    (is (= {:reason :truncated :frame 0} (reason-of (byte-array 10))))
    (is (= {:reason :no-frames :frame 0} (reason-of (byte-array 0))))))

(defn- fuzz-section [^SplittableRandom rng]
  (let [fmt (nth [0 1 2 4 5] (.nextInt rng 5))
        n (if (= 2 fmt) (+ 2 (.nextInt rng 10)) (.nextInt rng 40))
        coord #(case (.nextInt rng 4) 0 -32768 1 32767 (- (.nextInt rng 65536) 32768))]
    {:fmt fmt
     :projector (.nextInt rng 3)
     :records (vec (repeatedly n (fn []
                                   (if (= 2 fmt)
                                     [(.nextInt rng 256) (.nextInt rng 256) (.nextInt rng 256)]
                                     {:x (coord) :y (coord) :z (coord) :status (.nextInt rng 256)
                                      :index (.nextInt rng 256) :r (.nextInt rng 256) :g (.nextInt rng 256) :b (.nextInt rng 256)}))))}))

(defn- fuzz-problem [sections]
  (try
    (let [data (ilda-file-bytes sections)
          frames (decode-all data)]
      (some (fn [[i frame]]
              (some (fn [[x y r g b :as p]]
                      (cond
                        (not (every? #(and (double? %) (Double/isFinite %)) p)) {:step i :problem (str "not finite " p)}
                        (not (and (<= -1.0 x 1.0) (<= -1.0 y 1.0))) {:step i :problem (str "off the page " p)}
                        (not (every? #(<= 0.0 % 1.0) [r g b])) {:step i :problem (str "a colour out of range " p)}))
                    frame))
            (map-indexed vector frames)))
    (catch clojure.lang.ExceptionInfo e
      (when-not (= :no-frames (:reason (ex-data e)))
        {:problem (str "a whole file was refused: " (ex-data e))}))
    (catch Throwable e {:problem (str "threw " e)})))

(deftest coords-and-colours-in-range-test
  (doseq [seed (walk/seeds "ILDA_FUZZ" [1 2 3 4 5 6 7 8])]
    (let [rng (SplittableRandom. (long seed))
          sections (vec (repeatedly (inc (.nextInt rng 12)) #(fuzz-section rng)))
          failure (fuzz-problem sections)]
      (is (nil? failure)
          (when failure
            (let [{:keys [steps] shrunk :failure} (walk/shrink sections fuzz-problem)]
              (str "seed " seed ": " (:problem failure) "\nShrunk to " (count steps) " sections: "
                   (pr-str steps) "\n" (:problem shrunk))))))))

(deftest frame-index-test
  (let [at (fn [params ms beats] (ilda/frame-index 120 params {:time-ms ms :effective-beats beats}))]
    (is (= 30 (at {:playback :loop :timing :fps :fps 30.0} 1000.0 0.0)))
    (is (= 3 (at {:playback :loop :timing :fps :fps 30.0} 4100.0 0.0)))
    (is (nil? (at {:playback :once :timing :fps :fps 30.0} 4100.0 0.0)))
    (is (= 119 (at {:playback :once :timing :fps :fps 30.0} 3999.0 0.0)))
    (is (= 30 (at {:playback :hold :timing :fps :fps 30.0} 1000.0 0.0)) "hold plays as once")
    (doseq [ms [3999.0 4100.0 1.0e7]]
      (is (= 119 (at {:playback :hold :timing :fps :fps 30.0} ms 0.0)) "then holds the last frame"))
    (is (nil? (at {:playback :hold :timing :fps :fps 30.0} -1.0 0.0)) "hold before the start")
    (is (= 3 (at {:playback :sideways :timing :fps :fps 30.0} 4100.0 0.0)) "a playback that isn't one loops")
    (is (= 60 (at {:playback :loop :timing :beats :beats 150.0} 0.0 75.0)) "a 150-beat loop")
    (is (= 46 (at {:timing :beats :beats 256.0} 0.0 100.0) (at {:timing :beats :beats 300.0} 0.0 100.0)) "256 beats at most")
    (is (= 115 (at {:playback :bounce :timing :fps :fps 30.0} 4100.0 0.0)))
    (is (= 60 (at {:playback :loop :timing :beats :beats 4.0} 0.0 6.0)))
    (is (= 30 (at {:playback :loop :timing :fps :fps ##NaN} 1000.0 0.0)) "a bad rate is 30")
    (is (= 30 (at {:playback :loop :timing :fps :fps "x"} 1000.0 0.0)))
    (is (= 30 (at {} 1000.0 0.0)) "no params: loop at 30 fps")
    (is (nil? (at {:playback :once :timing :fps :fps 30.0} -1.0 0.0)) "before the start")
    (doseq [ms [0.0 999.0 1.0e7]]
      (is (zero? (ilda/frame-index 1 {:playback :loop} {:time-ms ms :effective-beats 0.0}))))
    (is (nil? (ilda/frame-index 1 {:playback :once} {:time-ms 1000.0 :effective-beats 0.0})))
    (is (zero? (ilda/frame-index 1 {:playback :hold} {:time-ms 1000.0 :effective-beats 0.0})))
    (is (nil? (ilda/frame-index 1 {:playback :hold} {:time-ms -1.0 :effective-beats 0.0})))))

(deftest play-beats-test
  (is (< (Math/abs (- 61.0667 (ilda/play-beats 916 {:timing :fps :fps 30.0} 120.0))) 1.0e-3))
  (is (= 8.0 (ilda/play-beats 916 {:timing :beats :beats 8.0} 120.0)))
  (is (= 4.0 (ilda/play-beats 916 {:timing :beats :beats ##Inf} 120.0)) "a bad value is the default"))

(deftest missing-sha-draws-nothing-test
  (is (= [] (ilda/ilda-frame {:file nil} {:time-ms 0.0 :effective-beats 0.0})))
  (is (= [] (ilda/ilda-frame {:file {:sha "none" :name "x.ild" :frames 3}} {:time-ms 0.0 :effective-beats 0.0})))
  (is (= [] (ilda/ilda-frame {:file "GHOST.ild"} {:time-ms 0.0 :effective-beats 0.0})))
  (is (= [] (ilda/frame "none" 0))))

(deftest ilda-frame-plays-from-the-store-test
  (let [pt (fn [x] {:x x :y 0 :status 0 :r 255})
        data (ilda-file-bytes [{:fmt 5 :records [(pt 0)]} {:fmt 5 :records [(pt 100)]} {:fmt 5 :records [(pt 200)]}])]
    (store/put! "abc" "three.ild" data (ilda/index data))
    (is (= [(/ 100.0 32768.0)]
           (mapv first (frame/->vectors (ilda/ilda-frame {:file {:sha "abc"} :fps 30.0} {:time-ms 40.0 :effective-beats 0.0})))))
    (is (= [] (ilda/ilda-frame {:file {:sha "abc"} :playback :once :fps 30.0} {:time-ms 100.0 :effective-beats 0.0})))))

(deftest hold-draws-the-last-frame-test
  (let [pt (fn [x] {:x x :y 0 :status 0 :r 255})
        data (ilda-file-bytes [{:fmt 5 :records [(pt 0)]} {:fmt 5 :records [(pt 100)]} {:fmt 5 :records [(pt 200)]}])]
    (store/put! "abc" "three.ild" data (ilda/index data))
    (doseq [ms [100.0 1.0e6]]
      (is (= [(/ 200.0 32768.0)]
             (mapv first (frame/->vectors (ilda/ilda-frame {:file {:sha "abc"} :playback :hold :fps 30.0} {:time-ms ms :effective-beats 0.0}))))))))

(defn- hold-export-frames [playback]
  (let [file (ilda-support/load-fixture! "GHOST.ild")
        state (-> (rig-shows/open-show "item-zones")
                  (assoc-in [:timing :bpm] 120.0)
                  (tg/assoc-cue-in [0 0] [:items]
                                   [(cue-chains/create-preset-instance
                                     :ilda {:params {:file file :playback playback :timing :beats :beats 0.25}})]))
        out (ByteArrayOutputStream.)]
    (offline-render/ilda-export! state {:key (tg/key-at state [0 0]) :projector :p2 :beats 2.0 :format 5 :name "Hold"} {}
                                 (fn [^bytes chunk] (.write out chunk)))
    (decode-all (.toByteArray out))))

(deftest a-hold-cue-exports-its-last-frame-test
  (let [held (hold-export-frames :hold)
        once (hold-export-frames :once)]
    (is (= 30 (count held) (count once)) "2 beats at 120 BPM, 30 frames a second")
    (is (= (take 4 held) (take 4 once)) "the one play, a quarter beat, is the same")
    (is (every? #(every? t/blanked? %) (drop 4 once)) "once is dark after it")
    (is (some (complement t/blanked?) (last held)) "hold is lit after it")
    (is (apply = (drop 4 held)) "on the last frame")))

(deftest ilda-preset-choices-test
  (let [param (fn [k] (some #(when (= k (:key %)) %) (:parameters (presets/presets-by-id :ilda))))
        playback (param :playback)
        beats (param :beats)]
    (is (= [:loop :once :hold :bounce] (:choices playback)))
    (is (= {:loop "Loop" :once "Once" :hold "Once, then hold" :bounce "Bounce"} (:labels playback)))
    (is (= [0.25 256.0] [(:min beats) (:max beats)]))))

(deftest import-texts-test
  (is (= "GHOST.ild · 916 frames" (ilda/file-text {:sha "a" :name "GHOST.ild" :frames 916})))
  (is (= "one.ild · 1 frame" (ilda/file-text {:sha "a" :name "one.ild" :frames 1})))
  (is (= "No file" (ilda/file-text nil)))
  (is (= "No file" (ilda/file-text {:sha nil :name "GHOST.ild"})) "a file is named by its sha")
  (doseq [bad [##NaN ##Inf "916" nil]]
    (is (= "x.ild" (ilda/file-text {:sha "a" :name "x.ild" :frames bad})) "a count that can't be read isn't shown"))
  (is (= "x.ild · 2000000 frames" (ilda/file-text {:sha "a" :name "x.ild" :frames 1.0e300})))
  (is (= "x.ild isn't an ILDA file." (ilda/refusal-text "x.ild" {:reason :not-ilda :frame 0})))
  (is (= "x.ild isn't a whole ILDA file: it ends inside section 3." (ilda/refusal-text "x.ild" {:reason :truncated :frame 3})))
  (is (str/includes? (ilda/refusal-text "x.ild" {:reason :format :frame 1 :format 3}) "format 3"))
  (is (= "x.ild holds no frames." (ilda/refusal-text "x.ild" {:reason :no-frames :frame 0}))))

(deftest clip-file-test
  (let [file {:sha "abc" :name "GHOST.ild" :frames 916}
        clip {:type :preset :preset-id :ilda :params {:file file}}]
    (is (= file (ilda/clip-file clip)))
    (is (nil? (ilda/clip-file (assoc clip :preset-id :circle))))
    (is (nil? (ilda/clip-file (dissoc clip :type))) "only a preset item plays a file")
    (is (nil? (ilda/clip-file (assoc-in clip [:params :file :sha] nil))))
    (is (nil? (ilda/clip-file (assoc-in clip [:params :file] "GHOST.ild"))))
    (is (< (Math/abs (- 61.0667 (double (ilda/clip-beats {:file file :timing :fps :fps 30.0} 120.0)))) 1.0e-3))
    (is (nil? (ilda/clip-beats {:file (assoc file :frames ##NaN)} 120.0)))))

(deftest files-in-test
  (let [file {:sha "abc" :name "GHOST.ild" :frames 916}
        clip {:type :preset :preset-id :ilda :params {:file file}}]
    (is (= {"abc" file}
           (ilda/files-in {:cues {[0 0] {:items [{:type :group :items [clip]}]}}
                           :shows {:s {:items [clip (assoc-in clip [:params :file] nil)
                                               {:type :preset :preset-id :circle :params {:file file}}]}}})))))
