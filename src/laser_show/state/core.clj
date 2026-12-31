(ns laser-show.state.core
  "App state: one cljfx context atom, the domain registry, and the write
   primitives only the event pipeline calls while an app runs (guard-writes!).
   Each init-state! starts an epoch, so an old app's event can't write the new
   app's context. Reads: get-raw-state with extractors, or laser-show.subs in
   a view."
  (:require [cljfx.api :as fx]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.tools.logging :as log]
            [laser-show.state.subscription-cache :as subscription-cache])
  (:import [java.time LocalDateTime]
           [java.time.format DateTimeFormatter]))

(defonce ^{:private true}
  *context
  (atom nil))

(defonce ^{:private true}
  !epochs
  (atom 0))

(defonce ^{:private true}
  *domain-registry
  (atom {}))

(def cache-factory
  "The context's subscription cache: two generations of 4096 entries
   (state.subscription-cache), sized over the busiest screen's working set."
  subscription-cache/factory)

(defn get-context-atom
  "Get the raw context atom (for fx/create-renderer and fx/mount-renderer)."
  []
  *context)

(defn root-context->snapshot
  "The app map a root context (the atom's value, a swap's or a watch's old
   or new) holds, the map itself; nil for nil. The one place that knows how
   cljfx 1.10.6 keeps it: anything else non-nil throws."
  [root-context]
  (when (some? root-context)
    (let [m (when (map? root-context) (:cljfx.context/m root-context))]
      (if (map? m)
        m
        (throw (ex-info (str "laser-show.state.core/root-context->snapshot: not a root context holding"
                             " an app map, as cljfx 1.10.6 (the deps.edn pin) keeps it. A cljfx"
                             " upgrade that keeps it otherwise needs this adapter changed.")
                        {:given (type root-context)}))))))

(defn get-raw-state
  "The current app map, the atom read once: no subscription or cache, so
   for code that decides when to sample (a co-effect, the show clock, a
   callback, the REPL), never a view. nil before init-state!."
  []
  (root-context->snapshot @*context))

(defonce ^{:private true}
  !write-guard
  (atom nil))

(defn guard-writes!
  "Installs the write guard {:allowed? :strict?}, or removes it with nil.
   A refused write throws ex-info with :thread when :strict?, else is logged at
   ERROR and done. The app installs {:allowed? events/on-event-thread?}."
  [guard]
  (reset! !write-guard guard))

(def ^:private refused-message
  "App state written outside the event pipeline: dispatch an event (tests and the REPL: events/write-state!)")

(defn- check-write! []
  (when-let [{:keys [allowed? strict?]} @!write-guard]
    (when-not (allowed?)
      (let [e (ex-info refused-message {:thread (.getName (Thread/currentThread))})]
        (if strict?
          (throw e)
          (log/error e refused-message))))))

(defn- successor
  [ctx f]
  (if ctx
    (assoc (fx/swap-context ctx f) ::epoch (::epoch ctx))
    (throw (ex-info "State not initialized. Call init-state! first." {}))))

(defn swap-state!
  "state set to (apply f state args), keeping the context's cache, e.g.
   (swap-state! assoc-in [:timing :bpm] 140.0)."
  [f & args]
  (check-write!)
  (swap! *context successor #(apply f % args)))

(defn reset-state-vals!
  "Replaces the state with new-state, keeping the context: [old-state
   new-state], old-state from the swap itself, never a second read."
  [new-state]
  (check-write!)
  (let [[old-ctx _] (swap-vals! *context successor (constantly new-state))]
    [(root-context->snapshot old-ctx) new-state]))

(defn epoch
  "Which init-state! made the context: a number each one increases, kept by
   every write after it. nil before the first."
  []
  (::epoch @*context))

(defn swap-state-in-epoch!
  "swap-state! only while the context is init-state!'s of epoch:
   [old-state new-state], or nil, writing nothing, after another init-state!.
   Check and write are one atomic step."
  [epoch f & args]
  (check-write!)
  (loop []
    (let [ctx @*context]
      (when (= epoch (::epoch ctx))
        (let [next-ctx (successor ctx #(apply f % args))]
          (if (compare-and-set! *context ctx next-ctx)
            [(root-context->snapshot ctx) (root-context->snapshot next-ctx)]
            (recur)))))))

(defn init-state!
  "Initializes the atom with a context of initial-state on cache-factory,
   in a new epoch (swap-state-in-epoch!). Once at start-up, before mounting."
  [initial-state]
  (check-write!)
  (reset! *context (assoc (fx/create-context initial-state cache-factory) ::epoch (swap! !epochs inc)))
  (log/info "State initialized with" (count initial-state) "top-level keys"))

(defn- on-open?
  [on-open]
  (or (contains? #{:reset :keep :document} on-open)
      (and (vector? on-open) (every? keyword? on-open))))

(defn- checked-on-open
  [domain-key field on-open valid?]
  (when-not (valid? on-open)
    (throw (ex-info (str "State " (if field (str "field " field " of ") "domain ") domain-key
                         " must say what New and Open do to it (:on-open), not " (pr-str on-open))
                    {:domain domain-key :field field :on-open on-open})))
  on-open)

(defn register-domain!
  "Registers a state domain: field-specs is {field {:default v :doc \"…\"}}, and :on-open
   what New and Open do to it: :reset (its default), :keep, :document (state.domains/document-paths
   says) or :by-field. A field's own :on-open wins, a vector there naming the keys of its map that
   stay. Throws when one is missing or unknown."
  [domain-key _docstring {:keys [on-open]} field-specs]
  (checked-on-open domain-key nil on-open #{:reset :keep :document :by-field})
  (let [fields (into {}
                     (map (fn [[field spec]]
                            [field (assoc spec :on-open (checked-on-open domain-key field (get spec :on-open on-open) on-open?))]))
                     field-specs)]
    (swap! *domain-registry assoc domain-key {:on-open on-open :fields fields})))

(defn domain-specs
  "Every registered domain: {domain {:on-open :fields {field {:default :on-open :doc}}}},
   each field's :on-open its own or its domain's."
  []
  @*domain-registry)

(defn build-initial-state-from-domains
  "{domain {field default}} of every registered domain."
  []
  (update-vals (domain-specs) #(update-vals (:fields %) :default)))

(def ^:private timestamp-formatter
  (DateTimeFormatter/ofPattern "yyyy-MM-dd'T'HHmmss"))

(defn save-state-debug!
  "Writes the current state, pretty-printed, to
   state-debug-<timestamp>.edn in dir (made when missing): its absolute path;
   throws when it can't."
  [dir]
  (let [state (get-raw-state)
        timestamp (.format (LocalDateTime/now) timestamp-formatter)
        file (io/file dir (str "state-debug-" timestamp ".edn"))]
    (.mkdirs (io/file dir))
    (with-open [w (io/writer file)]
      (pprint/pprint state w))
    (let [path (.getAbsolutePath file)]
      (log/info "State debug saved to:" path)
      path)))
