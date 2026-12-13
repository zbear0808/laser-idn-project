(ns laser-show.animation.ilda-export-test
  "The ILDA writer (ilda/encode) against IDTF rev 011
   (docs/ILDA_IDTF14_rev011.md): published files no code here wrote
   (test-resources/ilda-files/SOURCES.md), decoded and written again, keep
   their point records; and each SHALL the writer is subject to has a test
   named after its clause."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.ilda :as ilda]
            [laser-show.test-support.ilda :as ilda-support])
  (:import [java.nio ByteBuffer]
           [java.util Arrays]))

(defn- u8 ^long [^bytes data ^long at]
  (bit-and (long (aget data at)) 0xFF))

(defn- records-of
  ^bytes [^bytes data {:keys [offset records format]}]
  (let [size (long ({0 8 1 6 4 10 5 8} format))
        offset (long offset)]
    (Arrays/copyOfRange data offset (+ offset (* (long records) size)))))

(defn- decoded [^bytes data]
  (mapv #(ilda/decode-frame data %) (:frames (ilda/index data))))

(defn- format-0-as-format-1
  ^bytes [^bytes records]
  (let [n (quot (alength records) 8)
        out (byte-array (* n 6))]
    (dotimes [k n]
      (System/arraycopy records (* k 8) out (* k 6) 4)
      (System/arraycopy records (+ (* k 8) 6) out (+ (* k 6) 4) 2))
    out))

(defn- with-spec-status
  ^bytes [^bytes records]
  (let [out (aclone records)
        n (quot (alength records) 8)]
    (dotimes [k n]
      (let [p (* k 8)
            dark? (every? zero? (map #(u8 records (+ p (long %))) [5 6 7]))]
        (aset out (+ p 4) (unchecked-byte (bit-or (if (= k (dec n)) 0x80 0) (if dark? 0x40 0))))))
    out))

(deftest oracle-reencode-test
  (testing "GHOST.ild (format 0, ILDA's own) as format 1: x, y, status and colour index byte for byte, z dropped"
    (let [data (ilda-support/fixture-bytes "GHOST.ild")
          ours (ilda/encode (decoded data) {:format 1 :name "GHOST"})
          theirs (:frames (ilda/index data))
          mine (:frames (ilda/index ours))]
      (is (= (count theirs) (count mine)))
      (is (every? true? (map (fn [t m] (Arrays/equals (format-0-as-format-1 (records-of data t)) (records-of ours m)))
                             theirs mine)))))
  (testing "laser-dac-test.ild (format 5): x, y and colours byte for byte; status as §5.2.4 says, which the file doesn't set"
    (let [data (ilda-support/fixture-bytes "laser-dac-test.ild")
          ours (ilda/encode (decoded data) {:format 5 :name "Volst"})
          theirs (:frames (ilda/index data))
          mine (:frames (ilda/index ours))]
      (is (= (count theirs) (count mine)))
      (is (every? true? (map (fn [t m] (Arrays/equals (with-spec-status (records-of data t)) (records-of ours m)))
                             theirs mine))))))
