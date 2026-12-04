;; What each candidate point and frame type does where the app reads points.
;; Run from fcr4's root:
;;   clj -Sdeps "$(cat scratch/deps.edn)" -M:mac-arm:dev:fcj -i scratch/fc_behaviour.clj
(load-file "scratch/fc_types.clj")
(require '[fc.types :as ft]
         '[ham-fisted.api :as hamf]
         '[laser-show.animation.types :as t]
         '[laser-show.animation.frames :as frames]
         '[laser-show.animation.safety :as safety]
         '[laser-show.animation.effects :as effects]
         '[laser-show.animation.effects.shape]
         '[laser-show.idn.frame-rules :as frame-rules]
         '[laser-show.idn.stream :as stream]
         '[laser-show.idn.output-config :as output-config])
(import '[fc.types VP5 PtView P5 FlatFrame]
        '[fcj FlatPoint]
        '[java.util Arrays])

(defrecord R5 [^double x ^double y ^double r ^double g ^double b])

(def lit [0.5 -0.25 1.0 0.0 0.75])
(def lit2 [-0.75 0.9 0.0 0.0 0.0])

(defn makers []
  {:pv (fn [[x y r g b]] [x y r g b])
   :vector-of (fn [[x y r g b]] (vector-of :double x y r g b))
   :vp5 (fn [[x y r g b]] (VP5. x y r g b nil))
   :ptview (fn [p] (PtView. (double-array p) 0))
   :java-flatpoint (fn [[x y r g b]] (FlatPoint/of x y r g b))
   :hamf-dvec (fn [p] (hamf/->random-access (double-array p)))
   :defrecord (fn [[x y r g b]] (->R5 x y r g b))
   :p5-bare (fn [[x y r g b]] (P5. x y r g b))})

(defmacro try-> [& body]
  `(try (let [v# (do ~@body)] v#)
        (catch Throwable e# (symbol (str "THROWS:" (.getSimpleName (class e#)))))))

(defn short-type [x] (if (nil? x) 'nil (symbol (.getSimpleName (class x)))))

(defn point-checks [p]
  (array-map
   :vector? (try-> (vector? p))
   := (try-> [(= p lit) (= lit p)])
   :hash= (try-> (= (hash p) (hash lit)))
   :equals+hashCode (try-> [(.equals ^Object p lit) (.equals ^Object lit p) (= (.hashCode ^Object p) (.hashCode ^Object lit))])
   :nth (try-> (nth p 0))
   :invoke (try-> (p t/X))
   :get (try-> (get p t/X))
   :count (try-> (count p))
   :destructure (try-> (let [[x y r g b] p] (= [x y r g b] lit)))
   :peek (try-> (peek p))
   :subvec (try-> (= (subvec p 2 5) [1.0 0.0 0.75]))
   :into-subvec (try-> (= (into [9.0 9.0] (subvec p 2 5)) [9.0 9.0 1.0 0.0 0.75]))
   :assoc-double (try-> (let [q (assoc p 2 0.0)] [(= q [0.5 -0.25 0.0 0.0 0.75]) (short-type q)]))
   :assoc-long (try-> (let [q (assoc p 2 1)] [(= q [0.5 -0.25 1 0.0 0.75]) (short-type q)]))
   :conj (try-> (let [q (conj p 1.0)] [(count q) (short-type q)]))
   :mapv (try-> (= (mapv double p) lit))
   :reduce (try-> (reduce + p))
   :apply (try-> (apply + p))
   :seq (try-> (= (seq p) (seq lit)))
   :vec (try-> (short-type (vec p)))
   :pr-str (try-> (pr-str p))
   :compare (try-> (compare p lit))
   :in-set (try-> [(contains? #{lit} p) (contains? #{p} lit)])
   :java-hashset (try-> (.contains (java.util.HashSet. [lit]) p))
   :meta (try-> (meta (with-meta p {:a 1})))
   :frame= (try-> [(= [p p] [lit lit]) (= [lit lit] [p p])])
   :t-blanked? (try-> (t/blanked? p))))

(defn app-checks
  "The app's own stages on a frame of two points of this type, against the
   same frame of vectors."
  [mk]
  (let [pv-frame [lit2 lit lit2 lit]
        frame (mapv mk pv-frame)
        zone {:limit [-0.6 -0.6 0.6 0.6] :blocked []}
        zone-blocked {:limit [-0.6 -0.6 0.6 0.6] :blocked [[-0.1 -0.1 0.1 0.1]]}
        chain {:effects [{:id (java.util.UUID. 0 1) :effect-id :scale :enabled? true :params {:x-scale 1.2 :y-scale 0.8}}]}
        buf (stream/create-packet-buffer)
        packet (fn [f] (let [pkt (stream/frame->packet buf (frame-rules/sanitize-frame f) 0 1000 40040 :output-config output-config/standard-config)]
                         (vec (Arrays/copyOfRange ^bytes pkt 0 (alength ^bytes pkt)))))]
    (array-map
     :concatenate (try-> (= (frames/concatenate-frames [frame frame]) (frames/concatenate-frames [pv-frame pv-frame])))
     :safety-clip (try-> (= (safety/apply-safety zone frame) (safety/apply-safety zone pv-frame)))
     :safety-blocked (try-> (= (safety/apply-safety zone-blocked frame) (safety/apply-safety zone-blocked pv-frame)))
     :safety-inside (try-> (identical? frame (safety/apply-safety {:limit [-0.99 -0.99 0.99 0.99] :blocked []} frame)))
     :sanitize (try-> (= (frame-rules/sanitize-frame frame) (frame-rules/sanitize-frame pv-frame)))
     :scale-effect (try-> (let [out (effects/apply-effect-chain frame chain)]
                            [(= out (effects/apply-effect-chain pv-frame chain)) (short-type (first out))]))
     :encode-packet= (try-> (= (packet frame) (packet pv-frame))))))

(println "Clojure" (clojure-version) "Java" (System/getProperty "java.version"))
(println "\n== points ==")
(doseq [[k mk] (makers)]
  (let [p (mk lit)]
    (println (format "%-15s %s" (name k) (short-type p)))
    (doseq [[c v] (concat (point-checks p) (app-checks mk))]
      (println (format "    %-16s %s" (name c) (pr-str v))))))

(println "\n== frames of two points ==")
(defn flat [pts] (double-array (mapcat identity pts)))
(let [pv-frame [lit lit2]
      fs {:pv-of-pv pv-frame
          :flat-deftype (FlatFrame. (flat pv-frame) 2 nil)
          :flat-proxy (ft/proxy-frame (flat pv-frame) 2)
          :flat-java (fcj.FlatFrame. (flat pv-frame) 2)}]
  (doseq [[k f] fs]
    (println (format "%-15s %s" (name k) (short-type f)))
    (doseq [[c v] (array-map
                   :vector? (try-> (vector? f))
                   := (try-> [(= f pv-frame) (= pv-frame f)])
                   :hash= (try-> (= (hash f) (hash pv-frame)))
                   :nth (try-> (= (nth f 1) lit2))
                   :point-type (try-> (short-type (nth f 0)))
                   :peek (try-> (= (peek f) lit2))
                   :subvec (try-> (= (subvec f 0 1) [lit]))
                   :vec (try-> (short-type (vec f)))
                   :into (try-> (short-type (into [] f)))
                   :conj (try-> (short-type (conj f lit)))
                   :transient (try-> (short-type (transient f)))
                   :pr-str (try-> (pr-str f))
                   :concatenate (try-> (= (frames/concatenate-frames [f f]) (frames/concatenate-frames [pv-frame pv-frame])))
                   :safety-clip (try-> (= (safety/apply-safety {:limit [-0.6 -0.6 0.6 0.6]} f) (safety/apply-safety {:limit [-0.6 -0.6 0.6 0.6]} pv-frame)))
                   :sanitize (try-> [(= (frame-rules/sanitize-frame f) (frame-rules/sanitize-frame pv-frame)) (short-type (frame-rules/sanitize-frame f))]))]
      (println (format "    %-16s %s" (name c) (pr-str v))))))

(shutdown-agents)
(System/exit 0)
