(ns laser-show.idn.output-config
  "IDN stream output formats: colour 8-bit (0-255) or 16-bit (0-65535), XY
   8-bit or 16-bit, signed (IDN-Stream §3.4.7). The default is 16-bit for
   both; standard-config is ISP-DB25's 8-bit colour, 16-bit XY."
  (:require [laser-show.animation.types :as t]))

(def ^:const BIT_DEPTH_8 8)
(def ^:const BIT_DEPTH_16 16)

(defrecord OutputConfig
  [color-bit-depth
   xy-bit-depth])

(def default-config
  "Default configuration: 16-bit color, 16-bit XY (maximum precision).
   Use standard-config for ISP-DB25 compatibility."
  (->OutputConfig BIT_DEPTH_16 BIT_DEPTH_16))

(def standard-config
  "Standard ISP-DB25 configuration: 8-bit color, 16-bit XY, for maximum
   compatibility with existing laser hardware. An IDN projector sends it
   for each depth its :output-config doesn't name (output.driver)."
  (->OutputConfig BIT_DEPTH_8 BIT_DEPTH_16))

(def compact-config
  "Compact configuration: 8-bit color, 8-bit XY.
   Smallest packet size, but reduced position precision."
  (->OutputConfig BIT_DEPTH_8 BIT_DEPTH_8))

(defn make-config
  "An OutputConfig of color-bit-depth and xy-bit-depth, each 8 or 16."
  [color-bit-depth xy-bit-depth]
  {:pre [(contains? #{8 16} color-bit-depth)
         (contains? #{8 16} xy-bit-depth)]}
  (->OutputConfig color-bit-depth xy-bit-depth))

(defn bytes-per-color
  "Get the number of bytes per color channel for the given config."
  [{:keys [color-bit-depth]}]
  (if (= color-bit-depth BIT_DEPTH_16) 2 1))

(defn bytes-per-xy
  "Get the number of bytes per XY coordinate for the given config."
  [{:keys [xy-bit-depth]}]
  (if (= xy-bit-depth BIT_DEPTH_16) 2 1))

(defn bytes-per-sample
  "Bytes per sample for config: X + Y + R + G + B, each 1 or 2 bytes, padded
   to an even count so the tag array keeps 32-bit alignment (IDN-Stream
   §3.4.2)."
  [config]
  (let [raw (+ (* 2 (bytes-per-xy config))
               (* 3 (bytes-per-color config)))]
    (if (odd? raw) (inc raw) raw)))

(defn xy->16
  "A normalized coordinate as a 16-bit signed output value: clamped to
   -1..1, scaled to ±32767 and truncated. NaN gives 0."
  ^long [^double value]
  (long (* (t/clamp-coord value) 32767.0)))

(defn xy->8
  "A normalized coordinate as an 8-bit signed output value: clamped to
   -1..1, scaled to ±127 and rounded half to even. NaN gives 0."
  ^long [^double value]
  (long (Math/rint (* (t/clamp-coord value) 127.0))))

(defn color->16
  "A normalized colour as a 16-bit output value: clamped to 0..1, scaled
   to 0-65535 and truncated. NaN gives 0."
  ^long [^double value]
  (long (* (t/clamp-unit value) 65535.0)))

(defn color->8
  "A normalized colour as an 8-bit output value: clamped to 0..1, scaled
   to 0-255 and truncated. NaN gives 0."
  ^long [^double value]
  (long (* (t/clamp-unit value) 255.0)))

(defn normalized->output-xy
  "A normalized coordinate (-1..1) as a signed output value (IDN-Stream §3.4.7):
   xy->16 at 16 bits, xy->8 at any other depth."
  ^long [^double value ^long bit-depth]
  (if (== bit-depth BIT_DEPTH_16)
    (xy->16 value)
    (xy->8 value)))

(defn normalized->output-color
  "A normalized colour (0..1) as an output value: color->16 at 16 bits,
   color->8 at any other depth."
  ^long [^double value ^long bit-depth]
  (if (== bit-depth BIT_DEPTH_16)
    (color->16 value)
    (color->8 value)))

(defn config-name
  "Get a human-readable name for the configuration."
  [{:keys [color-bit-depth xy-bit-depth]}]
  (str xy-bit-depth "-bit XY, " color-bit-depth "-bit color"))
