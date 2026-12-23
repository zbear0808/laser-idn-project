(ns laser-show.output.driver
  "The output driver registry: a runtime atom
   {driver-id driver}, a driver a map of data and fns that sends frames to
   one kind of device. The built-ins register at the end of this namespace,
   add-ons at startup. descriptors is the fn-free copy app state holds; the
   field coercion and summaries are pure, over descriptors."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.output.fields :as fields]
            [laser-show.output.lsps :as lsps]
            [laser-show.output.scan-rate :as scan-rate]
            [laser-show.routing.rig :as rig]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private transports
  #{:network :usb :other})

(def ^:private field-types
  #{:host :string :int :choice :boolean})

(def ^:private required-keys
  [:id :name :transport :fields :open :send-frame! :close!])

(def ^:private required-fns
  [:open :send-frame! :close!])

(def ^:private optional-fns
  [:ready? :on-error :discover :describe :status :buffer-state :session-info])

(defonce ^:private !drivers
  (atom {}))

(defn- field-problems
  [i spec]
  (if-not (map? spec)
    [(str "field " i " is not a map")]
    (let [{:keys [key label type options min max]} spec
          what (if (keyword? key) (str "field " key) (str "field " i))]
      (cond-> []
        (not (keyword? key)) (conj (str what ": :key must be a keyword"))
        (not (string? label)) (conj (str what ": :label must be a string"))
        (not (contains? field-types type)) (conj (str what ": :type must be one of :host :string :int :choice :boolean"))
        (and (= :choice type) (not (and (sequential? options) (seq options))))
        (conj (str what ": a :choice needs :options"))
        (and (= :int type) (contains? spec :min) (nil? (cue-timing/finite min)))
        (conj (str what ": :min must be a number"))
        (and (= :int type) (contains? spec :max) (nil? (cue-timing/finite max)))
        (conj (str what ": :max must be a number"))))))

(defn- fields-problems [fields]
  (if-not (vector? fields)
    [":fields must be a vector of field specs"]
    (let [ks (keep #(when (map? %) (:key %)) fields)]
      (into (into [] (comp (map-indexed field-problems) cat) fields)
            (for [[k n] (frequencies ks) :when (< 1 (long n))]
              (str "field " k " appears " n " times"))))))

(defn validate
  "What's wrong with driver against the driver contract: a vector
   of problem strings, empty when it is valid."
  [driver]
  (if-not (map? driver)
    ["a driver must be a map"]
    (let [missing (u/removev #(contains? driver %) required-keys)
          has? #(contains? driver %)]
      (cond-> (mapv #(str "missing " %) missing)
        (and (has? :id) (not (keyword? (:id driver))))
        (conj ":id must be a keyword")

        (and (has? :name) (not (string? (:name driver))))
        (conj ":name must be a string")

        (and (has? :short-name) (not (and (string? (:short-name driver))
                                           (not (str/blank? (:short-name driver))))))
        (conj ":short-name must be a non-blank string")

        (and (has? :transport) (not (contains? transports (:transport driver))))
        (conj ":transport must be one of :network :usb :other")

        (has? :fields)
        (into (fields-problems (:fields driver)))

        (and (has? :ready?) (has? :buffer-state))
        (conj ":ready? and :buffer-state exclude each other")

        true
        (into (for [k (concat required-fns optional-fns)
                    :when (and (has? k) (not (fn? (get driver k))))]
                (str k " must be a function")))))))

(defn validate-addon-driver
  "validate, and an add-on's driver id must be qualified (OD-9), so it can't
   take a built-in's or another add-on's."
  [driver]
  (cond-> (validate driver)
    (and (map? driver) (keyword? (:id driver)) (not (qualified-keyword? (:id driver))))
    (conj "add-on driver ids must be qualified keywords")))

(defn- valid!
  [driver]
  (when-let [problems (seq (validate driver))]
    (throw (ex-info (str "Invalid output driver " (pr-str (:id driver)))
                    {:driver (:id driver) :problems problems})))
  driver)

(defn register!
  "Add driver to the registry. Throws an ex-info with :problems when it is
   invalid or its id is taken. Returns driver."
  [driver]
  (valid! driver)
  (let [id (:id driver)
        [old _] (swap-vals! !drivers #(if (contains? % id) % (assoc % id driver)))]
    (when (contains? old id)
      (let [problem (str "Driver id " id " is already taken")]
        (throw (ex-info problem {:driver id :problems [problem]}))))
    driver))

(defn unregister!
  "Take the driver with id out of the registry (for tests)."
  [id]
  (swap! !drivers dissoc id)
  nil)

(defn lookup
  "The registered driver with id, or nil."
  [id]
  (get @!drivers id))

(defn registered
  "Every registered driver map."
  []
  (vec (vals @!drivers)))

(defn- descriptor [driver]
  (cond-> {:id (:id driver)
           :name (:name driver)
           :transport (:transport driver)
           :fields (:fields driver)
           :capabilities (:capabilities driver)
           :discover? (fn? (:discover driver))
           :buffered? (fn? (:buffer-state driver))
           :addon (::addon driver)}
    (:short-name driver) (assoc :short-name (:short-name driver))))

(defn descriptors
  "{id {:id :name :short-name :transport :fields :capabilities :discover?
   :buffered? :addon}} of every registered driver, without fns, for app state. :addon
   is the add-on that brought it, nil for a built-in."
  []
  (update-vals @!drivers descriptor))

(defn field-defaults
  "{key default} of the field specs that have a :default."
  [fields]
  (into {} (keep (fn [{:keys [key] :as spec}]
                   (when (contains? spec :default) [key (:default spec)])))
        fields))

(defn stored-config
  "projector's :driver-config when it is a map, else {} (a hand-edited rig
   file can give anything), so its card and settings still show and an edit
   writes a fresh map."
  [projector]
  (let [config (:driver-config projector)]
    (if (map? config) config {})))

(defn- idn-bit-depth
  [what depth]
  (if (contains? #{8 16} depth)
    depth
    (throw (ex-info (str "IDN " what " bit depth must be 8 or 16, not " (pr-str depth)) {:driver :idn}))))

(defn- idn-config
  [projector]
  (let [service-id (rig/output-number (:service-id projector))]
    {:host (:host projector)
     :port (or (:port projector) stream/IDN_PORT)
     :service-id service-id
     :channel-id service-id
     :output-config (let [cfg (:output-config projector)
                          depth (fn [k] (or (get cfg k) (get output-config/standard-config k)))]
                      (output-config/make-config (idn-bit-depth "colour" (depth :color-bit-depth))
                                                 (idn-bit-depth "XY" (depth :xy-bit-depth))))}))

(defn projector-config
  "[driver-id config] for projector: IDN's from its own keys, any other's
   its :driver-config over its field defaults. Throws an ex-info with :driver
   when it can't be built (driver not installed, settings not a map, bad depth)."
  [projector]
  (let [id (rig/driver-id projector)
        driver (when-not (= :idn id) (lookup id))
        driver-config (:driver-config projector)]
    (cond
      (= :idn id)
      [:idn (idn-config projector)]

      (nil? driver)
      (throw (ex-info (str "Output driver " id " is not installed") {:driver id}))

      (not (or (nil? driver-config) (map? driver-config)))
      (throw (ex-info (str "Output driver " id "'s settings must be a map, not " (pr-str driver-config)) {:driver id}))

      :else
      [id (merge (field-defaults (:fields driver)) driver-config)])))

(defn frame-limit
  "The most points a frame sent through driver with config may have (C-12),
   or nil for none: IDN's is what fits one message with its configuration;
   another's its :max-points-per-frame when positive, at least 2."
  [driver config]
  (if (= :idn (:id driver))
    (stream/max-points-per-message (:output-config config) true)
    (when-let [n (cue-timing/finite (get-in driver [:capabilities :max-points-per-frame]))]
      (when (pos? (double n))
        (max 2 (long (Math/min (Math/floor (double n)) (double Integer/MAX_VALUE))))))))

(defn- blank-input? [input]
  (or (nil? input) (and (string? input) (str/blank? input))))

(defn- range-text [min max]
  (cond
    (and min max) (str " must be " min "–" max)
    min (str " must be at least " min)
    :else (str " must be at most " max)))

(defn- coerce-int [{:keys [label min max] :as spec} input]
  (let [n (cond
            (integer? input) (long input)
            (string? input) (when (re-matches #"[+-]?\d{1,18}" (str/trim input))
                              (parse-long (str/trim input)))
            :else nil)]
    (cond
      (nil? n) {:error (str label " must be a whole number")}
      (nil? (fields/whole-in-range spec n))
      {:error (str label (range-text min max))}
      :else {:ok n})))

(defn- coerce-choice [{:keys [options]} input]
  (if-let [[v] (some (fn [[v :as option]] (when (or (= v input) (and (string? input) (= (str v) input))) option))
                     options)]
    {:ok v}
    {:error (str "Not one of " (str/join ", " (map second options)))}))

(defn- coerce-boolean [{:keys [label]} input]
  (cond
    (boolean? input) {:ok input}
    (= "true" input) {:ok true}
    (= "false" input) {:ok false}
    :else {:error (str label " must be on or off")}))

(defn coerce-field
  "What input (typed text or a value) is for the field spec: {:ok v} or
   {:error text}. Blank is an error for a :required? field, else {:ok nil};
   :host and :string trim, :int is whole in :min–:max, :choice in :options."
  [{:keys [type label required?] :as spec} input]
  (if (and (blank-input? input) (not (boolean? input)))
    (if required? {:error (str label " is required")} {:ok nil})
    (case type
      (:host :string) (if (string? input) {:ok (str/trim input)} {:error (str label " must be text")})
      :int (coerce-int spec input)
      :choice (coerce-choice spec input)
      :boolean (coerce-boolean spec input)
      {:error (str label " has an unknown type")})))

(defn coerce-config
  "What inputs {key text-or-value} give for fields: {:config {key v}
   :errors {key text}}. A missing or blank input takes its :default, an
   error if :required? without one; keys no field has are left out."
  [fields inputs]
  (reduce (fn [acc {:keys [key] :as spec}]
            (let [input (get inputs key)
                  result (if (and (blank-input? input) (contains? spec :default))
                           {:ok (:default spec)}
                           (coerce-field spec input))]
              (cond
                (contains? result :error) (assoc-in acc [:errors key] (:error result))
                (some? (:ok result)) (assoc-in acc [:config key] (:ok result))
                :else acc)))
          {:config {} :errors {}}
          fields))

(defn addon-title
  "An add-on's title, \"Acme DAC 1.2\": its :name, else its :id, else
   fallback (the jar's file name, or nil for none), then its :version."
  [{:keys [id name version]} fallback]
  (str/join " " (remove str/blank? [(some #(when-not (str/blank? %) %) [name (some-> id str) fallback]) version])))

(defn display-name
  "What a driver is called where space is short: its :short-name, else its
   :name, else its id without the colon (\"IDN\", \"FB3\", \"acme/nova\")."
  [descriptor id]
  (or (:short-name descriptor) (:name descriptor) (subs (str id) 1)))

(defn default-projector-name
  "The name an unnamed projector of driver id gets when added: its display
   name and the first number from 1 no projector in projectors is named
   (\"LSPS 1\", \"LSPS 2\" …)."
  [projectors descriptor id]
  (let [base (display-name descriptor id)
        taken (into #{} (keep :name) (vals projectors))]
    (first (remove taken (map #(str base " " %) (iterate inc 1))))))

(defn- summary-values
  [fields config]
  (let [shown (filterv #(and (:summary? %) (some? (get config (:key %)))) fields)]
    (loop [[f & more] shown
           out []]
      (if-not f
        out
        (let [v (str (get config (:key f)))
              nxt (first more)]
          (if (and (= :host (:type f)) nxt (= :port (:key nxt)))
            (recur (rest more) (conj out (str v ":" (get config :port))))
            (recur more (conj out v))))))))

(defn summary-parts
  "[name details] of summary, the card's two lines: IDN [address nil];
   another driver [display name, its :summary? fields or nil]; one not
   installed [\"acme/nova\" \"not installed\"]."
  [projector descriptors]
  (let [id (rig/driver-id projector)]
    (if (= :idn id)
      (let [{:keys [host service-id]} projector
            n (rig/output-number service-id)]
        [(if (pos? (compare n 0)) (str host " #" n) (str host)) nil])
      (if-let [d (get descriptors id)]
        (let [values (summary-values (:fields d) (merge (field-defaults (:fields d)) (stored-config projector)))]
          [(display-name d id) (when (seq values) (str/join " · " values))])
        [(display-name nil id) "not installed"]))))

(defn summary
  "One line for projector on a card: IDN's address (\"10.0.0.7 #1\"),
   another driver's name and :summary? fields (\"LSPS · 127.0.0.1:7266\"),
   or \"acme/nova · not installed\"."
  [projector descriptors]
  (str/join " · " (remove nil? (summary-parts projector descriptors))))

(defn default-scan-rate
  "The scan rate a new projector of the driver starts with: its
   :capabilities :scan-rate :default, else stream/DEFAULT_SCAN_RATE, kept in
   its range."
  [descriptor]
  (scan-rate/clamp-to-range descriptor (or (get-in descriptor [:capabilities :scan-rate :default])
                                  stream/DEFAULT_SCAN_RATE)))

(def ^:const MAX_STATUS_STRING
  "The longest string a driver's :status keeps; longer ones are cut."
  200)

(def ^:const MAX_STATUS_ENTRIES
  "The most entries a vector or map in a driver's :status :info keeps."
  64)

(def ^:const MAX_STATUS_DEPTH
  "How deep collections nest in :info (the :info map itself is level 1);
   a deeper one is dropped."
  4)

(def ^:private status-levels #{:ok :warning :error})

(defn cut-status-string
  "s cut to MAX_STATUS_STRING characters."
  [^String s]
  (if (> (count s) MAX_STATUS_STRING) (subs s 0 MAX_STATUS_STRING) s))

(declare plain-edn)

(defn- plain-entries
  [xform xs]
  (into [] (comp xform (remove #{::drop}) (take MAX_STATUS_ENTRIES)) xs))

(defn- plain-edn
  [x depth]
  (cond
    (or (nil? x) (boolean? x) (keyword? x)) x
    (string? x) (cut-status-string x)
    (integer? x) x
    (number? x) (or (cue-timing/finite x) ::drop)
    (> (long depth) MAX_STATUS_DEPTH) ::drop
    (vector? x) (plain-entries (map #(plain-edn % (inc (long depth)))) x)
    (map? x) (into {} (plain-entries (keep (fn [[k v]]
                                             (when (or (keyword? k) (string? k))
                                               (let [v (plain-edn v (inc (long depth)))]
                                                 (if (= ::drop v) ::drop [(if (string? k) (cut-status-string k) k) v])))))
                                     x))
    :else ::drop))

(defn sanitize-status
  "A driver's :status result as plain data, {:level :ok|:warning|:error
   :message :info} with only the valid keys (:message cut to
   MAX_STATUS_STRING, :info plain EDN), or nil when nothing valid is left."
  [status]
  (when (map? status)
    (let [{:keys [level message info]} status
          info (when (map? info) (plain-edn info 1))
          result (cond-> {}
                   (status-levels level) (assoc :level level)
                   (and (string? message) (not (str/blank? message))) (assoc :message (cut-status-string message))
                   (and (map? info) (seq info)) (assoc :info info))]
      (not-empty result))))

(defn- whole
  [x lowest]
  (when-let [n (cue-timing/finite x)]
    (let [n (long (Math/floor (Math/min (double n) (double Long/MAX_VALUE))))]
      (when (<= (long lowest) n) n))))

(defn sanitize-buffer-state
  "A driver's :buffer-state result as {:queued-points :capacity-points :scan-rate
   :measured?}, counts whole: nil (unknown) unless :queued-points ≥ 0 and :capacity-points > 0
   are finite; a bad :scan-rate or :measured? is left out."
  [x]
  (when (map? x)
    (let [queued (whole (:queued-points x) 0)
          capacity (whole (:capacity-points x) 1)
          rate (whole (:scan-rate x) 1)
          measured (:measured? x)]
      (when (and queued capacity)
        (cond-> {:queued-points queued :capacity-points capacity}
          rate (assoc :scan-rate rate)
          (boolean? measured) (assoc :measured? measured))))))

(defn sanitize-session-info
  "A driver's :session-info result as {:scan-rate :max-points-per-frame
   :points-multiple}, each whole and positive, the others left out; nil when
   none is."
  [x]
  (when (map? x)
    (not-empty (into {} (keep (fn [k] (when-let [n (whole (get x k) 1)] [k n])))
                     [:scan-rate :max-points-per-frame :points-multiple]))))

(defn with-loader
  "(f) with driver's own classloader (::loader, an add-on's) as the thread's
   context classloader, so Clojure finds the add-on's namespaces; the old
   one is put back afterwards. Without a loader, just (f)."
  [driver f]
  (if-let [^ClassLoader loader (::loader driver)]
    (let [thread (Thread/currentThread)
          old (.getContextClassLoader thread)]
      (.setContextClassLoader thread loader)
      (try
        (f)
        (finally
          (.setContextClassLoader thread old))))
    (f)))

(doseq [built-in [idn-driver/driver lsps/driver]]
  (swap! !drivers assoc (:id built-in) (valid! built-in)))
