(ns laser-show.animation.text
  "Laser text (the Text preset): a string in one of the stroke fonts
   (animation.fonts), folded to what that font draws only as it is drawn,
   still or scrolling across a window, each stroke one lit run after a blanked
   point. Scrolling text is cut at the window's edges, so no light passes
   them. Pure but for its cache of layouts and still frames."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.fonts :as fonts]
            [laser-show.animation.strokes :as strokes]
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

(defn- in-font? [glyphs ^long cp]
  (and (< cp 0x10000) (contains? glyphs (char cp))))

(defn- nfd-base ^long [^long cp]
  (let [^String d (Normalizer/normalize (String. (Character/toChars cp)) Normalizer$Form/NFD)]
    (long (.codePointAt d 0))))

(defn- fold-char! [^StringBuilder sb glyphs ^long cp]
  (let [base (nfd-base cp)]
    (cond
      (in-font? glyphs cp) (.appendCodePoint sb cp)
      (in-font? glyphs base) (.appendCodePoint sb base)
      :else (when-let [^String folded (or (folds cp) (folds base))]
              (.append sb folded)))))

(defn fold-text
  "s as the font with id font draws it, at most n characters: each one (after
   NFC) kept when the font has it, else its base letter if the font has that,
   else mapped (“ to \", ß to ss …), else dropped; nil when s isn't a string."
  [s ^long n font]
  (when (string? s)
    (let [glyphs (fonts/glyphs font)
          composed (Normalizer/normalize ^String s Normalizer$Form/NFC)
          sb (StringBuilder.)]
      (.forEach (.codePoints composed)
                (reify java.util.function.IntConsumer
                  (accept [_ cp] (fold-char! sb glyphs cp))))
      (let [out (.toString sb)]
        (if (> (count out) n) (subs out 0 n) out)))))

(defn typed-text
  "What a Text item keeps of the typed string s: at most n code points,
   never half a surrogate pair, with tabs and line breaks as spaces; nil
   when s isn't a string."
  [s ^long n]
  (when (string? s)
    (let [sb (StringBuilder.)]
      (.forEach (.limit (.codePoints ^String s) n)
                (reify java.util.function.IntConsumer
                  (accept [_ cp] (.appendCodePoint sb (if (or (== cp 9) (== cp 10) (== cp 13)) (int 32) cp)))))
      (.toString sb))))

(defn- glyph-strokes
  [glyph ^double pen ^double unit ^double half]
  (mapv (fn [stroke]
          (double-array (mapcat (fn [[fx fy]]
                                  [(+ pen (* unit (double fx)))
                                   (- (* unit (double fy)) half)])
                                stroke)))
        (:strokes glyph)))

(defn layout
  "{:strokes :width} of text, every character one the font with id font has
   (fold-text), at size (a capital's height) and letter-spacing: each stroke
   a double array x0 y0 x1 y1 …, never written once made."
  [font text ^double size ^double letter-spacing]
  (let [glyphs (fonts/glyphs font)
        unit (/ size (double (fonts/cap-height font)))
        half (/ size 2.0)
        gap (* letter-spacing size)]
    (loop [cs (seq text) pen 0.0 strokes (transient [])]
      (if-let [c (first cs)]
        (let [glyph (glyphs c)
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

(defn- cached-layout [font text size letter-spacing]
  (cached [:layout font text size letter-spacing] #(layout font text size letter-spacing)))

(defn- number-param ^double [params k]
  (let [[lo hi default] (ranges k)]
    (cue-timing/finite-in (params k) lo hi default)))

(defn- rgb [params]
  (mapv #(cue-timing/finite-in (params %) 0.0 1.0 1.0) [:red :green :blue]))

(defn box-text
  "What a Text item with :text raw keeps and its text box shows and edits:
   raw as typed (typed-text), or default-text when raw isn't a string."
  [raw]
  (if (string? raw) (typed-text raw max-length) default-text))

(defn- cut [raw]
  (if (and (string? raw) (> (.length ^String raw) (long max-length)))
    (box-text raw)
    raw))

(defn shown-text
  "What a Text item with :text raw in the font font draws and its label says:
   its box-text, cut before anything else, folded to that font (fold-text).
   With box-text, the one reader of a Text item's :text."
  [raw font]
  (let [font (fonts/font-id font)
        t (cut raw)]
    (cached [:text t font] #(fold-text (box-text t) max-length font))))

(defn- text-of [params]
  (shown-text (:text params) (:font params)))

(defn- still-frame
  [text params]
  (let [{:keys [width] :as lay} (cached-layout (fonts/font-id (:font params)) text (number-param params :size) (number-param params :letter-spacing))
        width (double width)
        scale (if (and (true? (:fit? params)) (> width max-width)) (/ max-width width) 1.0)
        w (* scale width)
        half (/ max-width 2.0)
        dx (case (:align params)
             :left (- half)
             :right (- half w)
             (- (/ w 2.0)))]
    (strokes/draw (:strokes lay) scale dx Double/NEGATIVE_INFINITY Double/POSITIVE_INFINITY (number-param params :point-spacing) (rgb params))))

(defn- scroll-frame
  [text params timing-ctx]
  (let [{:keys [width] :as lay} (cached-layout (fonts/font-id (:font params)) text (number-param params :size) (number-param params :letter-spacing))
        window (number-param params :window)
        half (/ window 2.0)
        beats (double (or (cue-timing/finite (:effective-beats timing-ctx)) 0.0))
        travelled (* (number-param params :scroll-speed) 2.0 beats)
        period (+ (double width) window)
        dx (- half (u/mod-double travelled period))]
    (strokes/draw (:strokes lay) 1.0 dx (- half) half (number-param params :point-spacing) (rgb params))))

(defn text-frame
  "The Text preset's frame of params' :text in its :font at timing-ctx: :still (placed by
   :align, fitted with :fit?, cached) or :scroll (lit only inside :window);
   each number clamped to its range; [] for nothing to draw."
  [params timing-ctx]
  (if (= :scroll (:motion params))
    (scroll-frame (text-of params) params timing-ctx)
    (let [raw (:text params)
          t (cut raw)
          params (if (identical? raw t) params (assoc params :text t))]
      (cached [:still params] #(still-frame (text-of params) params)))))
