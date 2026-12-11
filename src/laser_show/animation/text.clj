(ns laser-show.animation.text
  "Laser text (the Text preset, plans/2026-12-07-text-cues.md@5dab4fff): a string
   drawn in the Hershey Simplex font (animation.fonts.hershey-simplex),
   still or scrolling across a window. Pure but for its cache of layouts
   and still frames.

   A frame draws each stroke as one lit run: a blanked point where the run
   starts, then lit points no further apart than :point-spacing, every
   vertex among them. Scrolling text is cut where it crosses the window's
   edges, so no light reaches past them."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.fonts.hershey-simplex :as font]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [java.text Normalizer Normalizer$Form]
           [java.util.concurrent ConcurrentHashMap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def default-text
  "What a Text item draws when it has no text it can read."
  "LASER")

(def max-length
  "The most characters a Text item draws."
  64)

(def ranges
  "Each number of the Text preset: [min max default]."
  {:size [0.05 1.0 0.3]
   :letter-spacing [-0.5 1.0 0.0]
   :scroll-speed [0.02 2.0 0.25]
   :window [0.2 2.0 2.0]
   :point-spacing [0.005 0.1 0.02]})

(def ^:const max-width
  "The widest still text is drawn with :fit? on, in -1..1 units."
  1.9)

(def ^:private folds
  {0x2018 "'" 0x2019 "'" 0x201A "'" 0x2032 "'"
   0x201C "\"" 0x201D "\"" 0x201E "\"" 0x2033 "\""
   0x2010 "-" 0x2011 "-" 0x2013 "-" 0x2014 "-" 0x2212 "-"
   0x2026 "..." 0x00D7 "x" 0x00F7 "/"
   0x00DF "ss" 0x00E6 "ae" 0x00C6 "AE" 0x0153 "oe" 0x0152 "OE"
   0x00F8 "o" 0x00D8 "O" 0x0142 "l" 0x0141 "L" 0x0111 "d" 0x0110 "D"
   0x00A0 " " 0x0009 " " 0x000A " " 0x000D " "})

(defn- in-font? [^long cp]
  (and (< cp 0x10000) (contains? font/glyphs (char cp))))

(defn fold-text
  "s as the font can draw it, at most n characters: accents stripped
   (é → e), a few characters the font lacks mapped onto ones it has (curly
   quotes, dashes, …, ß, æ, ø), and every other character dropped. nil
   when s isn't a string."
  [s ^long n]
  (when (string? s)
    (let [decomposed (Normalizer/normalize ^String s Normalizer$Form/NFD)
          sb (StringBuilder.)]
      (.forEach (.codePoints decomposed)
                (reify java.util.function.IntConsumer
                  (accept [_ cp]
                    (if (in-font? cp)
                      (.appendCodePoint sb cp)
                      (when-let [^String folded (folds cp)]
                        (.append sb folded))))))
      (let [out (.toString sb)]
        (if (> (count out) n) (subs out 0 n) out)))))

(defn- glyph-strokes
  [glyph ^double pen ^double unit ^double half]
  (mapv (fn [stroke]
          (double-array (mapcat (fn [[fx fy]]
                                  [(+ pen (* unit (double fx)))
                                   (- (* unit (double fy)) half)])
                                stroke)))
        (:strokes glyph)))

(defn layout
  "text (fold-text's) in -1..1 units, at size (a capital's height) and
   letter-spacing (a multiple of size between characters): {:strokes
   :width w}, each stroke a double array x0 y0 x1 y1 …, its left edge at
   x = 0 and its capitals from y = -size/2 to size/2. Nothing writes to the
   arrays once made."
  [text ^double size ^double letter-spacing]
  (let [unit (/ size (double font/cap-height))
        half (/ size 2.0)
        gap (* letter-spacing size)]
    (loop [cs (seq text) pen 0.0 strokes (transient [])]
      (if-let [c (first cs)]
        (let [glyph (font/glyphs c)
              next-pen (+ pen (* unit (double (:advance glyph))))]
          (recur (next cs)
                 (if (next cs) (+ next-pen gap) next-pen)
                 (reduce conj! strokes (glyph-strokes glyph pen unit half))))
        {:strokes (persistent! strokes) :width pen}))))

(def ^:private ^ConcurrentHashMap cache (ConcurrentHashMap.))

(def ^:private cache-limit 256)

(defn- cached [k f]
  (or (.get cache k)
      (let [v (f)]
        (when (> (.size cache) (long cache-limit))
          (.clear cache))
        (.put cache k v)
        v)))

(defn- cached-layout [text size letter-spacing]
  (cached [:layout text size letter-spacing] #(layout text size letter-spacing)))

(defn- draw
  [{:keys [strokes]} scale dx lo hi spacing [r g b]]
  (let [strokes (vec strokes)
        n-strokes (count strokes)
        scale (double scale) dx (double dx) lo (double lo) hi (double hi)
        spacing (double spacing) r (double r) g (double g) b (double b)]
    (loop [si 0 out (transient [])]
      (if (< si n-strokes)
        (let [^doubles s (strokes si)
              n (quot (alength s) 2)]
          (recur
           (inc si)
           (if (= 1 n)
             (let [x (+ dx (* scale (aget s 0))) y (* scale (aget s 1))]
               (if (and (<= lo x) (<= x hi))
                 (-> out (conj! (t/blanked-point x y)) (conj! (t/make-point x y r g b)))
                 out))
             (loop [i 1 out out lit? false]
               (if (< i n)
                 (let [ax (+ dx (* scale (aget s (* 2 (dec i)))))
                       ay (* scale (aget s (inc (* 2 (dec i)))))
                       bx (+ dx (* scale (aget s (* 2 i))))
                       by (* scale (aget s (inc (* 2 i))))
                       ddx (- bx ax)
                       ddy (- by ay)
                       inside? (and (<= lo ax) (<= ax hi))
                       ta (/ (- lo ax) ddx)
                       tb (/ (- hi ax) ddx)
                       t0 (if (zero? ddx) (if inside? 0.0 1.0) (Math/max 0.0 (Math/min ta tb)))
                       t1 (if (zero? ddx) (if inside? 1.0 0.0) (Math/min 1.0 (Math/max ta tb)))]
                   (if (< t1 t0)
                     (recur (inc i) out false)
                     (let [x1 (+ ax (* t0 ddx)) y1 (+ ay (* t0 ddy))
                           x2 (+ ax (* t1 ddx)) y2 (+ ay (* t1 ddy))
                           out (if (or (not lit?) (pos? t0))
                                 (-> out (conj! (t/blanked-point x1 y1)) (conj! (t/make-point x1 y1 r g b)))
                                 out)
                           rx (- x2 x1) ry (- y2 y1)
                           steps (max 1 (long (Math/ceil (/ (Math/sqrt (+ (* rx rx) (* ry ry))) spacing))))
                           out (loop [k 1 out out]
                                 (if (<= k steps)
                                   (let [f (/ (double k) (double steps))]
                                     (recur (inc k) (conj! out (t/make-point (+ x1 (* f rx)) (+ y1 (* f ry)) r g b))))
                                   out))]
                       (recur (inc i) out (>= t1 1.0)))))
                 out)))))
        (persistent! out)))))

(defn- number-param ^double [params k]
  (let [[lo hi default] (ranges k)]
    (cue-timing/finite-in (params k) lo hi default)))

(defn- rgb [params]
  (mapv #(cue-timing/finite-in (params %) 0.0 1.0 1.0) [:red :green :blue]))

(defn shown-text
  "What a Text item with :text raw draws, its label says and its text box
   shows: raw as the font draws it (fold-text), or default-text when raw
   isn't a string. The one reader of a Text item's :text."
  [raw]
  (cached [:text raw] #(or (fold-text raw max-length) default-text)))

(defn- text-of [params]
  (shown-text (:text params)))

(defn- still-frame
  [text params]
  (let [{:keys [width] :as lay} (cached-layout text (number-param params :size) (number-param params :letter-spacing))
        width (double width)
        scale (if (and (true? (:fit? params)) (> width max-width)) (/ max-width width) 1.0)
        w (* scale width)
        half (/ max-width 2.0)
        dx (case (:align params)
             :left (- half)
             :right (- half w)
             (- (/ w 2.0)))]
    (draw lay scale dx Double/NEGATIVE_INFINITY Double/POSITIVE_INFINITY (number-param params :point-spacing) (rgb params))))

(defn- scroll-frame
  [text params timing-ctx]
  (let [{:keys [width] :as lay} (cached-layout text (number-param params :size) (number-param params :letter-spacing))
        window (number-param params :window)
        half (/ window 2.0)
        beats (double (or (cue-timing/finite (:effective-beats timing-ctx)) 0.0))
        travelled (* (number-param params :scroll-speed) 2.0 beats)
        period (+ (double width) window)
        dx (- half (u/mod-double travelled period))]
    (draw lay 1.0 dx (- half) half (number-param params :point-spacing) (rgb params))))

(defn text-frame
  "The Text preset's timed generator: params' :text (shown-text) as a frame
   at timing-ctx.
   - :motion :still (and anything but :scroll): placed by :align (:left,
     :right, else centred) in a max-width span, shrunk to fit it when :fit?
     is true; the same params give the same frame, from the cache.
   - :motion :scroll: moving left by :scroll-speed screen widths a beat of
     timing-ctx's :effective-beats (a bad or missing one is 0), from just
     past the right edge of a :window wide span centred on x = 0, coming
     round again once it has left; only the part inside the window is lit.
   Its numbers are read as a file may have them, each clamped to ranges
   (or its default there); [] when there is nothing to draw."
  [params timing-ctx]
  (if (= :scroll (:motion params))
    (scroll-frame (text-of params) params timing-ctx)
    (cached [:still params] #(still-frame (text-of params) params))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
