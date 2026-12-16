(ns laser-show.output.driver-test
  "The output driver registry and its checks (plans/2026-11-19-output-drivers/01@639000ae
   §1, §5.2, §5.4): validation, registering, the pure-data descriptors, the
   config a projector's driver opens with, and the context classloader."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.walk :as cwalk]
            [laser-show.backend.multi-engine :as me]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.output-config :as output-config]
            [laser-show.output.driver :as driver]
            [laser-show.output.scan-rate :as scan-rate])
  (:import [java.net URL URLClassLoader]))

(defn- test-driver
  ([] (test-driver {}))
  ([overrides]
   (merge {:id :test/stream
           :name "Test point stream"
           :transport :network
           :fields [{:key :host :label "Host" :type :host :required? true}
                    {:key :port :label "Port" :type :int :min 1 :max 65535 :default 7266}
                    {:key :max-packet-bytes :label "Packet size" :type :int :min 120 :max 65507 :default 1400}]
           :open (fn [config _ctx] {:config config})
           :send-frame! (fn [_session _frame _ctx] nil)
           :close! (fn [_session] nil)}
          overrides)))

(defn- with-test-driver [f]
  (driver/register! (test-driver))
  (try
    (f)
    (finally
      (driver/unregister! :test/stream))))

(use-fixtures :each with-test-driver)

(deftest validate-reports-missing-keys-test
  (is (= [] (driver/validate (test-driver))) "the test driver is valid")
  (is (= ["missing :id" "missing :name" "missing :transport" "missing :fields"
          "missing :open" "missing :send-frame!" "missing :close!"]
         (driver/validate {}))
      "every required key, in the contract's order")
  (is (= ["missing :send-frame!"] (driver/validate (dissoc (test-driver) :send-frame!))))
  (is (= ["a driver must be a map"] (driver/validate nil)))
  (testing "the values of the keys that are there"
    (is (= [":transport must be one of :network :usb :other"] (driver/validate (test-driver {:transport :serial}))))
    (is (= [":id must be a keyword"] (driver/validate (test-driver {:id "nova"}))))
    (is (= [":name must be a string"] (driver/validate (test-driver {:name nil}))))
    (is (= [":close! must be a function"] (driver/validate (test-driver {:close! :nope}))))
    (is (= [":ready? must be a function" ":discover must be a function"]
           (driver/validate (test-driver {:ready? true :discover []})))
        "the optional functions are checked when present")
    (is (= [] (driver/validate (test-driver {:ready? (fn [_] true) :on-error (fn [_ _]) :discover (fn [_] [])
                                             :describe (fn [_] "h:1") :capabilities {:max-points-per-frame 4096}}))))))

(deftest validate-checks-field-specs-test
  (is (= [] (driver/validate (test-driver {:fields []}))) "no fields is allowed")
  (is (= [] (driver/validate (test-driver {:fields [{:key :mode :label "Mode" :type :choice :options [[:a "A"] [:b "B"]]}
                                                    {:key :fast? :label "Fast" :type :boolean :default false}
                                                    {:key :serial :label "Serial" :type :string :hint "On the box"}]}))))
  (doseq [[fields problems]
          [[{:key :host} [":fields must be a vector of field specs"]]
           [[:host] ["field 0 is not a map"]]
           [[{:label "Host" :type :host}] ["field 0: :key must be a keyword"]]
           [[{:key :host :type :host}] ["field :host: :label must be a string"]]
           [[{:key :host :label "Host" :type :ip}] ["field :host: :type must be one of :host :string :int :choice :boolean"]]
           [[{:key :mode :label "Mode" :type :choice}] ["field :mode: a :choice needs :options"]]
           [[{:key :mode :label "Mode" :type :choice :options []}] ["field :mode: a :choice needs :options"]]
           [[{:key :port :label "Port" :type :int :min "1" :max 65535}] ["field :port: :min must be a number"]]
           [[{:key :port :label "Port" :type :int :max nil}] ["field :port: :max must be a number"]]
           [[{:key :port :label "Port" :type :int :min ##NaN}] ["field :port: :min must be a number"]]
           [[{:key :port :label "Port" :type :int :max ##Inf}] ["field :port: :max must be a number"]]
           [[{:key :port :label "Port" :type :int} {:key :port :label "Port 2" :type :int}] ["field :port appears 2 times"]]]]
    (is (= problems (driver/validate (test-driver {:fields fields}))) (pr-str fields))))

(deftest unqualified-addon-id-is-invalid-test
  (is (= [] (driver/validate (test-driver {:id :nova}))) "a built-in's id is unqualified")
  (is (= ["add-on driver ids must be qualified keywords"] (driver/validate-addon-driver (test-driver {:id :nova}))))
  (is (= [] (driver/validate-addon-driver (test-driver {:id :acme/nova}))))
  (is (= ["missing :close!"] (driver/validate-addon-driver (dissoc (test-driver {:id :acme/nova}) :close!)))
      "and everything validate checks"))

(deftest register-rejects-taken-id-test
  (let [mine (driver/lookup :test/stream)
        error (try (driver/register! (test-driver {:name "Another"})) nil
                   (catch clojure.lang.ExceptionInfo e e))]
    (is (some? error))
    (is (= ["Driver id :test/stream is already taken"] (:problems (ex-data error))))
    (is (identical? mine (driver/lookup :test/stream)) "the first one stays"))
  (testing "an invalid driver is refused with its problems, and nothing is registered"
    (let [error (try (driver/register! (dissoc (test-driver {:id :test/broken}) :open)) nil
                     (catch clojure.lang.ExceptionInfo e e))]
      (is (= ["missing :open"] (:problems (ex-data error))))
      (is (nil? (driver/lookup :test/broken)))))
  (testing "a valid one goes in, is returned, and comes out"
    (let [d (test-driver {:id :test/other})]
      (try
        (is (identical? d (driver/register! d)))
        (is (identical? d (driver/lookup :test/other)))
        (is (some #(identical? d %) (driver/registered)))
        (finally
          (driver/unregister! :test/other)))
      (is (nil? (driver/lookup :test/other))))))

(deftest descriptors-are-pure-data-test
  (let [d (test-driver {:id :acme/nova :name "Acme Nova" :transport :usb
                        :capabilities {:scan-rate {:min 1000 :max 30000 :default 30000}}
                        :discover (fn [_] [])
                        ::driver/addon :acme/nova-bridge
                        ::driver/loader (URLClassLoader. (make-array URL 0))})]
    (driver/register! d)
    (try
      (let [all (driver/descriptors)]
        (is (= {:id :acme/nova :name "Acme Nova" :transport :usb :fields (:fields d)
                :capabilities {:scan-rate {:min 1000 :max 30000 :default 30000}}
                :discover? true :buffered? false :addon :acme/nova-bridge}
               (get all :acme/nova)))
        (is (= {:id :test/stream :name "Test point stream" :transport :network :fields (:fields (test-driver))
                :capabilities nil :discover? false :buffered? false :addon nil}
               (get all :test/stream))
            "a built-in has no add-on, and no :discover")
        (let [impure (atom [])]
          (cwalk/postwalk #(do (when-not (or (nil? %) (keyword? %) (string? %) (number? %) (boolean? %)
                                             (map? %) (vector? %) (map-entry? %) (seq? %) (set? %))
                                 (swap! impure conj %))
                               %)
                          all)
          (is (= [] @impure) "no functions, no classloader: only data")))
      (finally
        (driver/unregister! :acme/nova)))))

(deftest idn-bit-depth-default-test
  (doseq [[output-config colour xy] [[nil 8 16] [{} 8 16] [{:color-bit-depth 16} 16 16] [{:xy-bit-depth 8} 8 8]]]
    (is (= (output-config/make-config colour xy)
           (:output-config (second (driver/projector-config (cond-> {:host "10.0.0.5"}
                                                              output-config (assoc :output-config output-config))))))
        (str (pr-str output-config) ": " colour "-bit colour, " xy "-bit XY, as a new projector has (D2)"))))

(deftest frame-limit-test
  (testing "F-5 (C-12): a driver's :max-points-per-frame, read as a count of at least 2"
    (doseq [[limit expected] [[4096 4096] [65535 65535] [4096.7 4096] [1 2] [nil nil] [0 nil] [-3 nil]
                              [##NaN nil] [##Inf nil] ["4096" nil] [1e30 Integer/MAX_VALUE]]]
      (is (= expected (driver/frame-limit (test-driver {:capabilities {:max-points-per-frame limit}}) {}))
          (pr-str limit)))
    (is (nil? (driver/frame-limit (test-driver) {})) "no :capabilities, no limit"))
  (testing "IDN's: one message with its configuration (Stream §2.1), at the projector's bit depths"
    (doseq [[colour xy expected] [[16 16 6524] [8 16 8156]]]
      (let [[_ config] (driver/projector-config {:host "10.0.0.5" :output-config {:color-bit-depth colour :xy-bit-depth xy}})]
        (is (= expected (driver/frame-limit idn-driver/driver config)) (str colour "-bit colour, " xy "-bit XY"))))))

(deftest projector-config-test
  (testing "IDN (01 §5.2), even with no :idn driver registered"
    (with-redefs [driver/lookup (constantly nil)]
      (is (= [:idn {:host "10.0.0.5" :port 7255 :service-id 1 :channel-id 1
                    :output-config (output-config/make-config 8 16)}]
             (driver/projector-config {:host "10.0.0.5" :port 7255 :service-id 1
                                       :output-config {:color-bit-depth 8 :xy-bit-depth 16}})))
      (is (= [:idn {:host "10.0.0.5" :port 7255 :service-id 0 :channel-id 0
                    :output-config output-config/standard-config}]
             (driver/projector-config {:host "10.0.0.5"})))
      (is (= :idn (first (driver/projector-config {:driver :idn :host "10.0.0.5"}))) "a :driver :idn is the same")
      (is (= (output-config/make-config 16 16)
             (:output-config (second (driver/projector-config {:host "h" :output-config {:color-bit-depth 16}}))))
          "a missing xy depth is 16, as multi-engine has it")))
  (testing "exactly what multi-engine builds an IDN engine from"
    (doseq [p [{:host "10.0.0.5" :port 7255 :service-id 1 :output-config {:color-bit-depth 8 :xy-bit-depth 16}}
               {:host "10.0.0.5"}
               {:host "10.0.0.9" :port 7000 :service-id 3 :output-config {:xy-bit-depth 8}}]]
      (let [e (me/create-engine-for-projector :test-proj p)]
        (is (= (driver/projector-config p) [(:driver-id e) (:driver-config e)]) (pr-str p)))))
  (testing "another driver: its :driver-config over its field defaults"
    (is (= [:test/stream {:host "h" :port 7266 :max-packet-bytes 1400}]
           (driver/projector-config {:driver :test/stream :driver-config {:host "h" :port 7266}})))
    (is (= [:test/stream {:host "h" :port 9000 :max-packet-bytes 1400}]
           (driver/projector-config {:driver :test/stream :driver-config {:host "h" :port 9000}})))
    (is (= [:test/stream {:port 7266 :max-packet-bytes 1400}]
           (driver/projector-config {:driver :test/stream}))
        "no :driver-config: the defaults only")))

(deftest field-defaults-test
  (is (= {:port 7266 :max-packet-bytes 1400} (driver/field-defaults (:fields (test-driver)))))
  (is (= {:fast? false} (driver/field-defaults [{:key :fast? :label "Fast" :type :boolean :default false}]))
      "a false default is a default")
  (is (= {} (driver/field-defaults []))))

(deftest missing-driver-throws-test
  (let [error (try (driver/projector-config {:driver :acme/nova :driver-config {:serial "NV-00123"}}) nil
                   (catch clojure.lang.ExceptionInfo e e))]
    (is (= "Output driver :acme/nova is not installed" (ex-message error)))
    (is (= {:driver :acme/nova} (ex-data error)))))

(deftest config-that-cant-be-built-says-why-test
  (let [error-of #(try (driver/projector-config %) nil (catch clojure.lang.ExceptionInfo e e))]
    (testing "lane B review fix 7: a :driver-config that isn't a map, refused in words, not merge's ClassCastException"
      (doseq [config ["port=1" [:port 1] 5]]
        (let [error (error-of {:driver :test/stream :driver-config config})]
          (is (= (str "Output driver :test/stream's settings must be a map, not " (pr-str config)) (ex-message error)))
          (is (= {:driver :test/stream} (ex-data error)))))
      (is (= [:test/stream {:port 7266 :max-packet-bytes 1400}]
             (driver/projector-config {:driver :test/stream :driver-config nil}))
          "nil is none: the defaults"))
    (testing "an IDN bit depth that isn't 8 or 16 says which"
      (doseq [[output-config message] [[{:color-bit-depth 12} "IDN colour bit depth must be 8 or 16, not 12"]
                                       [{:xy-bit-depth 10} "IDN XY bit depth must be 8 or 16, not 10"]
                                       [{:color-bit-depth "16"} "IDN colour bit depth must be 8 or 16, not \"16\""]]]
        (let [error (error-of {:host "10.0.0.5" :output-config output-config})]
          (is (= message (ex-message error)) (pr-str output-config))
          (is (= {:driver :idn} (ex-data error))))))))

(deftest with-loader-sets-and-restores-context-classloader-test
  (let [thread (Thread/currentThread)
        before (.getContextClassLoader thread)
        loader (URLClassLoader. (make-array URL 0) before)
        d (test-driver {::driver/loader loader})]
    (is (identical? loader (driver/with-loader d #(.getContextClassLoader (Thread/currentThread))))
        "f runs with the driver's loader")
    (is (identical? before (.getContextClassLoader thread)) "and the old one is back")
    (is (thrown-with-msg? Exception #"boom" (driver/with-loader d #(throw (Exception. "boom")))))
    (is (identical? before (.getContextClassLoader thread)) "even when f throws")
    (is (= 42 (driver/with-loader d (constantly 42))) "f's value comes back")
    (testing "without a loader, f just runs"
      (is (identical? before (driver/with-loader (test-driver) #(.getContextClassLoader (Thread/currentThread))))))))

(deftest sanitize-status-keeps-plain-edn-test
  (testing "what isn't a map, or leaves nothing valid, is nil"
    (doseq [status [nil "fine" [:ok] 42 {} {:level :purple} {:message "  "} {:info {}} {:info "x"}
                    {:info {:f inc :nan ##NaN}}]]
      (is (nil? (driver/sanitize-status status)) (pr-str status))))
  (testing ":level one of three, :message non-blank and cut to MAX_STATUS_STRING"
    (doseq [[status expected] [[{:level :ok :message "Fine"} {:level :ok :message "Fine"}]
                               [{:level :warning :message ""} {:level :warning}]
                               [{:level :error :message 42} {:level :error}]
                               [{:level :purple :message "?"} {:message "?"}]
                               [{:level "error" :message (apply str (repeat 300 "m"))}
                                {:message (apply str (repeat driver/MAX_STATUS_STRING "m"))}]]]
      (is (= expected (driver/sanitize-status status)) (pr-str status))))
  (testing ":info as plain EDN: functions, atoms, NaN, sets, lists, arrays, objects and symbol keys are dropped, strings cut to 200 characters, nesting to 4 levels"
    (is (= {:level :ok
            :info {:scan-rate 30303 :buffer-ms 40.5 :interlock :closed :ok? true :none nil
                   :serial (apply str (repeat 200 "x"))
                   :ratio 0.25
                   :nested {:fifo [1 2 {:free 3}] "usb-path" "1-2"}
                   :deep {:a {:b {}}}
                   (apply str (repeat 200 "k")) 1}}
           (driver/sanitize-status
            {:level :ok
             :info {:scan-rate 30303 :buffer-ms 40.5 :interlock :closed :ok? true :none nil
                    :serial (apply str (repeat 300 "x"))
                    :ratio 1/4
                    :nested {:fifo [1 2 {:free 3}] "usb-path" "1-2"}
                    :callback inc :atom (atom 1) :nan ##NaN :inf ##Inf :set #{1} :list '(1 2)
                    :bytes (byte-array 2) :thread (Thread/currentThread) 'symbol-key 1
                    :deep {:a {:b {:c {:d 1}}}}
                    (apply str (repeat 300 "k")) 1}})))
    (let [info (:info (driver/sanitize-status {:info {:ratio 1/4 :f inc :v [1 {:k "s"}] "key" :x}}))]
      (is (= {:ratio 0.25 :v [1 {:k "s"}] "key" :x} info))
      (is (= info (read-string (pr-str info))) "it round-trips as EDN")))
  (testing "a vector or map keeps its first MAX_STATUS_ENTRIES valid entries"
    (is (= 64 driver/MAX_STATUS_ENTRIES))
    (is (= {:info {:v (vec (range 64))}}
           (driver/sanitize-status {:info {:v (into [##NaN inc] (range 100))}}))
        "what is dropped doesn't count")
    (is (= {:info {:m {}}} (driver/sanitize-status {:info {:m (zipmap (range 100) (range 100))}}))
        "number keys aren't plain keys")
    (is (= 64 (count (get-in (driver/sanitize-status {:info {:n (into {} (map (fn [i] [(keyword (str "k" i)) i])) (range 100))}})
                             [:info :n]))))
    (is (= 64 (count (:info (driver/sanitize-status {:info (into {} (map (fn [i] [(keyword (str "k" i)) i])) (range 100))}))))
        "the :info map itself too")))

(deftest idn-driver-is-valid-test
  (is (= [] (driver/validate idn-driver/driver)))
  (is (= [:host :port :service-id] (mapv :key (:fields idn-driver/driver))))
  (is (= {:port 7255 :service-id 0} (driver/field-defaults (:fields idn-driver/driver)))))

(deftest idn-driver-is-registered-test
  (is (identical? idn-driver/driver (driver/lookup :idn)) "registered when laser-show.output.driver loads")
  (is (= {:id :idn :name "IDN (ILDA Digital Network)" :transport :network :discover? false :addon nil}
         (select-keys (get (driver/descriptors) :idn) [:id :name :transport :discover? :addon])))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Driver id :idn is already taken"
                        (driver/register! (assoc idn-driver/driver :name "Another IDN")))
      "nothing can replace it"))

(deftest reload-keeps-addon-drivers-test
  (testing "a dev reload of the registry's namespace keeps an add-on's driver, and the built-ins"
    (let [mine (driver/lookup :test/stream)]
      (is (some? mine))
      (require 'laser-show.output.driver :reload)
      (is (identical? mine (driver/lookup :test/stream)))
      (is (identical? idn-driver/driver (driver/lookup :idn)))
      (is (some? (driver/lookup :lsps))))))

(def ^:private port-spec {:key :port :label "Port" :type :int :min 1 :max 65535 :default 7266 :summary? true})
(def ^:private host-spec {:key :host :label "Host" :type :host :required? true :summary? true})

(deftest coerce-field-test
  (testing "01 §5.4's table"
    (is (= {:ok 7266} (driver/coerce-field port-spec "7266")))
    (is (= {:error "Port must be 1–65535"} (driver/coerce-field port-spec "99999")))
    (is (= {:error "Host is required"} (driver/coerce-field host-spec "  ")))
    (is (= {:ok "10.0.0.9"} (driver/coerce-field (dissoc host-spec :required?) " 10.0.0.9 ")))
    (is (= {:error "Not one of A, B"} (driver/coerce-field {:key :m :label "Mode" :type :choice :options [[:a "A"] [:b "B"]]} :c)))
    (is (= {:ok true} (driver/coerce-field {:key :f :label "Fast" :type :boolean} true))))
  (testing "and around it"
    (is (= {:ok 7300} (driver/coerce-field port-spec 7300)) "a number as it is")
    (is (= {:ok 7300} (driver/coerce-field port-spec " 7300 ")))
    (is (= {:error "Port must be a whole number"} (driver/coerce-field port-spec "72.5")))
    (is (= {:error "Port must be 1–65535"} (driver/coerce-field port-spec "0")))
    (is (= {:error "Size must be at least 120"} (driver/coerce-field {:key :s :label "Size" :type :int :min 120} "100")))
    (is (= {:ok nil} (driver/coerce-field port-spec "")) "blank and optional: unset, so its default applies")
    (is (= {:ok :b} (driver/coerce-field {:key :m :label "Mode" :type :choice :options [[:a "A"] [:b "B"]]} ":b")))
    (is (= {:ok false} (driver/coerce-field {:key :f :label "Fast" :type :boolean} "false")))
    (is (= {:error "Fast must be on or off"} (driver/coerce-field {:key :f :label "Fast" :type :boolean} "yes")))
    (is (= {:ok "Nova"} (driver/coerce-field {:key :serial :label "Serial" :type :string} " Nova ")))))

(deftest coerce-config-test
  (let [fields (:fields (test-driver))]
    (is (= {:config {:host "127.0.0.1" :port 7266 :max-packet-bytes 1400} :errors {}}
           (driver/coerce-config fields {:host "127.0.0.1"}))
        "the defaults fill in")
    (is (= {:config {:host "h" :port 7300 :max-packet-bytes 1400} :errors {}}
           (driver/coerce-config fields {:host "h" :port "7300" :max-packet-bytes "" :colour "red"}))
        "a blank field takes its default; keys no field has are left out")
    (is (= {:config {:max-packet-bytes 1400} :errors {:host "Host is required" :port "Port must be 1–65535"}}
           (driver/coerce-config fields {:port "99999"})))))

(deftest summary-test
  (let [descriptors {:lsps {:id :lsps :name "LSPS point stream (UDP)" :short-name "LSPS"
                            :fields [host-spec port-spec {:key :max-packet-bytes :label "Size" :type :int :default 1400}]}
                     :acme/nova {:id :acme/nova :name "Acme Nova"
                                :fields [{:key :serial :label "Serial" :type :string :summary? true}
                                         {:key :output :label "Output" :type :int :summary? true}]}
                     :acme/plain {:id :acme/plain :name "Plain" :fields []}}]
    (is (= "LSPS · 127.0.0.1:7266" (driver/summary {:driver :lsps :driver-config {:host "127.0.0.1"}} descriptors))
        "the short name, then host:port, the default filled in")
    (is (= "Acme Nova · NV-00123 · 0" (driver/summary {:driver :acme/nova :driver-config {:serial "NV-00123" :output 0}} descriptors))
        "the name without a short one")
    (is (= "Plain" (driver/summary {:driver :acme/plain :driver-config {:x 1}} descriptors)))
    (is (= "acme/gone · not installed" (driver/summary {:driver :acme/gone :driver-config {:serial "x"}} descriptors)))
    (is (= "10.0.0.7 #1" (driver/summary {:host "10.0.0.7" :service-id 1} descriptors)) "IDN's address line as before")
    (is (= "10.0.0.7" (driver/summary {:host "10.0.0.7" :service-id 0} {})))
    (is (= "LSPS · 127.0.0.1:7266"
           (driver/summary {:driver :lsps :driver-config {:host "127.0.0.1"}} (driver/descriptors)))
        "the built-in LSPS descriptor")
    (testing "in two parts, for a card's two lines"
      (is (= ["LSPS" "127.0.0.1:7266"] (driver/summary-parts {:driver :lsps :driver-config {:host "127.0.0.1"}} descriptors)))
      (is (= ["Plain" nil] (driver/summary-parts {:driver :acme/plain} descriptors)))
      (is (= ["acme/gone" "not installed"] (driver/summary-parts {:driver :acme/gone} descriptors)))
      (is (= ["10.0.0.7 #1" nil] (driver/summary-parts {:host "10.0.0.7" :service-id 1} descriptors))))))

(deftest clamp-scan-rate-test
  (let [narrow {:capabilities {:scan-rate {:min 5000 :max 30000 :default 40000}}}]
    (is (= [5000 30000 20000 20000] (mapv #(scan-rate/clamp-to-range narrow %) [2000 40000 20000 20000.4]))
        "an edit is kept in the whole range, its minimum too, as on master: decision 32 leaves edits alone")
    (is (= [1000 100000] (mapv #(scan-rate/clamp-to-range nil %) [500 200000])) "without one, the core's range")
    (is (= 29999 (scan-rate/clamp-to-range {:capabilities {:scan-rate {:max 29999.7}}} 60000))
        "a fractional bound truncated, as on master, so never above it")
    (is (= 60000 (scan-rate/clamp-to-range {:capabilities {:scan-rate '(1000 30000 5)}} 60000))
        "a range that isn't a map (a list of odd length) counts for nothing, and doesn't throw")
    (is (nil? (scan-rate/clamp-to-range narrow "fast")))
    (is (nil? (scan-rate/clamp-to-range narrow ##NaN)))
    (is (= 30000 (driver/default-scan-rate narrow)) "its default, in its range")
    (is (= 25000 (driver/default-scan-rate nil)))
    (is (= 25000 (driver/default-scan-rate (get (driver/descriptors) :lsps))))))

(deftest short-name-is-checked-and-described-test
  (is (= [":short-name must be a non-blank string"] (driver/validate (test-driver {:short-name " "}))))
  (is (= [] (driver/validate (test-driver {:short-name "TPS"}))))
  (is (= "LSPS" (get-in (driver/descriptors) [:lsps :short-name])))
  (is (= "IDN" (get-in (driver/descriptors) [:idn :short-name]))))

(deftest addon-title-test
  (is (= "Acme DAC 1.2" (driver/addon-title {:id :acme/dac :name "Acme DAC" :version "1.2"} "acme.jar")))
  (is (= ":acme/dac 1.2" (driver/addon-title {:id :acme/dac :version "1.2"} "acme.jar")) "no :name: its :id")
  (is (= "acme.jar" (driver/addon-title {} "acme.jar")) "neither: the fallback")
  (is (= "" (driver/addon-title {} nil)))
  (is (= ":acme/dac 1.2" (driver/addon-title {:id :acme/dac :name "" :version "1.2"} nil)) "a blank :name: its :id"))

(deftest buffer-state-and-ready-exclude-test
  (is (= [] (driver/validate (test-driver {:buffer-state (fn [_ _] nil) :session-info (fn [_] nil)}))))
  (is (= [":ready? and :buffer-state exclude each other"]
         (driver/validate (test-driver {:ready? (fn [_] true) :buffer-state (fn [_ _] nil)}))))
  (is (= [":buffer-state must be a function" ":session-info must be a function"]
         (driver/validate (test-driver {:buffer-state 1 :session-info "x"})))))

(deftest descriptor-says-buffered-test
  (driver/register! (test-driver {:id :test/fifo :buffer-state (fn [_ _] nil)}))
  (try
    (is (true? (get-in (driver/descriptors) [:test/fifo :buffered?])))
    (is (false? (get-in (driver/descriptors) [:test/stream :buffered?])))
    (finally
      (driver/unregister! :test/fifo))))

(deftest sanitize-buffer-state-rejects-nan-test
  (is (= {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :measured? false}
         (driver/sanitize-buffer-state {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :measured? false})))
  (is (= {:queued-points 1200 :capacity-points 4096}
         (driver/sanitize-buffer-state {:queued-points 1200.7 :capacity-points 4096 :scan-rate ##NaN}))
      "rounded down; a bad optional number is dropped")
  (doseq [bad [nil "x" {} {:queued-points ##NaN :capacity-points 4096} {:queued-points 10 :capacity-points "4096"}
               {:queued-points -1 :capacity-points 4096} {:queued-points 10 :capacity-points 0}
               {:queued-points ##Inf :capacity-points 4096}]]
    (is (nil? (driver/sanitize-buffer-state bad)) (pr-str bad))))

(deftest sanitize-session-info-test
  (is (= {:scan-rate 29970 :max-points-per-frame 4096 :points-multiple 383}
         (driver/sanitize-session-info {:scan-rate 29970 :max-points-per-frame 4096 :points-multiple 383 :other 1})))
  (is (= {:scan-rate 29970} (driver/sanitize-session-info {:scan-rate 29970.4 :max-points-per-frame ##NaN :points-multiple 0})))
  (doseq [bad [nil "x" {} {:scan-rate "fast"}]]
    (is (nil? (driver/sanitize-session-info bad)) (pr-str bad))))
