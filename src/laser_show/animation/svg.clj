(ns laser-show.animation.svg
  "An SVG drawing read into one laser frame (frame-of): the subset of
   own-content's contract §1, read by the JDK's own XML parser with DTDs and
   external entities off, its shapes built with java.awt.geom, fitted to
   ±0.95, flattened into runs, held to point-budget, ordered so each run
   starts near where the last ended, and drawn as animation.strokes draws
   text. Pure."
  (:require [clojure.string :as str]
            [laser-show.animation.strokes :as strokes]
            [laser-show.animation.svg-path :as svg-path])
  (:import [java.awt Shape]
           [java.awt.geom AffineTransform Ellipse2D$Double Line2D$Double Path2D$Double PathIterator
            Rectangle2D Rectangle2D$Double RoundRectangle2D$Double]
           [java.io ByteArrayInputStream StringReader]
           [javax.xml XMLConstants]
           [javax.xml.parsers DocumentBuilder DocumentBuilderFactory]
           [org.w3c.dom Document Element Node]
           [org.xml.sax EntityResolver ErrorHandler InputSource SAXException]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def max-bytes
  "The largest SVG file read: 4 MiB."
  (* 4 1024 1024))

(def point-budget
  "The most points an imported frame has."
  1000)

(def fit-width
  "The longer side of an imported drawing, in -1..1 units: the width Text
   fits its text to."
  1.9)

(def spacing
  "The furthest apart two lit points of an import start out: Text's default
   Detail."
  0.02)

(def flatness
  "How far, in output units, a flattened curve may stray from the curve."
  0.001)

(def ^:private widest-spacing 0.2)

(def ^:private epsilons [0.002 0.004 0.008 0.016 0.032])

(def ^:private max-depth 256)

(def ^:private max-elements 50000)

(def ^:private max-outline-points 1000000)

(def ^:private max-use-depth 8)

(def ^:private dark-limit 0.2)

(def ^:private svg-ns "http://www.w3.org/2000/svg")

(def ^:private xlink-ns "http://www.w3.org/1999/xlink")

(defn- refuse! [reason data]
  (throw (ex-info (str "SVG refused: " (name reason)) (assoc data :reason reason))))

(defn- builder ^DocumentBuilder []
  (let [f (DocumentBuilderFactory/newInstance)]
    (.setNamespaceAware f true)
    (.setFeature f XMLConstants/FEATURE_SECURE_PROCESSING true)
    (.setAttribute f XMLConstants/ACCESS_EXTERNAL_DTD "")
    (.setAttribute f XMLConstants/ACCESS_EXTERNAL_SCHEMA "")
    (.setAttribute f "jdk.xml.maxElementDepth" (str max-depth))
    (.setFeature f "http://xml.org/sax/features/external-general-entities" false)
    (.setFeature f "http://xml.org/sax/features/external-parameter-entities" false)
    (.setFeature f "http://apache.org/xml/features/nonvalidating/load-external-dtd" false)
    (.setXIncludeAware f false)
    (.setExpandEntityReferences f true)
    (doto (.newDocumentBuilder f)
      (.setEntityResolver (reify EntityResolver
                            (resolveEntity [_ _ _] (InputSource. (StringReader. "")))))
      (.setErrorHandler (reify ErrorHandler
                          (warning [_ _])
                          (error [_ e] (throw e))
                          (fatalError [_ e] (throw e)))))))

(defn- first-sentence [^String s]
  (let [t (str/trim (str s))
        cut (str/index-of t ". ")]
    (str/replace (if cut (subs t 0 cut) t) #"\.$" "")))

(defn- parse ^Document [^bytes data]
  (try
    (.parse (builder) (ByteArrayInputStream. data))
    (catch SAXException e
      (let [msg (str (ex-message e))]
        (cond
          (str/includes? msg "JAXP00010006") (refuse! :too-deep {})
          (re-find #"JAXP0001000[1-5]" msg) (refuse! :entities {})
          :else (refuse! :not-svg {:detail (first-sentence msg)}))))))

(defn- svg-element? [^Node n]
  (and (instance? Element n) (= svg-ns (.getNamespaceURI n))))

(defn- local-name ^String [^Element el]
  (.getLocalName el))

(defn- child-elements [^Element el]
  (loop [^Node n (.getFirstChild el) out (transient [])]
    (if n
      (recur (.getNextSibling n) (if (instance? Element n) (conj! out n) out))
      (persistent! out))))

(defn- survey
  [^Element root]
  (loop [stack (list root) n 0 ids (transient {}) styles (transient [])]
    (if-let [^Element el (first stack)]
      (let [n (inc n)]
        (when (> n (long max-elements)) (refuse! :too-detailed {}))
        (let [id (.getAttribute el "id")
              style? (and (svg-element? el) (= "style" (local-name el)))]
          (recur (into (rest stack) (rseq (child-elements el)))
                 n
                 (if (and (seq id) (not (contains? ids id))) (assoc! ids id el) ids)
                 (if style? (conj! styles (.getTextContent el)) styles))))
      {:ids (persistent! ids) :styles (persistent! styles)})))

(defn- declarations [s]
  (into {}
        (keep (fn [decl]
                (when-let [i (str/index-of decl ":")]
                  (let [k (str/lower-case (str/trim (subs decl 0 i)))
                        v (str/trim (str/replace (subs decl (inc (long i))) #"(?i)!\s*important" ""))]
                    (when (and (seq k) (seq v)) [k v])))))
        (str/split (str s) #";")))

(def ^:private simple-selector #"^(\*|[A-Za-z][\w-]*)?(?:\.([\w-]+))?$")

(defn- selector [s]
  (let [s (str/trim s)]
    (if-let [[_ id] (re-matches #"^#([\w-]+)$" s)]
      {:id id :spec [1 0 0]}
      (when-let [[_ t c] (when (seq s) (re-matches simple-selector s))]
        {:type (when (and t (not= "*" t)) t)
         :class c
         :spec [0 (if c 1 0) (if (and t (not= "*" t)) 1 0)]}))))

(defn- skip-block ^long [^String s ^long i]
  (loop [i i depth 0]
    (cond
      (>= i (.length s)) i
      (= \{ (.charAt s i)) (recur (inc i) (inc depth))
      (= \} (.charAt s i)) (if (<= depth 1) (inc i) (recur (inc i) (dec depth)))
      (and (zero? depth) (= \; (.charAt s i))) (inc i)
      :else (recur (inc i) depth))))

(defn- css-rules [texts]
  (let [^String css (str/replace (str/join "\n" texts) #"(?s)/\*.*?\*/" "")]
    (loop [i 0 out (transient [])]
      (let [i (long (loop [i i] (if (and (< i (.length css)) (Character/isWhitespace (.charAt css i))) (recur (inc i)) i)))]
        (cond
          (>= i (.length css)) (persistent! out)
          (= \@ (.charAt css i)) (recur (skip-block css i) out)
          :else
          (let [open (str/index-of css "{" i)
                close (when open (str/index-of css "}" open))]
            (if (and open close)
              (let [sels (mapv selector (str/split (subs css i open) #","))
                    decls (declarations (subs css (inc (long open)) close))]
                (recur (inc (long close))
                       (if (every? some? sels)
                         (reduce (fn [out sel] (conj! out (assoc sel :decls decls :order (count out)))) out sels)
                         out)))
              (persistent! out))))))))

(defn- matches? [{:keys [id type class]} ^Element el]
  (and (or (nil? id) (= id (.getAttribute el "id")))
       (or (nil? type) (= type (local-name el)))
       (or (nil? class) (some #{class} (str/split (str/trim (.getAttribute el "class")) #"\s+")))))

(defn- rule-decls [rules ^Element el]
  (->> rules
       (filter #(matches? % el))
       (sort-by (juxt :spec :order))
       (map :decls)
       (apply merge {})))

(def ^:private named-colours
  {"aliceblue" 0xf0f8ff "antiquewhite" 0xfaebd7 "aqua" 0x00ffff "aquamarine" 0x7fffd4 "azure" 0xf0ffff
   "beige" 0xf5f5dc "bisque" 0xffe4c4 "black" 0x000000 "blanchedalmond" 0xffebcd "blue" 0x0000ff
   "blueviolet" 0x8a2be2 "brown" 0xa52a2a "burlywood" 0xdeb887 "cadetblue" 0x5f9ea0 "chartreuse" 0x7fff00
   "chocolate" 0xd2691e "coral" 0xff7f50 "cornflowerblue" 0x6495ed "cornsilk" 0xfff8dc "crimson" 0xdc143c
   "cyan" 0x00ffff "darkblue" 0x00008b "darkcyan" 0x008b8b "darkgoldenrod" 0xb8860b "darkgray" 0xa9a9a9
   "darkgreen" 0x006400 "darkgrey" 0xa9a9a9 "darkkhaki" 0xbdb76b "darkmagenta" 0x8b008b
   "darkolivegreen" 0x556b2f "darkorange" 0xff8c00 "darkorchid" 0x9932cc "darkred" 0x8b0000
   "darksalmon" 0xe9967a "darkseagreen" 0x8fbc8f "darkslateblue" 0x483d8b "darkslategray" 0x2f4f4f
   "darkslategrey" 0x2f4f4f "darkturquoise" 0x00ced1 "darkviolet" 0x9400d3 "deeppink" 0xff1493
   "deepskyblue" 0x00bfff "dimgray" 0x696969 "dimgrey" 0x696969 "dodgerblue" 0x1e90ff "firebrick" 0xb22222
   "floralwhite" 0xfffaf0 "forestgreen" 0x228b22 "fuchsia" 0xff00ff "gainsboro" 0xdcdcdc
   "ghostwhite" 0xf8f8ff "gold" 0xffd700 "goldenrod" 0xdaa520 "gray" 0x808080 "green" 0x008000
   "greenyellow" 0xadff2f "grey" 0x808080 "honeydew" 0xf0fff0 "hotpink" 0xff69b4 "indianred" 0xcd5c5c
   "indigo" 0x4b0082 "ivory" 0xfffff0 "khaki" 0xf0e68c "lavender" 0xe6e6fa "lavenderblush" 0xfff0f5
   "lawngreen" 0x7cfc00 "lemonchiffon" 0xfffacd "lightblue" 0xadd8e6 "lightcoral" 0xf08080
   "lightcyan" 0xe0ffff "lightgoldenrodyellow" 0xfafad2 "lightgray" 0xd3d3d3 "lightgreen" 0x90ee90
   "lightgrey" 0xd3d3d3 "lightpink" 0xffb6c1 "lightsalmon" 0xffa07a "lightseagreen" 0x20b2aa
   "lightskyblue" 0x87cefa "lightslategray" 0x778899 "lightslategrey" 0x778899 "lightsteelblue" 0xb0c4de
   "lightyellow" 0xffffe0 "lime" 0x00ff00 "limegreen" 0x32cd32 "linen" 0xfaf0e6 "magenta" 0xff00ff
   "maroon" 0x800000 "mediumaquamarine" 0x66cdaa "mediumblue" 0x0000cd "mediumorchid" 0xba55d3
   "mediumpurple" 0x9370db "mediumseagreen" 0x3cb371 "mediumslateblue" 0x7b68ee
   "mediumspringgreen" 0x00fa9a "mediumturquoise" 0x48d1cc "mediumvioletred" 0xc71585
   "midnightblue" 0x191970 "mintcream" 0xf5fffa "mistyrose" 0xffe4e1 "moccasin" 0xffe4b5
   "navajowhite" 0xffdead "navy" 0x000080 "oldlace" 0xfdf5e6 "olive" 0x808000 "olivedrab" 0x6b8e23
   "orange" 0xffa500 "orangered" 0xff4500 "orchid" 0xda70d6 "palegoldenrod" 0xeee8aa "palegreen" 0x98fb98
   "paleturquoise" 0xafeeee "palevioletred" 0xdb7093 "papayawhip" 0xffefd5 "peachpuff" 0xffdab9
   "peru" 0xcd853f "pink" 0xffc0cb "plum" 0xdda0dd "powderblue" 0xb0e0e6 "purple" 0x800080
   "rebeccapurple" 0x663399 "red" 0xff0000 "rosybrown" 0xbc8f8f "royalblue" 0x4169e1
   "saddlebrown" 0x8b4513 "salmon" 0xfa8072 "sandybrown" 0xf4a460 "seagreen" 0x2e8b57 "seashell" 0xfff5ee
   "sienna" 0xa0522d "silver" 0xc0c0c0 "skyblue" 0x87ceeb "slateblue" 0x6a5acd "slategray" 0x708090
   "slategrey" 0x708090 "snow" 0xfffafa "springgreen" 0x00ff7f "steelblue" 0x4682b4 "tan" 0xd2b48c
   "teal" 0x008080 "thistle" 0xd8bfd8 "tomato" 0xff6347 "turquoise" 0x40e0d0 "violet" 0xee82ee
   "wheat" 0xf5deb3 "white" 0xffffff "whitesmoke" 0xf5f5f5 "yellow" 0xffff00 "yellowgreen" 0x9acd32})

(defn- rgb-of-int [^long v]
  [(/ (double (bit-and (bit-shift-right v 16) 0xff)) 255.0)
   (/ (double (bit-and (bit-shift-right v 8) 0xff)) 255.0)
   (/ (double (bit-and v 0xff)) 255.0)])

(defn- hex-colour [^String h]
  (when (re-matches #"[0-9a-fA-F]+" h)
    (case (count h)
      (3 4) (rgb-of-int (Long/parseLong (apply str (mapcat #(vector % %) (take 3 h))) 16))
      (6 8) (rgb-of-int (Long/parseLong (subs h 0 6) 16))
      nil)))

(defn- channel [^String s]
  (let [pct? (str/ends-with? s "%")
        v (first (svg-path/numbers (if pct? (subs s 0 (dec (count s))) s)))]
    (when v
      (max 0.0 (min 1.0 (if pct? (/ (double v) 100.0) (/ (double v) 255.0)))))))

(defn- functional-colour [^String s]
  (when-let [[_ body] (re-matches #"(?i)rgba?\(\s*([^)]*)\)" s)]
    (let [parts (remove str/blank? (str/split (first (str/split body #"/")) #"[\s,]+"))
          chans (mapv channel (take 3 parts))]
      (when (and (<= 3 (count parts) 4) (every? some? chans))
        chans))))

(def ^:private white [1.0 1.0 1.0])

(def ^:private unread {:rgb white :unread? true})

(defn- colour
  "A paint or color value's {:rgb} or :none, unread (white) for one it
   can't read, or :current for currentColor."
  [value]
  (let [v (str/trim (str value))
        lower (str/lower-case v)]
    (cond
      (#{"none" "transparent"} lower) :none
      (= "currentcolor" lower) :current
      (str/starts-with? v "#") (if-let [c (hex-colour (subs v 1))] {:rgb c} unread)
      (contains? named-colours lower) {:rgb (rgb-of-int (long (named-colours lower)))}
      :else (if-let [c (functional-colour v)] {:rgb c} unread))))

(defn- own-value [decls rules-decls ^Element el prop]
  (let [attr (.getAttribute el ^String prop)]
    (or (get decls prop) (get rules-decls prop) (when (seq attr) attr))))

(defn- gradient-stop [ids rules id]
  (loop [id id seen #{}]
    (when-let [^Element g (when-not (contains? seen id) (get ids id))]
      (when (#{"linearGradient" "radialGradient"} (local-name g))
        (if-let [^Element stop (first (filter #(and (svg-element? %) (= "stop" (local-name %))) (child-elements g)))]
          (own-value (declarations (.getAttribute stop "style")) (rule-decls rules stop) stop "stop-color")
          (let [href (str (or (not-empty (.getAttribute g "href")) (.getAttributeNS g xlink-ns "href")))]
            (when (str/starts-with? href "#")
              (recur (subs href 1) (conj seen id)))))))))

(defn- paint
  [{:keys [ids rules]} value current]
  (let [resolve-c #(let [c (colour %)] (if (= :current c) current c))]
    (if-let [[_ id fallback] (re-matches #"(?s)\s*url\(\s*['\"]?#([^)'\"]+)['\"]?\s*\)\s*(.*)" (str value))]
      (if-let [stop (gradient-stop ids rules id)]
        (let [c (resolve-c stop)] (if (:unread? c) {:rgb white} c))
        (if (str/blank? fallback) {:rgb white} (resolve-c fallback)))
      (resolve-c value))))

(defn- styled
  [ctx ^Element el parent]
  (let [decls (declarations (.getAttribute el "style"))
        rd (rule-decls (:rules ctx) el)
        own (fn [prop] (let [v (own-value decls rd el prop)] (when-not (= "inherit" v) v)))
        color (if-let [c (own "color")]
                (let [c (colour c)] (if (map? c) (if (:unread? c) (:color parent) c) (:color parent)))
                (:color parent))]
    {:color color
     :fill (if-let [v (own "fill")] (paint ctx v color) (:fill parent))
     :stroke (if-let [v (own "stroke")] (paint ctx v color) (:stroke parent))
     :visibility (or (some-> (own "visibility") str/trim str/lower-case) (:visibility parent))
     :display (some-> (own "display") str/trim str/lower-case)}))

(def ^:private initial-style
  {:color {:rgb [0.0 0.0 0.0]} :fill {:rgb [0.0 0.0 0.0]} :stroke :none :visibility "visible"})

(defn- note! [notes k]
  (vswap! notes update k (fnil inc 0)))

(defn- lengths [^Element el attrs]
  (let [vs (mapv #(svg-path/length (.getAttribute el ^String %)) attrs)]
    (when (every? some? vs) (mapv double vs))))

(defn- polyline-shape ^Shape [^Element el close?]
  (let [nums (svg-path/numbers (.getAttribute el "points"))
        pts (partition 2 nums)]
    (when (<= 2 (count pts))
      (let [p (Path2D$Double.)]
        (.moveTo p (double (ffirst pts)) (double (second (first pts))))
        (doseq [[x y] (rest pts)] (.lineTo p (double x) (double y)))
        (when close? (.closePath p))
        p))))

(defn- rect-shape ^Shape [[x y w h rx ry] ^Element el]
  (let [x (double x) y (double y) w (double w) h (double h)
        rx? (.hasAttribute el "rx") ry? (.hasAttribute el "ry")
        rx (Math/max 0.0 (double (if rx? rx (if ry? ry 0.0))))
        ry (Math/max 0.0 (double (if ry? ry (if rx? rx 0.0))))
        rx (Math/min rx (/ w 2.0)) ry (Math/min ry (/ h 2.0))]
    (when (and (pos? w) (pos? h))
      (if (and (pos? rx) (pos? ry))
        (RoundRectangle2D$Double. x y w h (* 2.0 rx) (* 2.0 ry))
        (Rectangle2D$Double. x y w h)))))

(defn- shape-of
  "The element's shape in its own coordinates: a Shape, nil for nothing to
   draw, or :length-not-read / {:shape :path-error? true}."
  [^Element el]
  (let [with-lengths (fn [attrs f] (if-let [vs (lengths el attrs)] (f vs) :length-not-read))]
    (case (local-name el)
      "path" (let [{:keys [path error?]} (svg-path/path (.getAttribute el "d"))]
               {:shape path :path-error? error?})
      "rect" (with-lengths ["x" "y" "width" "height" "rx" "ry"] #(rect-shape % el))
      "circle" (with-lengths ["cx" "cy" "r"]
                 (fn [[cx cy r]] (when (pos? (double r))
                                   (Ellipse2D$Double. (- (double cx) (double r)) (- (double cy) (double r))
                                                      (* 2.0 (double r)) (* 2.0 (double r))))))
      "ellipse" (with-lengths ["cx" "cy" "rx" "ry"]
                  (fn [[cx cy rx ry]] (when (and (pos? (double rx)) (pos? (double ry)))
                                        (Ellipse2D$Double. (- (double cx) (double rx)) (- (double cy) (double ry))
                                                           (* 2.0 (double rx)) (* 2.0 (double ry))))))
      "line" (with-lengths ["x1" "y1" "x2" "y2"]
               (fn [[x1 y1 x2 y2]] (Line2D$Double. (double x1) (double y1) (double x2) (double y2))))
      "polyline" (polyline-shape el false)
      "polygon" (polyline-shape el true)
      nil)))

(defn- finite-bounds? [^Shape s]
  (let [^Rectangle2D b (.getBounds2D s)]
    (every? #(Double/isFinite (double %)) [(.getX b) (.getY b) (.getWidth b) (.getHeight b)])))

(defn- shape-colour [notes {:keys [fill stroke]}]
  (let [chosen (if (= :none stroke) fill stroke)]
    (when-not (= :none chosen)
      (when (:unread? chosen) (note! notes :colour-not-read))
      (let [rgb (:rgb chosen)]
        (if (< (double (apply max rgb)) (double dark-limit))
          (do (note! notes :dark-drawn-white) white)
          rgb)))))

(defn- draw-shape! [ctx ^Element el ^AffineTransform at style]
  (let [{:keys [notes shapes]} ctx
        made (shape-of el)
        [^Shape shape path-error?] (if (map? made) [(:shape made) (:path-error? made)] [made false])]
    (when path-error? (note! notes :path-error))
    (cond
      (= :length-not-read made) (note! notes :length-not-read)
      (nil? shape) nil
      (not (#{"visible" nil} (:visibility style))) nil
      :else (when-let [rgb (shape-colour notes style)]
              (let [placed (.createTransformedShape at shape)]
                (if (finite-bounds? placed)
                  (vswap! shapes conj {:shape placed :rgb rgb})
                  (note! notes :non-finite)))))))

(defn- href-of ^String [^Element el]
  (str (or (not-empty (.getAttribute el "href")) (.getAttributeNS el xlink-ns "href"))))

(def ^:private group-elements #{"svg" "g" "a" "switch"})

(def ^:private counted-elements #{"text" "image" "foreignObject"})

(defn- walk!
  [ctx ^Element el ^AffineTransform parent-at parent-style uses symbol-ok?]
  (when (svg-element? el)
    (when (> (long (vswap! (:visited ctx) #(inc (long %)))) (long max-elements))
      (refuse! :too-detailed {}))
    (let [style (styled ctx el parent-style)
          tag (local-name el)
          at (AffineTransform. parent-at)]
      (when-let [t (svg-path/transform (.getAttribute el "transform"))]
        (.concatenate at t))
      (when-not (= "none" (:display style))
        (cond
          (or (contains? group-elements tag) (and symbol-ok? (= "symbol" tag)))
          (doseq [child (child-elements el)]
            (walk! ctx child at style uses false))

          (= "use" tag)
          (let [href (href-of el)]
            (cond
              (not (str/starts-with? href "#"))
              (when (seq href) (note! (:notes ctx) [:not-drawn "use"]))

              (or (contains? uses href) (>= (count uses) (long max-use-depth)))
              nil

              :else
              (when-let [target (get (:ids ctx) (subs href 1))]
                (if-let [[x y] (lengths el ["x" "y"])]
                  (walk! ctx target (doto at (.translate (double x) (double y))) style (conj uses href) true)
                  (note! (:notes ctx) :length-not-read)))))

          (contains? counted-elements tag)
          (note! (:notes ctx) [:not-drawn tag])

          :else
          (draw-shape! ctx el at style))))))

(defn- run-of [^doubles buf ^long n closed? rgb]
  (let [xy (java.util.Arrays/copyOf buf (* 2 n))]
    (loop [i 1 len 0.0]
      (if (< i n)
        (recur (inc i) (+ len (Math/hypot (- (aget xy (* 2 i)) (aget xy (* 2 (dec i))))
                                          (- (aget xy (inc (* 2 i))) (aget xy (inc (* 2 (dec i))))))))
        (when (pos? len)
          {:xy xy :closed? closed? :rgb rgb :length len})))))

(defn- clamp-unit ^double [^double v]
  (let [half (/ (double fit-width) 2.0)]
    (Math/max (- half) (Math/min half v))))

(defn- flatten-shape
  [{:keys [^Shape shape rgb]} ^AffineTransform fit budget]
  (let [it (.getPathIterator shape fit (double flatness))
        c (double-array 6)]
    (loop [buf (double-array 64) n 0 sx 0.0 sy 0.0 runs (transient [])]
      (let [finish (fn [closed?] (if (> n 1) (if-let [r (run-of buf n closed? rgb)] (conj! runs r) runs) runs))]
        (if (.isDone it)
          (persistent! (finish false))
          (let [seg (.currentSegment it c)
                x (clamp-unit (aget c 0)) y (clamp-unit (aget c 1))]
            (.next it)
            (condp == seg
              PathIterator/SEG_MOVETO
              (let [runs (finish false) b (double-array 64)]
                (aset b 0 x) (aset b 1 y)
                (when (> (long (vswap! budget #(inc (long %)))) (long max-outline-points)) (refuse! :too-detailed {}))
                (recur b 1 x y runs))

              PathIterator/SEG_CLOSE
              (let [closing? (and (pos? n) (or (not= sx (aget buf (* 2 (dec n)))) (not= sy (aget buf (inc (* 2 (dec n)))))))
                    buf (if (and closing? (>= (* 2 (inc n)) (alength buf))) (java.util.Arrays/copyOf buf (* 4 (inc n))) buf)
                    n (if closing? (do (aset buf (* 2 n) sx) (aset buf (inc (* 2 n)) sy) (inc n)) n)
                    runs (if (> n 1) (if-let [r (run-of buf n true rgb)] (conj! runs r) runs) runs)
                    b (double-array 64)]
                (aset b 0 sx) (aset b 1 sy)
                (recur b 1 sx sy runs))

              (if (and (pos? n) (== x (aget buf (* 2 (dec n)))) (== y (aget buf (inc (* 2 (dec n))))))
                (recur buf n sx sy runs)
                (let [buf (if (>= (* 2 (inc n)) (alength buf)) (java.util.Arrays/copyOf buf (* 4 (inc n))) buf)]
                  (when (> (long (vswap! budget #(inc (long %)))) (long max-outline-points)) (refuse! :too-detailed {}))
                  (aset buf (* 2 n) x) (aset buf (inc (* 2 n)) y)
                  (recur buf (inc n) sx sy runs))))))))))

(defn- fit-transform ^AffineTransform [shapes]
  (when (seq shapes)
    (let [^Rectangle2D b (reduce (fn [^Rectangle2D acc {:keys [^Shape shape]}]
                                   (let [r (.getBounds2D shape)]
                                     (if acc (.createUnion acc r) r)))
                                 nil shapes)
          w (.getWidth b) h (.getHeight b)
          s (/ (double fit-width) (Math/max w h))]
      (when (and (Double/isFinite s) (pos? s))
        (AffineTransform. s 0.0 0.0 (- s) (- (* s (.getCenterX b))) (* s (.getCenterY b)))))))

(defn- total-points ^long [runs ^double spacing]
  (reduce (fn [^long t {:keys [xy]}] (+ t (strokes/stroke-count xy spacing))) 0 runs))

(defn- fits? [runs spacing]
  (<= (total-points runs spacing) (long point-budget)))

(defn- smallest-spacing [runs]
  (cond
    (fits? runs spacing) spacing
    (fits? runs widest-spacing) (loop [lo (double spacing) hi (double widest-spacing) k 0]
                                  (if (< k 40)
                                    (let [mid (/ (+ lo hi) 2.0)]
                                      (if (fits? runs mid) (recur lo mid (inc k)) (recur mid hi (inc k))))
                                    hi))
    :else nil))

(defn- seg-distance ^double [^doubles xy ^long i ^long a ^long b]
  (let [px (aget xy (* 2 i)) py (aget xy (inc (* 2 i)))
        ax (aget xy (* 2 a)) ay (aget xy (inc (* 2 a)))
        dx (- (aget xy (* 2 b)) ax) dy (- (aget xy (inc (* 2 b))) ay)
        l2 (+ (* dx dx) (* dy dy))]
    (if (zero? l2)
      (Math/hypot (- px ax) (- py ay))
      (let [t (Math/max 0.0 (Math/min 1.0 (/ (+ (* (- px ax) dx) (* (- py ay) dy)) l2)))]
        (Math/hypot (- px (+ ax (* t dx))) (- py (+ ay (* t dy))))))))

(defn- simplify-xy ^doubles [^doubles xy ^double eps]
  (let [n (quot (alength xy) 2)
        keep (boolean-array n)]
    (aset keep 0 true)
    (aset keep (dec n) true)
    (loop [stack (list [0 (dec n)])]
      (when-let [[a b] (first stack)]
        (let [a (long a) b (long b)
              [far d] (loop [i (inc a) far -1 d -1.0]
                        (if (< i b)
                          (let [di (seg-distance xy i a b)]
                            (if (> di d) (recur (inc i) i di) (recur (inc i) far d)))
                          [far d]))]
          (if (> (double d) eps)
            (do (aset keep (long far) true)
                (recur (conj (rest stack) [a far] [far b])))
            (recur (rest stack))))))
    (double-array (mapcat (fn [i] [(aget xy (* 2 (long i))) (aget xy (inc (* 2 (long i))))])
                          (filter #(aget keep (long %)) (range n))))))

(defn- simplified [runs eps]
  (mapv #(update % :xy simplify-xy eps) runs))

(defn- budgeted
  [runs notes]
  (or (some (fn [[eps rs]] (when-let [s (smallest-spacing rs)] {:runs rs :spacing s}))
            (cons [0.0 runs] (map (fn [eps] [eps (simplified runs eps)]) epsilons)))
      (let [rs (simplified runs (peek epsilons))
            counts (mapv #(strokes/stroke-count (:xy %) widest-spacing) rs)
            by-size (sort-by (juxt #(:length (rs %)) -) (range (count rs)))
            left-out (loop [total (reduce + counts) order by-size out #{}]
                       (if (and (> (long total) (long point-budget)) (seq order))
                         (recur (- (long total) (long (counts (first order)))) (rest order) (conj out (first order)))
                         out))
            kept (vec (keep-indexed (fn [i r] (when-not (contains? left-out i) r)) rs))]
        (when (empty? kept) (refuse! :too-detailed {}))
        (vswap! notes assoc :left-out (count left-out))
        {:runs kept :spacing widest-spacing})))

(defn- end-xy [{:keys [^doubles xy]}]
  [(aget xy (- (alength xy) 2)) (aget xy (dec (alength xy)))])

(defn- start-xy [{:keys [^doubles xy]}]
  [(aget xy 0) (aget xy 1)])

(defn- reversed [{:keys [^doubles xy] :as run}]
  (let [n (quot (alength xy) 2)
        out (double-array (alength xy))]
    (dotimes [i n]
      (aset out (* 2 i) (aget xy (* 2 (- n 1 i))))
      (aset out (inc (* 2 i)) (aget xy (inc (* 2 (- n 1 i))))))
    (assoc run :xy out)))

(defn- dist ^double [[ax ay] [bx by]]
  (Math/hypot (- (double ax) (double bx)) (- (double ay) (double by))))

(defn- ordered [runs]
  (loop [out [(first runs)] left (vec (rest runs))]
    (if (empty? left)
      out
      (let [here (end-xy (peek out))
            [best-i best-run]
            (reduce (fn [[bi br bd :as best] i]
                      (let [r (left i)
                            ds (dist here (start-xy r))
                            de (if (:closed? r) Double/POSITIVE_INFINITY (dist here (end-xy r)))
                            [d cand] (if (< de ds) [de (reversed r)] [ds r])]
                        (if (or (nil? bi) (< (double d) (double bd))) [i cand d] best)))
                    [nil nil nil]
                    (range (count left)))]
        (recur (conj out best-run) (into (subvec left 0 best-i) (subvec left (inc (long best-i)))))))))

(def ^:private note-order
  [:dark-drawn-white :left-out :path-error :non-finite :length-not-read :colour-not-read])

(def ^:private not-drawn-order ["text" "image" "foreignObject" "use"])

(defn- notes-of [counts]
  (into (vec (keep (fn [el] (when-let [n (counts [:not-drawn el])] {:note :not-drawn :element el :count n}))
                   not-drawn-order))
        (keep (fn [k] (let [n (counts k)] (when (and n (pos? (long n))) {:note k :count n}))))
        note-order))

(defn frame-of
  "The SVG file's bytes data as {:frame [LaserPoint …] :notes [{:note …} …]}:
   one frame of at most point-budget points, every point inside ±0.95.
   Throws ex-info {:reason :compressed, :not-svg, :entities, :too-deep,
   :too-detailed or :empty} for a file it won't draw (refusal-text)."
  [^bytes data]
  (when (and (>= (alength data) 2) (== 0x1f (bit-and 0xff (aget data 0))) (== 0x8b (bit-and 0xff (aget data 1))))
    (refuse! :compressed {}))
  (let [doc (parse data)
        root (.getDocumentElement doc)]
    (when-not (and (svg-element? root) (= "svg" (local-name root)))
      (refuse! :not-svg {:detail "its root element isn't svg"}))
    (let [{:keys [ids styles]} (survey root)
          notes (volatile! {})
          shapes (volatile! [])
          ctx {:ids ids :rules (css-rules styles) :notes notes :shapes shapes :visited (volatile! 0)}]
      (walk! ctx root (AffineTransform.) initial-style #{} false)
      (let [fit (fit-transform @shapes)
            budget (volatile! 0)
            runs (if fit (into [] (mapcat #(flatten-shape % fit budget)) @shapes) [])]
        (when (empty? runs)
          (refuse! :empty {:notes (notes-of @notes)}))
        (let [{:keys [runs spacing]} (budgeted runs notes)]
          {:frame (into [] (mapcat (fn [{:keys [xy rgb]}]
                                     (strokes/draw [xy] 1.0 0.0 Double/NEGATIVE_INFINITY Double/POSITIVE_INFINITY spacing rgb)))
                        (ordered runs))
           :notes (notes-of @notes)})))))

(defn- grouped [n]
  (String/format java.util.Locale/ROOT "%,d" (object-array [n])))

(defn- counted [n one many]
  (str n " " (if (== 1 (long n)) one many)))

(defn- and-list [xs]
  (let [xs (vec xs)]
    (case (count xs)
      0 ""
      1 (xs 0)
      (str (str/join ", " (pop xs)) " and " (peek xs)))))

(def ^:private element-words
  {"text" ["text element" "text elements"]
   "image" ["image" "images"]
   "foreignObject" ["foreignObject element" "foreignObject elements"]
   "use" ["use of another file" "uses of another file"]})

(defn- not-drawn-text [notes]
  (let [nd (filter #(= :not-drawn (:note %)) notes)
        total (reduce + 0 (map :count nd))]
    (when (seq nd)
      (str (and-list (map (fn [{:keys [element count]}] (apply counted count (element-words element))) nd))
           (if (== 1 (long total)) " isn't drawn" " aren't drawn")))))

(defn- note-sentence [{:keys [note count]}]
  (let [one? (== 1 (long count))]
    (case note
      :dark-drawn-white "Black parts are drawn white: black is no light on a laser."
      :left-out (str (counted count "small shape was" "small shapes were") " left out to stay under "
                     (grouped point-budget) " points.")
      :path-error (str (counted count "path stops" "paths stop") " early at data this app can't read.")
      :non-finite (str (counted count "shape" "shapes") " with numbers out of range "
                       (if one? "isn't" "aren't") " drawn.")
      :length-not-read (str (counted count "shape uses a length" "shapes use lengths") " in % or em and "
                            (if one? "isn't" "aren't") " drawn.")
      :colour-not-read (str (counted count "colour" "colours") " this app can't read "
                            (if one? "is" "are") " drawn white.")
      nil)))

(defn notes-text
  "The warning an import of file-name with notes shows, or nil when there
   are none."
  [file-name notes]
  (when (seq notes)
    (let [nd (not-drawn-text notes)
          text? (some #(= "text" (:element %)) notes)
          rest-sentences (keep note-sentence (remove #(= :not-drawn (:note %)) notes))]
      (str file-name ": "
           (str/join " " (cond-> []
                           nd (conj (str nd (when text? " (convert text to paths in your drawing app)") "."))
                           true (into rest-sentences)))))))

(defn refusal-text
  "What the import says about an SVG file-name that frame-of refused, from
   the ex-data it threw."
  [file-name {:keys [reason detail notes]}]
  (case reason
    :too-big (str file-name " is larger than " (quot (long max-bytes) (* 1024 1024)) " MB, more than an SVG this app reads.")
    :compressed (str file-name " is compressed (SVGZ): save it as plain SVG.")
    :not-svg (str file-name " isn't an SVG file this app can read: " detail ".")
    :entities (str file-name " isn't an SVG file this app can read: it expands entities past the parser's limit.")
    :too-deep (str file-name " nests more than " max-depth " levels of groups.")
    :too-detailed (str file-name " is too detailed: more than " (grouped max-elements)
                       " elements or " (grouped max-outline-points) " outline points.")
    :empty (if-let [nd (not-drawn-text notes)]
             (str file-name " draws nothing this app can read: " nd ".")
             (str file-name " draws nothing this app can read."))
    (str file-name " couldn't be read as an SVG file.")))
