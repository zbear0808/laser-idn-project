(ns laser-show.events.routing-contract-test
  "Every {:event/type …} literal src/ sends names a routed domain and one of
   its branches, and every branch is a keyword src/ or dev/ names outside the
   handlers' own tables, but b-known-unsent. src/ is read with tools.reader;
   only the handler namespaces load."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.tools.reader :as reader]
            [clojure.tools.reader.reader-types :as reader-types]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.handlers.timeline :as timeline-handlers]
            [laser-show.events.show-lock :as show-lock]))

(defn- a-read-forms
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
  (memoize (fn [file] (a-read-forms (io/resource file)))))

(defn- a-branch-types
  [v]
  (cond
    (keyword? v) [v]
    (and (seq? v) (contains? #{'if 'if-not} (first v))) (mapcat a-branch-types (drop 2 v))
    (and (seq? v) (= 'cond (first v))) (mapcat a-branch-types (take-nth 2 (drop 2 v)))
    :else []))

(defn- a-literals-in
  [form]
  (for [x (tree-seq coll? seq form)
        t (cond
            (and (map? x) (contains? x :event/type)) (a-branch-types (:event/type x))
            (and (seq? x) (= 'assoc (first x))) (mapcat (fn [[k v]] (when (= :event/type k) (a-branch-types v)))
                                                        (partition 2 (drop 2 x)))
            :else [])]
    [t (:line (meta x))]))

(defn- a-event-type-literals
  []
  (for [^java.io.File file (sort-by str (file-seq (io/file "src")))
        :when (and (.isFile file) (str/ends-with? (.getName file) ".clj"))
        form (a-read-forms file)
        :when (not (and (seq? form) (= 'comment (first form))))
        [t line] (a-literals-in form)]
    [t (str file) line]))

(defn- a-defining-form
  [v]
  (let [{:keys [file name]} (meta v)]
    (some #(when (and (seq? %) (contains? #{'def 'defn 'defn-} (first %)) (= name (second %))) %)
          (a-resource-forms file))))

(defn- a-routes
  []
  (let [routing (some #(when (and (seq? %) (= 'case (first %))) %)
                      (tree-seq coll? seq (a-defining-form #'handlers/handle-event)))]
    (into {} (for [[domain [handler]] (partition 2 (drop 2 routing))
                   :when (string? domain)]
               [domain (ns-resolve 'laser-show.events.handlers handler)]))))

(defn- a-type-case?
  [form]
  (and (seq? form) (= 'case (first form))
       (let [on (second form)]
         (or (= 'type on) (and (seq? on) (= :event/type (first on)))))))

(defn- a-case-types [case-form]
  (filter qualified-keyword? (mapcat (fn [[k _]] (if (seq? k) k [k])) (partition 2 (drop 2 case-form)))))

(defn- a-callees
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
           (= #'timeline-handlers/handle handler) (into (keys @#'timeline-handlers/show-handlers))))))))

(defn- a-failures
  [literals fails?]
  (vec (filter (comp fails? first) literals)))

(deftest every-event-type-literal-names-a-routed-domain-test
  (let [routes (a-routes)
        literals (a-event-type-literals)
        failing (a-failures literals #(not (contains? routes (namespace %))))]
    (is (< 30 (count routes)) "handle-event's routes were read")
    (is (every? var? (vals routes)) "each to a fn")
    (is (< 300 (count (distinct (map first literals)))) "and src/'s event types")
    (is (empty? failing) (str "sent, but handle-event routes no such domain: " (pr-str failing)))))

(deftest every-event-type-literal-is-a-branch-of-its-domain-test
  (let [routes (a-routes)
        branches #(some-> (routes (namespace %)) a-branches)
        literals (a-event-type-literals)
        failing (a-failures literals #(not (contains? (branches %) %)))]
    (is (every? (comp seq a-branches) (vals routes)) "each domain's branches were read")
    (is (contains? (branches :timeline/apply-op) :timeline/apply-op) "the timeline's show-handlers among them")
    (is (empty? failing) (str "sent, but no branch of their domain: " (pr-str failing)))))

(def ^:private b-known-unsent
  #{})

(def ^:private b-label-tables
  {"history.clj" #{'event-descriptions 'history-excluded-events}
   "timeline.clj" #{'show-handlers}})

(defn- b-keywords-sent
  [form]
  (cond
    (a-type-case? form) (concat (b-keywords-sent (second form))
                                (mapcat (fn [[_ body]] (b-keywords-sent body)) (partition 2 (drop 2 form)))
                                (when (odd? (count (drop 2 form))) (b-keywords-sent (last form))))
    (qualified-keyword? form) [form]
    (coll? form) (mapcat b-keywords-sent form)
    :else []))

(defn- b-sent-keywords
  []
  (set (for [dir ["src" "dev"]
             ^java.io.File file (sort-by str (file-seq (io/file dir)))
             :when (and (.isFile file) (str/ends-with? (.getName file) ".clj")
                        (not= "show_lock.clj" (.getName file)))
             form (a-read-forms file)
             :when (not (and (seq? form) (contains? #{'def 'defn 'defn-} (first form))
                             (contains? (b-label-tables (.getName file)) (second form))))
             k (b-keywords-sent form)]
         k)))

(deftest every-branch-is-sent-test
  (let [handled (set (mapcat a-branches (vals (a-routes))))
        sent (b-sent-keywords)
        unsent (remove sent handled)]
    (is (< 300 (count handled)) "the handlers' branches were read")
    (is (empty? (remove b-known-unsent unsent))
        (str "handled, but nothing in src/ or dev/ sends them (outside case tests, the show lock and the history and show-handler tables): "
             (pr-str (sort (remove b-known-unsent unsent)))))
    (is (empty? (filter sent b-known-unsent))
        (str "known unsent types that are sent now: drop them from b-known-unsent " (pr-str (filter sent b-known-unsent))))))

(deftest named-events-are-routed-branches-test
  (let [routes (a-routes)
        branches #(some-> (routes (namespace %)) a-branches)]
    (doseq [[label events] [["event-descriptions" (keys history-handlers/event-descriptions)]
                            ["history-excluded-events" history-handlers/history-excluded-events]
                            ["blocked-events" show-lock/blocked-events]]]
      (let [missing (sort (remove #(contains? (branches %) %) events))]
        (is (seq events) label)
        (is (empty? missing) (str label " names unrouted event(s): " (pr-str missing)))))))
