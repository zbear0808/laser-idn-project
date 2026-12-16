(ns stroke-fonts
  "Writes src/laser_show/animation/fonts/: NewStroke (CC0) from font.lib, symbol.lib and
  charlist.txt of newstroke-font.tgz (vovanium.ru/sledy/newstroke), accents composed by
  charlist.txt's rules (fontconv.awk's), never its GPL-headed newstroke_font.cpp; Hershey
  Simplex, Script, Duplex from futural, scripts, futuram.jhf (kamalmostafa/hershey-fonts).
  clj -M scripts/stroke_fonts.clj <unpacked-newstroke-folder> <jhf-folder>"
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(def ^:private scale 50)

(def ^:private x-height -14)

(def ^:private cap-height -21)

(def ^:private sym-height -16)

(def ^:private transforms
  {\! [-1 1 0] \- [1 -1 x-height] \= [1 -1 cap-height] \~ [1 -1 sym-height]
   \+ [-1 -1 x-height] \% [-1 -1 cap-height] \* [-1 -1 sym-height]
   \^ [1 1 -13] \` [-1 1 -13] \. [1 1 6] \, [-1 1 6]})

(defn- unit [n]
  (let [v (/ (Long/parseLong n) scale)]
    (when-not (integer? v)
      (throw (ex-info (str "not a whole font unit: " n) {:n n})))
    v))

(defn- read-lib
  [path]
  (loop [lines (str/split-lines (slurp path)) glyph nil out {}]
    (if-let [line (first lines)]
      (let [[k & fs :as fields] (str/split (str/trim line) #"\s+")]
        (case k
          "DEF" (recur (rest lines) {:name (first fs) :strokes [] :anchors {"-" [0 0]} :left 0 :right 0} out)
          "P" (let [n (Long/parseLong (first fs))
                    coords (take (* 2 n) (drop 5 fields))
                    pts (dedupe (map (fn [[x y]] [(unit x) (- (unit y))]) (partition 2 coords)))]
                (recur (rest lines) (update glyph :strokes conj (vec pts)) out))
          "X" (let [[pin _ x y] fs
                    x (unit x) y (- (unit y))
                    g (assoc-in glyph [:anchors pin] [x y])
                    g (cond
                        (or (and (pos? x) (= "~" pin)) (= "S" pin)) (assoc g :right x)
                        (or (and (<= x 0) (= "~" pin)) (= "P" pin)) (assoc g :left x)
                        :else g)]
                (recur (rest lines) g out))
          "ENDDEF" (recur (rest lines) nil (assoc out (:name glyph) glyph))
          (recur (rest lines) glyph out)))
      out)))

(defn- parts [glyph-name]
  (let [c (first glyph-name)]
    (if-let [[sx sy oy] (transforms c)]
      [(subs glyph-name 1) sx sy oy]
      [glyph-name 1 1 0])))

(defn- known? [lib glyph-name]
  (contains? lib (first (parts glyph-name))))

(defn- placed [lib glyph-name ofx ofy]
  (let [[n sx sy oy] (parts glyph-name)]
    (mapv (fn [stroke] (vec (dedupe (map (fn [[x y]] [(+ ofx (* sx x)) (+ ofy oy (* sy y))]) stroke))))
          (:strokes (lib n)))))

(defn- anchor-offset [lib base accent anchor]
  (if (or (str/blank? anchor) (= "#" anchor))
    [0 0]
    (let [[cpin apin] (if (str/includes? anchor "=") (str/split anchor #"=" 2) [anchor anchor])
          [bn bsx bsy boy] (parts base)
          [an asx asy aoy] (parts accent)
          [bx by :as b] (get-in lib [bn :anchors cpin])
          [ax ay :as a] (get-in lib [an :anchors apin])]
      (if (and b a)
        [(- (* bsx bx) (* asx ax)) (- (+ (* bsy by) boy) (* asy ay) aoy)]
        [0 0]))))

(defn- metric [lib glyph-name side]
  (let [[n sx] (parts glyph-name)
        {:keys [left right]} (lib n)
        v (if (neg? sx)
            (if (= :left side) right left)
            (if (= :left side) left right))]
    (* sx v)))

(defn- composed
  [lib [base & accents] cx]
  (let [pairs (take-while (fn [[g]] (and (some? g) (not= "#" g))) (partition-all 2 accents))
        offsets (mapv (fn [[g anchor]] (anchor-offset lib base g anchor)) pairs)]
    (when (and (known? lib base) (every? #(known? lib (first %)) pairs))
      {:strokes (into (placed lib base cx 0)
                      (mapcat (fn [[g] [ox oy]] (placed lib g (+ cx ox) oy)) pairs offsets))
       :first-ofx (if (seq offsets) (ffirst offsets) 0)})))

(defn- dist [lib a b]
  (- (metric lib a :right) (metric lib b :left)))

(defn- glyph [strokes left right]
  {:advance (- right left)
   :strokes (mapv (fn [s] (mapv (fn [[x y]] [(- x left) (- y)]) s)) (remove empty? strokes))})

(defn- newstroke-glyphs
  [lib charlist]
  (loop [lines (str/split-lines (slurp charlist)) code 0 lig nil out (sorted-map) missing []]
    (if-let [line (first lines)]
      (let [[k & fs] (str/split (str/trim line) #"\s+")
            fs (vec fs)]
        (case k
          "startchar" (recur (rest lines) (Long/parseLong (first fs)) lig out missing)
          "skipcodes" (recur (rest lines) (+ code (Long/parseLong (first fs))) lig out missing)
          ("+" "+w" "+p")
          (let [c (composed lib fs 0)
                [base accent] fs]
            (recur (rest lines) (inc code) lig
                   (if c
                     (let [ofx2 (long (:first-ofx c))
                           [left right] (case k
                                          "+" [(metric lib base :left) (metric lib base :right)]
                                          "+w" [(metric lib base :left) (+ ofx2 (metric lib accent :right))]
                                          "+p" [(+ ofx2 (metric lib accent :left)) (metric lib base :right)])]
                       (assoc out code (glyph (:strokes c) left right)))
                     out)
                   (if c missing (conj missing [code line]))))
          "+(" (recur (rest lines) (inc code) {:code code :first (first fs) :prev (first fs) :cx 0
                                               :parts [(composed lib fs 0)]}
                      out missing)
          ("+|" "+)")
          (let [ok? (and (every? some? (:parts lig)) (known? lib (first fs)))
                cx (if ok? (+ (:cx lig) (dist lib (:prev lig) (first fs))) 0)
                lig (-> lig (assoc :cx cx :prev (first fs)) (update :parts conj (when ok? (composed lib fs cx))))]
            (cond
              (= "+|" k) (recur (rest lines) code lig out missing)
              (every? some? (:parts lig))
              (recur (rest lines) code nil
                     (assoc out (:code lig) (glyph (mapcat :strokes (:parts lig))
                                                   (metric lib (:first lig) :left)
                                                   (+ cx (metric lib (first fs) :right))))
                     missing)
              :else (recur (rest lines) code nil out (conj missing [(:code lig) line]))))
          (recur (rest lines) code lig out missing)))
      {:glyphs out :missing missing})))

(defn- jhf-glyphs
  [path]
  (into (sorted-map)
        (map-indexed
         (fn [i line]
           (let [c (fn [ch] (- (int ch) (int \R)))
                 left (c (nth line 8))
                 right (c (nth line 9))
                 body (subs line 10)
                 strokes (->> (str/split body #" R")
                              (map (fn [s] (mapv (fn [[x y]] [(- (c x) left) (- 9 (c y))]) (partition 2 s))))
                              (remove empty?)
                              vec)]
             [(+ 32 i) {:advance (- right left) :strokes strokes}])))
        (take 95 (remove str/blank? (str/split-lines (slurp path))))))

(defn- char-literal [cp]
  (case (long cp)
    32 "\\space"
    (str "\\" (char cp))))

(defn- hershey-source
  [{:keys [ns-name face file]} glyphs]
  (str "(ns laser-show.animation.fonts." ns-name "\n"
       "  \"The Hershey " face " font as laser text's strokes. The Hershey Fonts\n"
       "   were created by Dr. A. V. Hershey at the U. S. National Bureau of\n"
       "   Standards; this format by James Hurt, Cognition, Inc. From " file "\n"
       "   (github.com/kamalmostafa/hershey-fonts) by scripts/stroke_fonts.clj: x\n"
       "   from the glyph's left edge, y up from the baseline.\")\n\n"
       "(def cap-height\n"
       "  \"The height of a capital letter in font units: from the baseline (0)\n"
       "   to 21.\"\n"
       "  21)\n\n"
       "(def glyphs\n"
       "  \"Each printable ASCII character (space to ~) to {:advance :strokes}:\n"
       "   :advance is how far the next character starts to its right, and each\n"
       "   stroke is a polyline [[x y] …] the beam draws lit.\"\n"
       "  {"
       (str/join "\n   " (map (fn [[cp g]] (str (char-literal cp) " " (pr-str g))) glyphs))
       "})\n"))

(defn- encode-coord [v]
  (let [n (long v)]
    (when-not (< 32 n 127)
      (throw (ex-info (str "coordinate out of the encoding: " v) {:v v})))
    (char n)))

(defn- encode-glyph [cp {:keys [advance strokes]}]
  (str (Long/toHexString cp) " " advance " "
       (str/join " R" (map (fn [s] (apply str (mapcat (fn [[x y]] [(encode-coord (+ 60 x)) (encode-coord (- 85 y))]) s))) strokes))))

(defn- blocks [glyphs]
  (->> glyphs
       (partition-by (fn [[cp]] (quot (long cp) 256)))
       (map (fn [entries] (str/join "\n" (map (fn [[cp g]] (encode-glyph cp g)) entries))))
       vec))

(def ^:private newstroke-decoder
  "(defn- decode-stroke [^String s]
  (mapv (fn [i] [(- (long (int (.charAt s (* 2 i)))) 60) (- 85 (long (int (.charAt s (inc (* 2 i))))))])
        (range (quot (.length s) 2))))

(defn- decode-line [^String line]
  (let [a (.indexOf line \" \")
        b (.indexOf line \" \" (inc a))
        body (subs line (inc b))]
    [(char (Long/parseLong (subs line 0 a) 16))
     {:advance (Long/parseLong (subs line (inc a) b))
      :strokes (if (empty? body) [] (mapv decode-stroke (str/split body #\" R\")))}]))
")

(defn- newstroke-source [glyphs]
  (str "(ns laser-show.animation.fonts.newstroke\n"
       "  \"The NewStroke font by Vladimir Uryvaev as data for laser text: Latin\n"
       "   with its accents, Greek, Cyrillic and symbols, one stroke per line of\n"
       "   each letter. CC0 1.0 (licenses/CC0-1.0.txt). Built from newstroke-\n"
       "   font.tgz (vovanium.ru/sledy/newstroke) by scripts/stroke_fonts.clj: x\n"
       "   from the glyph's left edge, y up from the baseline.\"\n"
       "  (:require [clojure.string :as str]))\n\n"
       "(set! *warn-on-reflection* true)\n\n"
       "(def cap-height\n"
       "  \"The height of a capital letter in font units: from the baseline (0)\n"
       "   to 21.\"\n"
       "  21)\n\n"
       "(def ^:private blocks\n  "
       (str/join "\n   " (cons (str "[" (pr-str (first (blocks glyphs)))) (map pr-str (rest (blocks glyphs)))))
       "])\n\n"
       newstroke-decoder
       "\n(def glyphs\n"
       "  \"Each character the font draws to {:advance :strokes}, decoded as the\n"
       "   namespace loads, never on the show clock: :advance is how far the next\n"
       "   character starts, each stroke a lit polyline [[x y] …].\"\n"
       "  (into {} (comp (mapcat str/split-lines) (map decode-line)) blocks))\n"))

(def ^:private hershey-faces
  [{:ns-name "hershey-simplex" :face "Simplex Roman" :file "futural.jhf" :out "hershey_simplex.clj"}
   {:ns-name "hershey-script" :face "Simplex Script" :file "scripts.jhf" :out "hershey_script.clj"}
   {:ns-name "hershey-duplex" :face "Duplex Roman" :file "futuram.jhf" :out "hershey_duplex.clj"}])

(def ^:private out-dir "src/laser_show/animation/fonts")

(defn -main
  "Writes the four font namespaces from the NewStroke and Hershey folders."
  [newstroke-dir hershey-dir]
  (let [lib (merge (read-lib (io/file newstroke-dir "symbol.lib")) (read-lib (io/file newstroke-dir "font.lib")))
        {:keys [glyphs missing]} (newstroke-glyphs lib (io/file newstroke-dir "charlist.txt"))
        glyphs (into (sorted-map) (filter (fn [[cp]] (< (long cp) 0x10000))) glyphs)]
    (spit (io/file out-dir "newstroke.clj") (newstroke-source glyphs))
    (println "NewStroke:" (count glyphs) "glyphs;" (count missing) "code points left out for a glyph the libraries don't have")
    (doseq [{:keys [file out] :as face} hershey-faces]
      (spit (io/file out-dir out) (hershey-source face (jhf-glyphs (io/file hershey-dir file))))
      (println (:face face) "from" file))))

(when (seq *command-line-args*)
  (apply -main *command-line-args*))
