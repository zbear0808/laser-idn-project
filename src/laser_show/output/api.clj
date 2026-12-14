(ns laser-show.output.api
  "Output API 1 for add-on drivers: the only namespace an add-on may use
   (docs/OUTPUT_DRIVERS.md). A frame is opaque, read only with point-count,
   x y r g b, blanked-at?, the point encoder and cut-frame; its Clojure type
   can change in any release. The rest re-export the namespaces behind
   them; nothing here reaches app state or events."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [clojure.tools.logging.impl :as tlog-impl]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.stream :as stream]
            [laser-show.output.sample-format :as sf]))

(def api-version
  "The output API this app has: an add-on's descriptor :api must be it."
  1)

(defn point-count
  "How many points frame has."
  ^long [frame]
  (count frame))

(defn x
  "Point i's x in frame, -1 (left) to 1 (right). Throws an
   IndexOutOfBoundsException for an i outside the frame."
  ^double [frame ^long i]
  (double (nth (nth frame i) t/X)))

(defn y
  "Point i's y in frame, -1 (down) to 1 (up)."
  ^double [frame ^long i]
  (double (nth (nth frame i) t/Y)))

(defn r
  "Point i's red in frame, 0 to 1."
  ^double [frame ^long i]
  (double (nth (nth frame i) t/R)))

(defn g
  "Point i's green in frame, 0 to 1."
  ^double [frame ^long i]
  (double (nth (nth frame i) t/G)))

(defn b
  "Point i's blue in frame, 0 to 1."
  ^double [frame ^long i]
  (double (nth (nth frame i) t/B)))

(defn blanked-at?
  "Whether point i of frame is dark: every colour below 1e-6 (a NaN counts
   as dark)."
  [frame ^long i]
  (t/blanked? (nth frame i)))

(defn compile-layout
  "Check a sample layout {:byte-order :fields [[source type] …]} and ready
   it for encode-points! (docs/OUTPUT_DRIVERS.md §2). Throws an ex-info with
   {:problems [...]} listing every problem."
  [layout]
  (sf/compile-layout layout))

(defn bytes-per-point
  "How many bytes a compiled layout encodes each point into."
  ^long [compiled]
  (sf/bytes-per-point compiled))

(defn encode-points!
  "Encode frame's points [start, end) at buf's position by a compiled
   layout and return how many; allocates nothing per point. Throws a
   BufferOverflowException, having written nothing, when they don't fit."
  [compiled buf frame start end]
  (sf/encode-points! compiled buf frame start end))

(defn scale-xy
  "x or y (-1 to 1) as type (:s8 :s16 :u8 :u12 :u16), clamped and rounded
   half away from zero: ±32767 for :s16, 0-4095 for :u12."
  ^long [v type]
  (sf/scale-xy v type))

(defn scale-color
  "A colour (0 to 1) as an unsigned type (:u8 :u12 :u16), clamped and
   rounded half away from zero."
  ^long [c type]
  (sf/scale-color c type))

(defn scan-duration-us
  "How long a frame of n points takes to draw at scan-rate (pts/s), in µs:
   round(10^6 × (n − 1) / scan-rate), the first point untimed, at least 1
   and at most 0xFFFFFF."
  ^long [^long n ^long scan-rate]
  (stream/scan-duration-us n scan-rate))

(defn cut-frame
  "frame cut to at most n points (C-12): the same vector when it has n or
   fewer, else its start ending on dark copies of its last kept point, so
   the beam holds still before it jumps back."
  [frame n]
  (frame-rules/cut-frame frame n))

(def ^:private log-levels [:trace :debug :info :warn :error])

(defn log
  "Write message to the app's log at level (:trace :debug :info :warn
   :error; another throws) under the add-on's own logger-name, with
   throwable's stack when given (docs/OUTPUT_DRIVERS.md §1.11). nil."
  ([level logger-name message]
   (log level logger-name nil message))
  ([level logger-name throwable message]
   (when-not (some #{level} log-levels)
     (throw (IllegalArgumentException.
             (str "Unknown log level " (pr-str level) "; use one of " (str/join " " log-levels)))))
   (let [logger (tlog-impl/get-logger log/*logger-factory* (str logger-name))]
     (when (tlog-impl/enabled? logger level)
       (log/log* logger level (when (instance? Throwable throwable) throwable) (str message))))
   nil))
