(ns laser-show.animation.text-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fonts :as fonts]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.text :as text]
            [laser-show.animation.types :as t]
            [laser-show.test-support.points :as points]))

(defn- text-raw [params beats]
  (presets/generate-frame-with-params :text params {:effective-beats beats :time-ms 0.0}))

(defn- text-at [params beats]
  (frame/->vectors (text-raw params beats)))

(defn- still [params] (text-at params 0.0))

(defn- lit-xs [frame]
  (map first (remove t/blanked? frame)))

(defn- span [xs]
  (- (double (apply max xs)) (double (apply min xs))))

(defn- runs [frame]
  (->> frame
       (partition-by t/blanked?)
       (remove #(t/blanked? (first %)))))

(defn- frames-close? [a b]
  (and (= (count a) (count b))
       (every? true? (map (fn [p q] (every? #(< (Math/abs (- (double (p %)) (double (q %)))) 1e-9) (range 5))) a b))))

(defn- dist [[x1 y1] [x2 y2]]
  (Math/hypot (- (double x2) (double x1)) (- (double y2) (double y1))))

(deftest fold-text-test
  (testing "what each font draws of what was typed"
    (doseq [[typed newstroke ascii] [["Café" "Café" "Cafe"]
                                     ["straße" "straße" "strasse"]
                                     ["Phở" "Phở" "Pho"]
                                     ["Москва" "Москва" ""]
                                     ["Ελλάδα" "Ελλάδα" ""]
                                     ["日本" "" ""]
                                     ["A😀B" "AB" "AB"]
                                     ["A B" "A B" "A B"]]]
      (is (= newstroke (text/fold-text typed 64 :newstroke)) typed)
      (doseq [font [:simplex :script :duplex]]
        (is (= ascii (text/fold-text typed 64 font)) (str typed " " font)))))
  (is (= "Uber Muller" (text/fold-text "Über Müller" 64 :simplex)))
  (is (= "\"OK\" - 'a'" (text/fold-text "“OK” – ‘a’" 64 :simplex)))
  (is (= "strasse... aeo" (text/fold-text "straße… æø" 64 :simplex)))
  (is (= "“OK” – ‘a’" (text/fold-text "“OK” – ‘a’" 64 :newstroke)) "NewStroke has the quotes and dashes")
  (is (= "Café" (text/fold-text "Cafe\u0301" 64 :newstroke)) "a combining accent composes (NFC)")
  (is (= "AB" (text/fold-text "A𠀡B" 64 :simplex)) "a character past U+FFFF, whose low 16 bits are a printable one")
  (is (= "" (text/fold-text "🏴󠁧󠁢󠁥󠁮󠁧󠁿" 64 :newstroke)) "a flag's tag characters")
  (is (= "A B" (text/fold-text "A\tB" 64 :simplex)))
  (is (= "ABC" (text/fold-text "ABCDEF" 3 :newstroke)))
  (is (= "" (text/fold-text "" 64 :newstroke)))
  (testing "never a character outside the font"
    (doseq [font [:newstroke :simplex :script :duplex]]
      (let [glyphs (fonts/glyphs font)]
        (is (every? #(contains? glyphs %) (text/fold-text "Ça va? Ελλάδα Москва 日本 ǣ ß 😀 ‽" 64 font)) (str font)))))
  (doseq [bad [nil 42 ##NaN :kw ["A"]]]
    (is (nil? (text/fold-text bad 64 :newstroke)) (pr-str bad))))

(deftest typed-text-test
  (is (= "Café" (text/typed-text "Café" 64)))
  (is (= "A😀B" (text/typed-text "A😀B" 64)))
  (is (= "A B C D" (text/typed-text "A\tB\nC\rD" 64)))
  (is (= (apply str (repeat 64 "A")) (text/typed-text (apply str (repeat 70 "A")) 64)))
  (is (= "😀😀" (text/typed-text "😀😀😀" 2)) "never half a pair")
  (doseq [bad [42 nil ##NaN :x]]
    (is (nil? (text/typed-text bad 64)) (pr-str bad))))

(deftest accents-draw-in-newstroke-test
  (let [lit (fn [p] (count (remove t/blanked? (still p))))]
    (is (> (lit {:text "É" :font :newstroke}) (lit {:text "E" :font :newstroke})) "the accent is drawn")
    (is (= (still {:text "E" :font :simplex}) (still {:text "É" :font :simplex})) "Simplex draws its base letter")
    (is (seq (still {:text "Москва"})) "NewStroke is the default")
    (is (= [] (still {:text "Москва" :font :simplex})))
    (is (= (still {:text "Москва"}) (still {:text "Москва" :font :comic})) "an unknown font reads as NewStroke")))

(deftest still-draws-strokes-test
  (let [frame (still {:text "I"})]
    (is (t/blanked? (first frame)))
    (is (= 1 (count (runs frame))))
    (is (<= 16 (count (remove t/blanked? frame))) "0.3 tall at 0.02 apart")
    (is (every? #(< (Math/abs (double %)) 1e-9) (lit-xs frame)) "centred on x = 0"))
  (let [frame (still {:text "HI"})
        xs (lit-xs frame)]
    (is (= 4 (count (runs frame))) "H's three strokes and I's one")
    (is (= 4 (count (filter t/blanked? frame))))
    (is (< (Math/abs (+ (double (apply min xs)) (double (apply max xs)))) 0.05) "about centred")))

(def ^:private banner {:motion :scroll :text "HI" :scroll-speed 0.25 :window 2.0})

(defn- runs-well-made? [frame]
  (and (every? points/finite-point? frame)
       (or (empty? frame) (t/blanked? (first frame)))
       (every? (fn [[a b]]
                 (cond
                   (t/blanked? a) (and (not (t/blanked? b)) (< (dist a b) 1e-12))
                   (t/blanked? b) true
                   :else (<= (dist a b) (+ 0.02 1e-9))))
               (partition 2 1 frame))))

(deftest strokes-blank-between-test
  (testing "each run opens with one blanked point where its first lit one is, then lit points at most :point-spacing apart"
    (doseq [s ["HI" "Wg@" "HELLO WORLD"]]
      (is (runs-well-made? (still {:text s})) s))
    (doseq [b (range 0.0 30.0 0.37)]
      (is (runs-well-made? (text-at (assoc banner :window 1.0 :text "HELLO WORLD") b)) (str "scrolling, at " b)))))

(deftest still-aligns-test
  (let [w (span (lit-xs (still {:text "HI"})))]
    (is (< (double (apply min (lit-xs (still {:text "HI" :align :left})))) -0.85) "at the left, but for H's side bearing")
    (is (> (double (apply max (lit-xs (still {:text "HI" :align :right})))) 0.85))
    (is (< (Math/abs (- w (span (lit-xs (still {:text "HI" :align :left}))))) 1e-9))))

(deftest still-fit-test
  (let [fitted (still {:text "HELLO WORLD" :size 0.5})
        unfitted (still {:text "HELLO WORLD" :size 0.5 :fit? false})]
    (is (<= (span (lit-xs fitted)) text/max-width))
    (is (> (span (map first unfitted)) 1.9) "unfitted it runs off both edges")
    (is (every? points/finite-point? unfitted))))

(deftest empty-text-draws-nothing-test
  (doseq [s ["" "   " "😀"]]
    (is (= [] (still {:text s})) (pr-str s))))

(deftest bad-text-draws-the-default-test
  (doseq [bad [42 nil ##NaN :x]]
    (is (= (still {:text text/default-text}) (still {:text bad})) (pr-str bad))
    (is (= text/default-text (text/shown-text bad :newstroke)))))

(deftest characters-past-the-font-never-throw-test
  (doseq [font [:newstroke :simplex :script :duplex nil :comic 42]
          s ["A𠀡B" "🏴󠁧󠁢󠁥󠁮󠁧󠁿" (apply str (repeat 40 "𠀡A")) "日本 Москва ‽ ǣ"]]
    (is (vector? (still {:text s :font font})) (str font " " s))
    (is (vector? (text-at (assoc banner :text s :font font) 2.0)) (str font " " s))))

(deftest bad-numbers-take-their-defaults-test
  (is (= (still {:text "HI"})
         (still {:text "HI" :size ##NaN :letter-spacing "x" :point-spacing ##Inf :red nil :green ##-Inf :blue "1"}))))

(deftest black-text-is-dark-test
  (is (every? t/blanked? (still {:text "HI" :red 0.0 :green 0.0 :blue 0.0}))))

(deftest still-cache-returns-same-frame-test
  (is (true? (frame/frame? (text-raw {:text "SAME"} 0.0))))
  (is (identical? (text-raw {:text "SAME"} 0.0) (text-raw {:text "SAME"} 0.0)))
  (is (= (still {:text "cafe" :font :simplex}) (still {:text "café" :font :simplex}))))

(deftest scroll-moves-with-beats-test
  (is (= [] (text-at banner 0.0)) "it starts just past the right edge")
  (let [at-2 (lit-xs (text-at banner 2.0))
        at-3 (lit-xs (text-at banner 3.0))]
    (is (seq at-2))
    (is (< (Math/abs (- (double (apply min at-2))
                        (+ 0.95 (double (apply min (lit-xs (still (assoc banner :motion :still :align :left))))))))
           1e-9)
        "after 2 beats its left edge is at x = 0, where still text set left has it at -0.95")
    (is (< (Math/abs (- (- (double (apply min at-2)) (double (apply min at-3))) 0.5)) 1e-9)
        "half a screen a beat later")))

(deftest scroll-wraps-test
  (let [w (:width (text/layout :newstroke "HI" 0.3 0.0))
        period-beats (/ (+ (double w) 2.0) 0.5)]
    (doseq [b [1.0 2.5 3.25]]
      (is (frames-close? (text-at banner b) (text-at banner (+ b period-beats))) (str b)))))

(deftest scroll-cuts-at-window-test
  (let [narrow (assoc banner :window 1.0 :text "HELLO WORLD")]
    (doseq [b (range 0.0 30.0 0.37)]
      (let [frame (text-at narrow b)]
        (is (every? points/finite-point? frame))
        (is (every? #(<= (Math/abs (double %)) (+ 0.5 1e-9)) (lit-xs frame)) (str b))))
    (let [frame (text-at narrow 3.0)]
      (is (some #(< (Math/abs (- (Math/abs (double %)) 0.5)) 1e-9) (lit-xs frame))
          "a stroke crossing the edge is lit up to it"))))

(deftest bad-beats-read-as-zero-test
  (doseq [ctx [{:effective-beats ##NaN} {} {:effective-beats "4"}]]
    (is (= (text-at banner 0.0) (frame/->vectors (presets/generate-frame-with-params :text banner ctx))) (pr-str ctx))))

(def ^:private golden-cases
  [{:text "HI"}
   {:text "HELLO WORLD" :size 0.5}
   {:text "Wg@" :align :left :letter-spacing 0.2 :point-spacing 0.01}
   {:text "Café 42" :red 1.0 :green 0.0 :blue 0.5 :align :right :size 0.2}])

(defn- golden-digest [frame]
  [(count frame) (hash (mapv (fn [p] (mapv #(Math/round (* 65536.0 (double %))) p)) frame))])

(def ^:private simplex-golden
  [[63 1236343278] [17 -1989727621]
   [325 -444570571] [186 1364303671]
   [469 843098159] [346 63916730]
   [195 826886960] [145 259186877]])

(def ^:private newstroke-golden
  [[62 548839472] [17 -492709866]
   [285 -1288670901] [164 1521639206]
   [370 -2091293167] [260 -1756373592]
   [180 -937571498] [138 -1077128669]])

(defn- golden-frames [font]
  (vec (for [p golden-cases motion [:still :scroll]]
         (golden-digest (text-at (assoc p :font font :motion motion :window 1.2) 3.0)))))

(deftest frames-golden-test
  (testing "still and scrolling frames in Simplex, as recorded before draw moved to animation.strokes"
    (is (= simplex-golden (golden-frames :simplex))))
  (testing "and in NewStroke, as recorded when it came"
    (is (= newstroke-golden (golden-frames :newstroke)))))

(deftest a-long-text-is-cut-before-it-is-kept-test
  (let [^java.util.concurrent.ConcurrentHashMap cache @#'text/cache
        long-text (apply str "Café " (repeat 5000 "W"))
        longest-key-text #(->> (.keySet cache) (mapcat (fn [k] (tree-seq coll? seq k))) (filter string?) (map count) (reduce max 0))]
    (.clear cache)
    (is (= (str "Café " (apply str (repeat 59 "W"))) (text/shown-text long-text :newstroke)))
    (is (= (text/box-text long-text) (text/shown-text long-text :newstroke)))
    (is (seq (still {:text long-text})))
    (is (seq (text-at (assoc banner :text long-text) 2.0)))
    (is (<= (longest-key-text) text/max-length) "no cache key holds more than the 64 characters drawn")))
