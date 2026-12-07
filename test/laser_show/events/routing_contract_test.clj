(ns laser-show.events.routing-contract-test
  "Every event type src/ sends is one a handler takes (improvement review
   2026-12-03, 02 Q3 and 06 Q5): each {:event/type …} literal names a domain
   handlers/handle-event routes, and is a branch of that domain. src/ is
   read with tools.reader, so nothing in it is loaded or run but the
   handler namespaces, whose routing is read from their source."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.tools.reader :as reader]
            [clojure.tools.reader.reader-types :as reader-types]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.timeline :as timeline]))

(def ^:private a-known-exceptions
  "Event types src/ sends that no handler takes, each waiting on what
   decides it. :preset/apply is a saved trigger's :apply-preset action
   (events/handlers/triggers.clj:185-186): dropped with a notice, or quiet,
   is the owner's decision 17 (plans/2026-12-03-improvement-review/00-overview.md
   § 6; 02 #7)."
  #{:preset/apply})

(defn- a-read-forms
  "Every top-level form of source, read with tools.reader: ::alias/k with
   the alias as its namespace and ::k in this one, as no event type is
   written with either, and no #= read."
  [source]
  (let [eof (Object.)]
    (binding [*ns* (the-ns 'laser-show.events.routing-contract-test)
              reader/*alias-map* (fn [alias] alias)
              reader/*read-eval* false]
      (with-open [r (java.io.PushbackReader. (io/reader source))]
        (let [rdr (reader-types/indexing-push-back-reader r 1 (str source))]
          (loop [forms []]
            (let [form (reader/read {:eof eof} rdr)]
              (if (identical? eof form) forms (recur (conj forms form))))))))))

(def ^:private a-resource-forms
  "a-read-forms of a classpath file, such as a var's :file, read once."
  (memoize (fn [file] (a-read-forms (io/resource file)))))

(defn- a-branch-types
  "The event types v, an :event/type value, can be: a keyword, or each
   branch of an if, if-not or cond of them (a press's or a release's). A
   type worked out otherwise ((:event/type intent), a local) is none."
  [v]
  (cond
    (keyword? v) [v]
    (and (seq? v) (contains? #{'if 'if-not} (first v))) (mapcat a-branch-types (drop 2 v))
    (and (seq? v) (= 'cond (first v))) (mapcat a-branch-types (take-nth 2 (drop 2 v)))
    :else []))

(defn- a-literals-in
  "[type line] of each event type form sends: an {:event/type …} map, or an
   (assoc m … :event/type …)."
  [form]
  (for [x (tree-seq coll? seq form)
        t (cond
            (and (map? x) (contains? x :event/type)) (a-branch-types (:event/type x))
            (and (seq? x) (= 'assoc (first x))) (mapcat (fn [[k v]] (when (= :event/type k) (a-branch-types v)))
                                                        (partition 2 (drop 2 x)))
            :else [])]
    [t (:line (meta x))]))

(defn- a-event-type-literals
  "[type file line] of each event type src/ sends, but in (comment …)."
  []
  (for [^java.io.File file (sort-by str (file-seq (io/file "src")))
        :when (and (.isFile file) (str/ends-with? (.getName file) ".clj"))
        form (a-read-forms file)
        :when (not (and (seq? form) (= 'comment (first form))))
        [t line] (a-literals-in form)]
    [t (str file) line]))

(defn- a-defining-form
  "The def or defn form of var v, read from its source file."
  [v]
  (let [{:keys [file name]} (meta v)]
    (some #(when (and (seq? %) (contains? #{'def 'defn 'defn-} (first %)) (= name (second %))) %)
          (a-resource-forms file))))

(defn- a-routes
  "{domain var}: the domains handlers/handle-event's case routes, each to
   its handler fn."
  []
  (let [routing (some #(when (and (seq? %) (= 'case (first %))) %)
                      (tree-seq coll? seq (a-defining-form #'handlers/handle-event)))]
    (into {} (for [[domain [handler]] (partition 2 (drop 2 routing))
                   :when (string? domain)]
               [domain (ns-resolve 'laser-show.events.handlers handler)]))))

(defn- a-type-case?
  "Is form a case on an event's type: (case type …), (case (:event/type …) …)?"
  [form]
  (and (seq? form) (= 'case (first form))
       (let [on (second form)]
         (or (= 'type on) (and (seq? on) (= :event/type (first on)))))))

(defn- a-case-types [case-form]
  (filter qualified-keyword? (mapcat (fn [[k _]] (if (seq? k) k [k])) (partition 2 (drop 2 case-form)))))

(defn- a-callees
  "The fns of v's own namespace that form, v's definition, calls; the fn a
   (def v other) names."
  [v form]
  (let [ns (.ns ^clojure.lang.Var v)]
    (if (and (= 'def (first form)) (symbol? (last form)))
      [(ns-resolve ns (last form))]
      (for [x (tree-seq coll? seq form)
            :when (symbol? x)
            :let [w (try (ns-resolve ns x) (catch Exception _ nil))]
            :when (and (var? w) (= ns (.ns ^clojure.lang.Var w)) (fn? @w))]
        w))))

(def ^:private a-branches
  "The event types handler, a domain's fn, takes: the keys of each case on
   the event's type in its source, and in the fns of its own namespace it
   calls (keyframe's, list's and modulator's handle hand the event to one;
   chain's is (def handle core/handle)). The timeline's also takes the keys
   of show-handlers (events/handlers/timeline.clj:670-711)."
  (memoize
   (fn [handler]
     (loop [todo [handler] seen #{} types #{}]
       (if-let [v (first todo)]
         (if (contains? seen v)
           (recur (rest todo) seen types)
           (let [form (a-defining-form v)]
             (recur (concat (rest todo) (a-callees v form))
                    (conj seen v)
                    (into types (mapcat a-case-types (filter a-type-case? (tree-seq coll? seq form)))))))
         (cond-> types
           (= #'timeline/handle handler) (into (keys @#'timeline/show-handlers))))))))

(defn- a-failures
  "literals whose type fails? (fn [type]), but the known exceptions, and
   the known exceptions none of which fails any more."
  [literals fails?]
  (let [failing (filter (comp fails? first) literals)]
    {:failing (vec (remove (comp a-known-exceptions first) failing))
     :stale (vec (remove (set (map first failing)) a-known-exceptions))}))

(deftest every-event-type-literal-names-a-routed-domain-test
  (let [routes (a-routes)
        literals (a-event-type-literals)
        {:keys [failing stale]} (a-failures literals #(not (contains? routes (namespace %))))]
    (is (< 30 (count routes)) "handle-event's routes were read")
    (is (every? var? (vals routes)) "each to a fn")
    (is (< 300 (count (distinct (map first literals)))) "and src/'s event types")
    (is (empty? failing) (str "sent, but handle-event routes no such domain: " (pr-str failing)))
    (is (empty? stale) (str "known exceptions that now route, or aren't sent: drop them from a-known-exceptions " (pr-str stale)))))

(deftest every-event-type-literal-is-a-branch-of-its-domain-test
  (let [routes (a-routes)
        branches #(some-> (routes (namespace %)) a-branches)
        literals (a-event-type-literals)
        {:keys [failing stale]} (a-failures literals #(not (contains? (branches %) %)))]
    (is (every? (comp seq a-branches) (vals routes)) "each domain's branches were read")
    (is (contains? (branches :timeline/apply-op) :timeline/apply-op) "the timeline's show-handlers among them")
    (is (empty? failing) (str "sent, but no branch of their domain: " (pr-str failing)))
    (is (empty? stale) (str "known exceptions that are branches now, or aren't sent: drop them from a-known-exceptions " (pr-str stale)))))
