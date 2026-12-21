(ns laser-show.animation.ilda-oracle-test
  "The ILDA reader on published files no code here wrote
   (test-resources/ilda-files/SOURCES.md), checked against what their own
   bytes say. Never edit a file to make a test pass."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.types :as t])
  (:import [java.nio ByteBuffer]))

(defn- oracle-bytes ^bytes [file-name]
  (java.nio.file.Files/readAllBytes (.toPath (java.io.File. (str "test-resources/ilda-files/" file-name)))))

(defn- header-total-frames [^bytes data]
  (bit-and (.getShort (ByteBuffer/wrap data) 28) 0xFFFF))

(deftest ghost-is-a-916-frame-animation-test
  (let [data (oracle-bytes "GHOST.ild")
        {:keys [frames points skipped-projectors]} (ilda/index data)
        counts (mapv :records frames)]
    (is (= 916 (count frames)))
    (is (= 916 (header-total-frames data)) "as its first header says")
    (is (= 231596 points))
    (is (= [2 1545] [(apply min counts) (apply max counts)]))
    (is (= #{} skipped-projectors))
    (is (= #{0} (set (map :format frames))))
    (testing "every frame decodes to its record count, in range"
      (doseq [f frames
              :let [frame (frame/->vectors (ilda/decode-frame data f))]]
        (is (= (:records f) (count frame)))
        (is (every? (fn [[x y r g b]] (and (<= -1.0 x 1.0) (<= -1.0 y 1.0) (<= 0.0 r 1.0) (<= 0.0 g 1.0) (<= 0.0 b 1.0))) frame))))))

(deftest test-patterns-are-single-frames-test
  (doseq [[file-name n] [["TEST_12K.ILD" 1191] ["TEST_30K.ILD" 1415]]]
    (testing file-name
      (let [data (oracle-bytes file-name)
            {:keys [frames]} (ilda/index data)
            frame (frame/->vectors (ilda/decode-frame data (first frames)))]
        (is (= [n] (mapv :records frames)))
        (is (some (complement t/blanked?) frame))
        (is (some t/blanked? frame) "a test pattern blanks between its figures")))))

(deftest laser-dac-is-true-colour-test
  (let [data (oracle-bytes "laser-dac-test.ild")
        {:keys [frames]} (ilda/index data)
        lit (into #{} (comp (mapcat #(frame/->vectors (ilda/decode-frame data %))) (remove t/blanked?) (map #(subvec % 2 5))) frames)]
    (is (= 57 (count frames)) "57 sections, though each header says 56")
    (is (= 56 (header-total-frames data)))
    (is (= #{5} (set (map :format frames))))
    (is (every? #(= 1232 (:records %)) frames))
    (is (seq lit))
    (is (some (fn [c] (not (some #(= c %) ilda/standard-palette))) lit) "colours of its own, not the palette's")))

(deftest earth-is-not-ilda-test
  (let [e (try (ilda/index (oracle-bytes "EARTH.ILD")) nil
               (catch clojure.lang.ExceptionInfo e (ex-data e)))]
    (is (= {:reason :not-ilda :frame 0} (select-keys e [:reason :frame])))))

(deftest shipped-test-patterns-are-the-oracles-test
  (doseq [{:keys [resource] file-name :name} ilda/test-patterns]
    (testing resource
      (let [url (io/resource resource)]
        (is (some? url) "on the classpath, so in the app")
        (is (java.util.Arrays/equals (oracle-bytes file-name)
                                     ^bytes (with-open [in (io/input-stream url)] (.readAllBytes in)))
            "byte for byte ILDA's file")))))
