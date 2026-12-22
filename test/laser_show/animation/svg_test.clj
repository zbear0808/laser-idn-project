(ns laser-show.animation.svg-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.svg :as svg]
            [laser-show.animation.types :as t]
            [laser-show.test-support.points :as points])
  (:import [java.io File]
           [java.nio.file Files]))

(defn- svgt-bytes ^bytes [s] (.getBytes ^String s "UTF-8"))

(defn- svgt-fixture ^bytes [name]
  (Files/readAllBytes (.toPath (io/file "test-resources/svg" name))))

(defn- svgt-doc [& body]
  (svgt-bytes (str "<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink'>"
                   (apply str body) "</svg>")))

(defn- svgt-frame-of [data]
  (update (svg/frame-of data) :frame frame/->vectors))

(defn- svgt-refusal [data]
  (try (svg/frame-of data) nil
       (catch clojure.lang.ExceptionInfo e (ex-data e))))

(defn- svgt-runs [frame]
  (->> (partition-by t/blanked? frame)
       (remove #(t/blanked? (first %)))
       vec))

(defn- svgt-close? [a b]
  (< (Math/abs (- (double a) (double b))) 1e-9))

(defn- svgt-rgb [p] (subvec p 2 5))

(defn- svgt-well-made? [frame]
  (and (every? points/finite-point? frame)
       (every? (fn [[x y r g b]] (and (<= (Math/abs (double x)) 0.95) (<= (Math/abs (double y)) 0.95)
                                      (every? #(<= 0.0 (double %) 1.0) [r g b])))
               frame)
       (<= 2 (count frame) svg/point-budget)))

(deftest rect-is-one-closed-run-test
  (let [{:keys [frame notes]} (svgt-frame-of (svgt-fixture "rect.svg"))
        [run :as runs] (svgt-runs frame)
        at (fn [i] (subvec (nth frame i) 0 2))]
    (is (= 288 (count frame)) "2 + 95 + 48 + 95 + 48")
    (is (= 1 (count runs)))
    (is (t/blanked? (first frame)))
    (is (= [-0.95 0.475] (at 1)))
    (is (every? true? (map svgt-close? [0.95 0.475] (at 96))))
    (is (every? true? (map svgt-close? [0.95 -0.475] (at 144))))
    (is (every? true? (map svgt-close? [-0.95 -0.475] (at 239))))
    (is (= [-0.95 0.475] (at 287)) "closed: back at its start")
    (is (every? #(= [1.0 0.0 0.0] (svgt-rgb %)) run))
    (is (= [] notes))))

(deftest fit-centres-and-flips-y-test
  (testing "the blue line: translate then scale, fitted to ±0.95"
    (let [{:keys [frame]} (svgt-frame-of (svgt-doc "<g transform='translate(10,0) scale(2)'><line x2='5' stroke='blue'/></g>"))]
      (is (= 97 (count frame)) "2 + 95")
      (is (= [-0.95 0.0 0.0 0.0 0.0] (first frame)))
      (is (every? true? (map svgt-close? [0.95 0.0] (subvec (peek frame) 0 2))))
      (is (= [0.0 0.0 1.0] (svgt-rgb (peek frame))))))
  (testing "two subpaths: the one above in SVG is above on the laser"
    (let [{:keys [frame]} (svgt-frame-of (svgt-doc "<path d='M0 0 L10 0 M0 5 L10 5' stroke='#fff'/>"))
          ys (map #(set (map (fn [p] (Math/round (* 1000.0 (double (second p))))) %)) (svgt-runs frame))]
      (is (= [#{475} #{-475}] ys))))
  (testing "a circle with nothing set: SVG's black fill, drawn white, radius 0.95"
    (let [{:keys [frame notes]} (svgt-frame-of (svgt-doc "<circle r='10'/>"))
          lit (remove t/blanked? frame)]
      (is (every? #(< (Math/abs (- 0.95 (Math/hypot (first %) (second %)))) 2e-3) lit))
      (is (every? #(= [1.0 1.0 1.0] (svgt-rgb %)) lit))
      (is (= [{:note :dark-drawn-white :count 1}] notes)))))

(defn- svgt-colour-of [& body]
  (let [{:keys [frame]} (svgt-frame-of (apply svgt-doc body))]
    (svgt-rgb (second frame))))

(deftest colour-precedence-test
  (let [style "<style>.a{fill:#0f0}</style>"]
    (is (= [0.0 0.0 1.0] (svgt-colour-of style "<g fill='red'><path class='a' style='fill:blue' d='M0 0 L10 0 L10 10 Z'/></g>"))
        "style beats the rule")
    (is (= [0.0 1.0 0.0] (svgt-colour-of style "<g fill='red'><path class='a' d='M0 0 L10 0 L10 10 Z'/></g>"))
        "the rule beats what the group passes down")
    (is (= [1.0 0.0 0.0] (svgt-colour-of style "<g fill='red'><path d='M0 0 L10 0 L10 10 Z'/></g>"))
        "inherited"))
  (is (= [1.0 1.0 1.0] (svgt-colour-of "<path stroke='#fff' fill='#f00' d='M0 0 L10 0'/>")) "the stroke wins")
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"empty" (svgt-frame-of (svgt-doc "<path fill='none' d='M0 0 L10 0 L5 5Z'/>"))))
  (testing "styles.svg: specificity, then order; comments, @ blocks and combinators skipped"
    (let [file (svgt-fixture "styles.svg")
          {:keys [frame]} (svgt-frame-of file)
          colours (set (map #(svgt-rgb (first %)) (svgt-runs frame)))]
      (is (contains? colours [0.0 0.0 1.0]) "#styled")
      (is (contains? colours [0.0 1.0 0.0]) "#ruled: .a beats path")
      (is (contains? colours [1.0 1.0 1.0]) "#inherits: the path rule beats the group's red")
      (is (contains? colours [1.0 (/ 128.0 255.0) 0.0]) "#by-id")
      (is (contains? colours [(/ 0x64 255.0) (/ 0x95 255.0) (/ 0xed 255.0)]) ".b and rect.c")
      (is (contains? colours [1.0 (/ 0xee 255.0) 0.0]) "currentColor")
      (is (not (contains? colours [1.0 0.0 1.0])) "neither the @media rule nor g > .a")))
  (testing "colour syntaxes"
    (is (= [1.0 0.0 0.0] (svgt-colour-of "<path stroke='#f00a' d='M0 0 L10 0'/>")))
    (is (= [1.0 0.0 0.0] (svgt-colour-of "<path stroke='#ff0000cc' d='M0 0 L10 0'/>")))
    (is (= [1.0 0.0 0.0] (svgt-colour-of "<path stroke='rgb(100%, 0%, 0%)' d='M0 0 L10 0'/>")))
    (is (= [0.0 1.0 0.0] (svgt-colour-of "<path stroke='rgba(0 255 0 / 0.5)' d='M0 0 L10 0'/>")))
    (is (= [0.4 0.2 0.6] (svgt-colour-of "<path stroke='RebeccaPurple' d='M0 0 L10 0'/>")))
    (is (= [1.0 (/ 0x80 255.0) 0.0]
           (svgt-colour-of "<defs><linearGradient id='g'><stop offset='0' stop-color='#ff8000'/><stop offset='1' stop-color='blue'/></linearGradient></defs>"
                           "<path stroke='url(#g)' d='M0 0 L10 0'/>")))
    (is (= [0.0 1.0 0.0] (svgt-colour-of "<path stroke='url(#gone) lime' d='M0 0 L10 0'/>")))
    (is (= [1.0 1.0 1.0] (svgt-colour-of "<path stroke='url(#gone)' d='M0 0 L10 0'/>")))
    (let [{:keys [frame notes]} (svgt-frame-of (svgt-doc "<path stroke='hsl(0, 100%, 50%)' d='M0 0 L10 0'/>"))]
      (is (= [1.0 1.0 1.0] (svgt-rgb (second frame))))
      (is (= [{:note :colour-not-read :count 1}] notes)))))

(deftest dark-draws-white-test
  (let [{:keys [frame notes]} (svgt-frame-of (svgt-doc "<path stroke='#202020' d='M0 0 L10 0'/>"
                                                     "<path stroke='#333333' d='M0 5 L10 5'/>"
                                                     "<path stroke='#000080' d='M0 9 L10 9'/>"))]
    (is (= #{[1.0 1.0 1.0] [0.2 0.2 0.2] [0.0 0.0 (/ 128.0 255.0)]} (set (map #(svgt-rgb (first %)) (svgt-runs frame))))
        "under 0.2 is white; 0.2 and a dark blue's 0.5 stay")
    (is (= [{:note :dark-drawn-white :count 1}] notes))))

(deftest hidden-and-defs-are-not-drawn-test
  (let [{:keys [frame]} (svgt-frame-of (svgt-doc "<defs><path stroke='red' d='M0 0 L50 0'/></defs>"
                                               "<symbol id='s'><path stroke='red' d='M0 0 L50 0'/></symbol>"
                                               "<clipPath><path stroke='red' d='M0 0 L50 0'/></clipPath>"
                                               "<g display='none'><path stroke='red' d='M0 0 L50 0'/></g>"
                                               "<path style='display:none' stroke='red' d='M0 0 L50 0'/>"
                                               "<g visibility='hidden'><path stroke='red' d='M0 0 L50 0'/>"
                                               "<path visibility='visible' stroke='lime' d='M0 10 L10 10'/></g>"
                                               "<path stroke='blue' d='M0 20 L10 20'/>"
                                               "<other:thing xmlns:other='urn:x'><path stroke='red' d='M0 0 L50 0'/></other:thing>"))]
    (is (= #{[0.0 1.0 0.0] [0.0 0.0 1.0]} (set (map #(svgt-rgb (first %)) (svgt-runs frame)))))
    (is (= 2 (count (svgt-runs frame))))))

(deftest use-follows-same-document-refs-test
  (let [{:keys [frame]} (svgt-frame-of (svgt-fixture "groups.svg"))
        colours (frequencies (map #(svgt-rgb (first %)) (svgt-runs frame)))]
    (is (= {[0.0 0.0 1.0] 2 [1.0 1.0 0.0] 1 [0.0 1.0 1.0] 1} colours)
        "the blue line and the used dash, the used symbol's circle, and the looping group's square once: its use of itself stops")
    (is (svgt-well-made? frame)))
  (testing "a use chain stops 8 deep"
    (let [defs (apply str "<defs><path id='u0' stroke='red' d='M0 0 L10 0'/>"
                      (concat (for [i (range 1 12)] (str "<g id='u" i "'><use href='#u" (dec i) "' y='" i "'/></g>"))
                              ["</defs>"]))
          {:keys [frame]} (svgt-frame-of (svgt-doc defs "<use href='#u11'/><path stroke='blue' d='M0 -5 L1 -5'/>"))]
      (is (= [[0.0 0.0 1.0]] (mapv #(svgt-rgb (first %)) (svgt-runs frame))) "u11 needs 12 uses: none reach the path"))))

(deftest an-svg-draws-a-frame-test
  (is (true? (frame/frame? (:frame (svg/frame-of (svgt-fixture "rect.svg")))))))

(deftest not-drawn-elements-are-counted-test
  (let [{:keys [notes]} (svgt-frame-of (svgt-doc "<text>A</text><text>B<tspan>C</tspan></text><image href='x.png'/>"
                                               "<foreignObject/><use href='other.svg#a'/>"
                                               "<path stroke='#fff' d='M0 0 L10 0'/>"))]
    (is (= [{:note :not-drawn :element "text" :count 2}
            {:note :not-drawn :element "image" :count 1}
            {:note :not-drawn :element "foreignObject" :count 1}
            {:note :not-drawn :element "use" :count 1}]
           notes))
    (is (= "club.svg: 2 text elements, 1 image, 1 foreignObject element and 1 use of another file aren't drawn (convert text to paths in your drawing app)."
           (svg/notes-text "club.svg" notes))))
  (let [data (svgt-fixture "text-only.svg")]
    (is (= {:reason :empty :notes [{:note :not-drawn :element "text" :count 1} {:note :not-drawn :element "image" :count 1}]}
           (svgt-refusal data)))
    (is (= "club.svg draws nothing this app can read: 1 text element and 1 image aren't drawn."
           (svg/refusal-text "club.svg" (svgt-refusal data))))))

(deftest non-finite-shapes-are-skipped-test
  (let [{:keys [frame notes]} (svgt-frame-of (svgt-fixture "bad-numbers.svg"))]
    (is (svgt-well-made? frame))
    (is (= [{:note :path-error :count 1} {:note :non-finite :count 2} {:note :length-not-read :count 2}] notes))
    (is (= 2 (count (svgt-runs frame))) "the path up to its error, and the last line")
    (is (= "club.svg: 1 path stops early at data this app can't read. 2 shapes with numbers out of range aren't drawn. 2 shapes use lengths in % or em and aren't drawn."
           (svg/notes-text "club.svg" notes)))))

(deftest doctype-with-internal-entity-reads-test
  (let [{:keys [frame notes]} (svgt-frame-of (svgt-fixture "illustrator-doctype.svg"))]
    (is (svgt-well-made? frame))
    (is (= [(/ 0xe3 255.0) (/ 0x06 255.0) (/ 0x13 255.0)] (svgt-rgb (second frame))))
    (is (= [] notes))))

(deftest external-entities-are-never-read-test
  (let [secret (File/createTempFile "svg-secret" ".txt")
        url (str (.toURI secret))]
    (try
      (spit secret "TOPSECRET")
      (doseq [data [(svgt-bytes (str "<?xml version='1.0'?><!DOCTYPE svg [<!ENTITY x SYSTEM '" url "'>]>"
                                     "<svg xmlns='http://www.w3.org/2000/svg'><desc>&x;</desc><text>&x;</text>"
                                     "<path stroke='#fff' d='M0 0 L10 0'/></svg>"))
                    (svgt-bytes (str "<?xml version='1.0'?><!DOCTYPE svg SYSTEM '" url "'>"
                                     "<svg xmlns='http://www.w3.org/2000/svg'><path stroke='#fff' d='M0 0 L10 0'/></svg>"))
                    (svgt-bytes (str "<?xml version='1.0'?><!DOCTYPE svg [<!ENTITY % p SYSTEM '" url "'> %p;]>"
                                     "<svg xmlns='http://www.w3.org/2000/svg'><path stroke='#fff' d='M0 0 L10 0'/></svg>"))]]
        (let [out (try (svgt-frame-of data) (catch clojure.lang.ExceptionInfo e (ex-data e)))]
          (is (not (str/includes? (pr-str out) "TOPSECRET")))
          (is (not (str/includes? (str (svg/refusal-text "x.svg" out)) "TOPSECRET")))))
      (finally (.delete secret)))))

(deftest entity-expansion-is-refused-test
  (is (= {:reason :entities} (svgt-refusal (svgt-fixture "laughs.svg"))))
  (is (= "club.svg isn't an SVG file this app can read: it expands entities past the parser's limit."
         (svg/refusal-text "club.svg" {:reason :entities}))))

(deftest deep-nesting-is-refused-test
  (is (= {:reason :too-deep} (svgt-refusal (svgt-fixture "deep.svg"))))
  (is (= "club.svg nests more than 256 levels of groups." (svg/refusal-text "club.svg" {:reason :too-deep}))))

(deftest other-refusals-test
  (is (= :not-svg (:reason (svgt-refusal (svgt-fixture "not-svg.svg")))))
  (is (= "club.svg isn't an SVG file this app can read: its root element isn't svg."
         (svg/refusal-text "club.svg" (svgt-refusal (svgt-fixture "not-svg.svg")))))
  (let [r (svgt-refusal (svgt-bytes "<svg xmlns='http://www.w3.org/2000/svg'><g></svg>"))]
    (is (= :not-svg (:reason r)))
    (is (re-matches #"club\.svg isn't an SVG file this app can read: [^.]+\." (svg/refusal-text "club.svg" r))))
  (is (= {:reason :compressed} (svgt-refusal (byte-array [0x1f (unchecked-byte 0x8b) 8 0]))))
  (is (= "club.svg is compressed (SVGZ): save it as plain SVG." (svg/refusal-text "club.svg" {:reason :compressed})))
  (is (= "club.svg is larger than 4 MB, more than an SVG this app reads." (svg/refusal-text "club.svg" {:reason :too-big})))
  (is (= {:reason :too-detailed} (svgt-refusal (apply svgt-doc (repeat 50001 "<g/>")))))
  (is (= "club.svg is too detailed: more than 50,000 elements or 1,000,000 outline points."
         (svg/refusal-text "club.svg" {:reason :too-detailed})))
  (is (= {:reason :empty :notes []} (svgt-refusal (svgt-doc "<circle r='0' stroke='red'/><path d='M10 10 Z' stroke='red'/>"))))
  (is (= "club.svg draws nothing this app can read." (svg/refusal-text "club.svg" {:reason :empty :notes []}))))

(deftest same-bytes-same-frame-test
  (doseq [f ["paths.svg" "groups.svg" "styles.svg" "arcs.svg"]]
    (let [data (svgt-fixture f)]
      (is (= (svgt-frame-of data) (svgt-frame-of data)) f)
      (is (svgt-well-made? (:frame (svgt-frame-of data))) f))))

(deftest order-starts-near-the-last-end-test
  (testing "A, then B reversed, then C"
    (let [{:keys [frame]} (svgt-frame-of (svgt-doc "<path stroke='red' d='M0 0 L1 0'/>"
                                                 "<path stroke='lime' d='M5 0 L2 0'/>"
                                                 "<path stroke='blue' d='M10 0 L11 1 L10 2 Z'/>"))
          runs (svgt-runs frame)
          xs (fn [run] [(first (first run)) (first (last run))])]
      (is (= [[1.0 0.0 0.0] [0.0 1.0 0.0] [0.0 0.0 1.0]] (mapv #(svgt-rgb (first %)) runs)))
      (let [[b0 b1] (xs (nth runs 1))] (is (< (double b0) (double b1)) "B drawn from x = 2 to x = 5")))))

(defn- svgt-random-doc [^java.util.Random rnd]
  (apply svgt-doc
         (for [_ (range (inc (.nextInt rnd 400)))]
           (let [x (* 1000.0 (.nextDouble rnd)) y (* 1000.0 (.nextDouble rnd))]
             (case (.nextInt rnd 4)
               0 (str "<circle cx='" x "' cy='" y "' r='" (+ 0.5 (* 30.0 (.nextDouble rnd))) "' stroke='#f80' fill='none'/>")
               1 (str "<rect x='" x "' y='" y "' width='" (* 80 (.nextDouble rnd)) "' height='" (* 80 (.nextDouble rnd)) "' rx='3'/>")
               2 (str "<path stroke='lime' d='M" x " " y " q40 -60 80 0 t80 0 a20 30 15 1 1 -40 40'/>")
               (str "<polyline stroke='#00f' points='" x "," y " " (+ x 30) "," (- y 10) " " (- x 5) "," (+ y 50) "'/>"))))))

(deftest budget-property-test
  (let [seeds (if-let [n (System/getenv "SVG_FUZZ_SEEDS")]
                (range 1 (inc (Long/parseLong n)))
                [(if-let [s (System/getenv "SVG_FUZZ_SEED")] (Long/parseLong s) 20261215)])]
    (doseq [seed seeds]
      (let [rnd (java.util.Random. (long seed))]
        (dotimes [i 4]
          (let [data (svgt-random-doc rnd)
                {:keys [frame notes]} (svgt-frame-of data)]
            (is (svgt-well-made? frame) (str "SVG_FUZZ_SEED=" seed " doc " i))
            (is (every? #(pos? (long (:count %))) notes) (str "SVG_FUZZ_SEED=" seed " doc " i))))))))

(deftest many-small-shapes-are-left-out-test
  (let [rnd (java.util.Random. 3)
        data (apply svgt-doc (for [_ (range 3000)]
                               (str "<circle cx='" (* 1000.0 (.nextDouble rnd)) "' cy='" (* 1000.0 (.nextDouble rnd))
                                    "' r='1' stroke='#fff' fill='none'/>")))
        {:keys [frame notes]} (svgt-frame-of data)
        left-out (some #(when (= :left-out (:note %)) (:count %)) notes)]
    (is (svgt-well-made? frame))
    (is (< 2000 (long left-out) 3000) "most circles are left out")
    (is (str/includes? (svg/notes-text "club.svg" notes) (str left-out " small shapes were left out to stay under 1,000 points.")))))
