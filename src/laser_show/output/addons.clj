(ns laser-show.output.addons
  "Output drivers and exporters from add-on jars. load-all!
   loads them once at startup, each jar under its own parent-first
   classloader, all an add-on brings or none, and returns a status per
   add-on as data; install! stages a jar as <name>.jar.new. Loading this
   loads output.api with the app's classloader. No app state or UI here."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.output.api]
            [laser-show.output.driver :as driver]
            [laser-show.output.exporter :as exporter])
  (:import [clojure.lang DynamicClassLoader ExceptionInfo]
           [java.io File PushbackReader]
           [java.net URI URL URLClassLoader URLConnection URLStreamHandler URLStreamHandlerFactory]
           [java.nio.file AtomicMoveNotSupportedException CopyOption Files StandardCopyOption]
           [java.nio.file.attribute FileAttribute]
           [java.util Locale]
           [java.util.jar JarFile]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def descriptor-name
  "The descriptor's name, at the root of an add-on jar."
  "laser-show-addon.edn")

(def ^:private oses #{:macos :windows :linux})

(def ^:private arches #{:aarch64 :x86-64})

(def ^:private os-names {:macos "macOS" :windows "Windows" :linux "Linux" :other "this OS"})

(defn addons-dir
  "The add-ons folder: the laser-show.addons-dir JVM property if it is set,
   else addons in the app folder (app-dirs/app-dir)."
  ^File []
  (let [prop (System/getProperty "laser-show.addons-dir")]
    (if (str/blank? prop)
      (io/file (app-dirs/app-dir) "addons")
      (io/file prop))))

(defn- lower-name [^File file]
  (.toLowerCase (.getName file) Locale/ROOT))

(defn- hidden-name?
  [^File file]
  (str/starts-with? (.getName file) "."))

(defn addon-file?
  "Whether file counts as an add-on jar: a file (not a folder) whose name
   ends in .jar, in any case, and doesn't start with a dot."
  [^File file]
  (and (.isFile file)
       (not (hidden-name? file))
       (str/ends-with? (lower-name file) ".jar")))

(defn- pending-file?
  [^File file]
  (and (.isFile file)
       (not (hidden-name? file))
       (str/ends-with? (lower-name file) ".jar.new")))

(defn- files-in
  [^File dir keep?]
  (sort-by #(.getName ^File %) (filter keep? (.listFiles dir))))

(defn supports-platform?
  "Whether an add-on with :platforms platforms runs on platform. Each entry
   is an OS keyword or an [os arch] pair; nil means everywhere."
  [platforms {:keys [os arch]}]
  (or (nil? platforms)
      (boolean (some #(if (vector? %) (= % [os arch]) (= % os)) platforms))))

(defn- known-platform? [p]
  (or (contains? oses p)
      (and (vector? p) (= 2 (count p)) (contains? oses (first p)) (contains? arches (second p)))))

(defn- platform-name [p]
  (if (vector? p)
    (str (os-names (first p)) " (" (name (second p)) ")")
    (os-names p)))

(defn- skip-reason [platforms {:keys [os arch]}]
  (str "Not available on " (platform-name [os arch]) "; it supports "
       (u/and-list (mapv platform-name platforms))))

(defn- read-descriptor
  [in label]
  (try
    (with-open [r (PushbackReader. (io/reader in :encoding "UTF-8"))]
      (let [d (edn/read {:eof ::empty} r)]
        (if (= ::empty d)
          {:error (str "Bad " descriptor-name " in " label ": it is empty")}
          {:descriptor d})))
    (catch Exception e
      {:error (str "Can't read " descriptor-name " in " label ": " (ex-message e))})))

(defn- bundles-problem [bundles label]
  (case bundles
    :clojure (str label " bundles Clojure; build it with Clojure as a provided dependency")
    :laser-show (str label " has files under laser_show/: add-on namespaces must not start with laser-show., "
                     "and laser-show must be a provided dependency, not bundled")
    nil))

(defn- symbols? [x]
  (and (vector? x) (seq x) (every? qualified-symbol? x)))

(defn- jar-problem
  [d bundles label]
  (let [bad (str "Bad " descriptor-name " in " label ": ")
        {:keys [id name version drivers exporters platforms]} d]
    (cond
      (not (map? d))
      (str bad "it must be a map")

      (not (qualified-keyword? id))
      (str bad ":id must be a qualified keyword")

      (not (or (contains? d :drivers) (contains? d :exporters)))
      (str bad "it needs :drivers or :exporters")

      (not (or (not (contains? d :drivers)) (symbols? drivers)))
      (str bad ":drivers must be a vector of qualified symbols, the vars holding its drivers")

      (not (or (not (contains? d :exporters)) (symbols? exporters)))
      (str bad ":exporters must be a vector of qualified symbols, the vars holding its exporters")

      (not (or (nil? name) (string? name)))
      (str bad ":name must be text, such as \"Acme DAC\"")

      (not (or (nil? version) (string? version)))
      (str bad ":version must be text, such as \"1.2\"")

      (and (some? platforms) (not (and (vector? platforms) (seq platforms))))
      (str bad ":platforms must be a vector of platforms")

      :else
      (if-let [p (first (remove known-platform? platforms))]
        (str "Unknown platform " (pr-str p))
        (bundles-problem bundles label)))))

(defn- descriptor-keys
  [d]
  (when (map? d)
    (into (select-keys d [:id]) (filter (comp string? val)) (select-keys d [:name :version]))))

(defn- bundled
  [entry-names]
  (cond
    (some #(= "clojure/core__init.class" %) entry-names) :clojure
    (some #(str/starts-with? % "laser_show/") entry-names) :laser-show))

(defn- read-jar
  [^File file]
  (let [label (.getName file)]
    (try
      (with-open [jf (JarFile. file)]
        (if-let [entry (.getJarEntry jf descriptor-name)]
          (let [read (read-descriptor (.getInputStream jf entry) label)]
            (cond-> read
              (:descriptor read)
              (assoc :bundles (bundled (map #(.getName ^java.util.jar.JarEntry %)
                                            (enumeration-seq (.entries jf)))))))
          {:error (str "No " descriptor-name " in " label)}))
      (catch Exception e
        {:error (str "Can't read " label ": " (ex-message e))}))))

(def ^:private ^URLStreamHandlerFactory uncached-jar-handlers
  (reify URLStreamHandlerFactory
    (createURLStreamHandler [_ protocol]
      (when (= "jar" protocol)
        (proxy [URLStreamHandler] []
          (openConnection [^URL url]
            (doto ^URLConnection (.openConnection (.toURL (URI. (.toExternalForm url))))
              (.setUseCaches false))))))))

(defn- jar-loader
  ^URLClassLoader [^File file ^ClassLoader parent]
  (URLClassLoader. ^"[Ljava.net.URL;" (into-array URL [(.toURL (.toURI file))]) parent uncached-jar-handlers))

(defn- root-message [^Throwable e]
  (let [root (last (take-while some? (iterate #(.getCause ^Throwable %) e)))]
    (u/error-text root)))

(defn- forget-failed-load!
  [ns-sym]
  (when-not (find-ns ns-sym)
    (dosync (commute @#'clojure.core/*loaded-libs* disj ns-sym))))

(def ^:private kinds
  [{:key :drivers :noun "Driver" :built-in "a built-in driver"
    :lookup driver/lookup :problems driver/validate-addon-driver
    :register! driver/register! :unregister! driver/unregister! :registered driver/registered}
   {:key :exporters :noun "Exporter" :built-in "the app"
    :lookup exporter/lookup :problems exporter/validate
    :register! exporter/register! :unregister! exporter/unregister! :registered exporter/registered}])

(defn- resolve-var
  [{:keys [noun]} sym]
  (let [ns-sym (symbol (namespace sym))]
    (forget-failed-load! ns-sym)
    (if-let [error (try (require ns-sym) nil
                        (catch Throwable e
                          (str "Could not load " ns-sym ": " (root-message e))))]
      {:error error}
      (if-let [v (find-var sym)]
        {:value @v}
        {:error (str noun " var " sym " is not defined")}))))

(defn- resolve-vars
  [descriptor ^ClassLoader loader]
  (driver/with-loader
    {::driver/loader loader}
    #(with-bindings {clojure.lang.Compiler/LOADER (DynamicClassLoader. loader)}
       (reduce (fn [acc [kind sym]]
                 (let [{:keys [error value]} (resolve-var kind sym)]
                   (if error
                     (reduced {:error error})
                     (update acc :found conj {:kind kind :sym sym :value value}))))
               {:found []}
               (for [kind kinds
                     sym (get descriptor (:key kind))]
                 [kind sym])))))

(defn- value-problem
  [{:keys [sym value] {:keys [noun built-in lookup problems]} :kind} ids-before]
  (let [id (when (map? value) (:id value))
        taken (when (keyword? id) (lookup id))]
    (cond
      taken
      (str noun " id " id " is already taken by "
           (if-let [addon (::driver/addon taken)] (pr-str addon) built-in))

      (and id (contains? ids-before [noun id]))
      (str noun " id " id " appears twice in this add-on")

      :else
      (when-let [found (seq (problems value))]
        (str noun " " (if (keyword? id) id sym) ": " (str/join ", " found))))))

(defn- values-problem
  [found]
  (let [{:keys [problems]} (reduce (fn [{:keys [ids] :as acc} {:keys [value] :as entry}]
                                     (let [problem (value-problem entry ids)]
                                       (cond-> (update acc :ids conj [(get-in entry [:kind :noun]) (when (map? value) (:id value))])
                                         problem (update :problems conj problem))))
                                   {:ids #{} :problems []}
                                   found)]
    (when (seq problems)
      (str/join "; " problems))))

(defn- register-all!
  [found]
  (loop [[{:keys [kind value]} & more] found
         done []]
    (if-not kind
      {:ids (update-vals (group-by (comp :key :kind) done) #(mapv :id %))}
      (let [error (try ((:register! kind) value) nil
                       (catch ExceptionInfo e
                         (str (:noun kind) " " (:id value) ": " (str/join ", " (:problems (ex-data e))))))]
        (if error
          (do (doseq [{:keys [kind id]} done] ((:unregister! kind) id))
              {:error error})
          (recur more (conj done {:kind kind :id (:id value)})))))))

(defn- ms-since [start-ns]
  (timing/nanos->ms (- (System/nanoTime) (long start-ns))))

(defn- move! [^File from ^File to]
  (Files/move (.toPath from) (.toPath to) (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING])))

(defn- swap-pending!
  [^File dir]
  (into []
        (keep (fn [^File f]
                (let [n (.getName f)
                      target (io/file dir (subs n 0 (- (count n) (count ".new"))))]
                  (try
                    (move! f target)
                    (log/info "Add-on" (.getName target) "replaced by its pending install")
                    nil
                    (catch Exception e
                      (log/warn "Could not swap in" (.getAbsolutePath f) (ex-message e))
                      {:source (.getAbsolutePath f) :state :failed
                       :error (str "Can't install " n ": " (ex-message e))})))))
        (files-in dir pending-file?)))

(defn- classpath-sources [^ClassLoader loader]
  (when loader
    (for [^URL url (enumeration-seq (.getResources loader descriptor-name))]
      {:source (str url) :label (str url) :url url :loader loader})))

(defn- jar-sources [^File dir parent]
  (for [^File f (files-in dir addon-file?)]
    {:source (.getAbsolutePath f) :label (.getName f) :file f :parent parent}))

(defn- check-source
  [{:keys [source label file url]} platform loaded]
  (let [{:keys [descriptor bundles error]} (if file
                                             (read-jar file)
                                             (try (read-descriptor (.openStream ^URL url) label)
                                                  (catch Exception e
                                                    {:error (str "Can't read " label ": " (ex-message e))})))
        status #(merge (descriptor-keys descriptor) {:source source :state %1 :error %2})]
    (if error
      {:status {:source source :state :failed :error error}}
      (if-let [problem (jar-problem descriptor bundles label)]
        {:status (status :failed problem)}
        (cond
          (not (supports-platform? (:platforms descriptor) platform))
          {:status (status :skipped (skip-reason (:platforms descriptor) platform))}

          (contains? loaded (:id descriptor))
          {:status (status :failed (str "Add-on " (:id descriptor) " is already loaded from "
                                        (get loaded (:id descriptor))))}

          :else
          {:descriptor descriptor})))))

(defn- load-source
  [{:keys [source file loader parent]} descriptor]
  (let [loader (if file (jar-loader file parent) loader)
        status #(merge (descriptor-keys descriptor) {:source source :state %1 :error %2})
        result (let [{:keys [found error]} (resolve-vars descriptor loader)]
                 (if error
                   {:error error}
                   (or (when-let [problem (values-problem found)] {:error problem})
                       (register-all! (for [entry found]
                                        (update entry :value
                                                #(cond-> (assoc % ::driver/loader loader ::driver/addon (:id descriptor))
                                                   file (assoc ::jar-loader? true))))))))]
    (if-let [error (:error result)]
      (do (when file (.close ^URLClassLoader loader))
          (status :failed error))
      (merge (descriptor-keys descriptor) {:source source :state :loaded} (:ids result)))))

(defn- load-one
  [source platform loaded]
  (let [start (System/nanoTime)
        status (try
                 (let [{:keys [status descriptor]} (check-source source platform loaded)]
                   (or status (load-source source descriptor)))
                 (catch Throwable e
                   {:source (:source source) :state :failed
                    :error (str "Could not load " (:label source) ": " (root-message e))}))
        ms (ms-since start)]
    (case (:state status)
      :loaded (log/info "Add-on" (:id status) (:version status) "loaded from" (:source status)
                        "in" ms "ms, drivers" (:drivers status) "exporters" (:exporters status))
      :skipped (log/info "Add-on" (:id status) "skipped:" (:error status) (str "(" (:source status) ")"))
      (log/warn "Add-on from" (:source status) "failed in" ms "ms:" (:error status)))
    (cond-> status
      (= :loaded (:state status)) (assoc :load-ms ms))))

(defn- ensure-dir!
  [^File dir]
  (try
    (Files/createDirectories (.toPath dir) (make-array FileAttribute 0))
    nil
    (catch Exception e
      (log/warn "Could not create the add-ons folder" (.getAbsolutePath dir) (ex-message e))
      {:source (.getAbsolutePath dir) :state :failed
       :error (str "Can't create the add-ons folder: " (ex-message e))})))

(defn load-all!
  "Load every add-on and return a status for each tried, in order: the
   classpath's descriptors, then the folder's jars by name; never throws.
   opts: :dir (required), :platform, :classpath-loader, :parent-loader."
  [{:keys [dir platform parent-loader] :as opts}]
  (let [context (.getContextClassLoader (Thread/currentThread))
        dir (io/file dir)
        platform (or platform (app-dirs/platform))
        dir-status (ensure-dir! dir)
        swap-statuses (when-not dir-status (swap-pending! dir))
        sources (concat (classpath-sources (get opts :classpath-loader context))
                        (when-not dir-status (jar-sources dir (or parent-loader context))))]
    (:statuses
     (reduce (fn [{:keys [loaded] :as acc} source]
               (let [status (load-one source platform loaded)]
                 (cond-> (update acc :statuses conj status)
                   (= :loaded (:state status)) (assoc-in [:loaded (:id status)] (:source status)))))
             {:statuses (into (if dir-status [dir-status] []) swap-statuses)
              :loaded {}}
             sources))))

(defn install!
  "Copy the add-on jar src into dir as <name>.jar.new for the next
   load-all! (a loaded jar is locked on Windows): {:file :replaced?
   :descriptor}. Throws an ex-info, writing nothing, when the jar fails load-all!'s checks."
  [src dir]
  (let [^File src (io/file src)
        ^File dir (io/file dir)
        n (.getName src)
        fail #(throw (ex-info % {:file (.getAbsolutePath src)}))]
    (when-not (str/ends-with? (lower-name src) ".jar")
      (fail (str n " is not a .jar file")))
    (let [{:keys [descriptor bundles error]} (read-jar src)]
      (when-let [problem (or error (jar-problem descriptor bundles n))]
        (fail problem))
      (Files/createDirectories (.toPath dir) (make-array FileAttribute 0))
      (let [target (io/file dir (str n ".new"))
            part (io/file dir (str n ".new.part"))
            replaced? (.exists (io/file dir n))]
        (try
          (Files/copy (.toPath src) (.toPath part) ^"[Ljava.nio.file.CopyOption;" (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))
          (try
            (Files/move (.toPath part) (.toPath target)
                        (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING StandardCopyOption/ATOMIC_MOVE]))
            (catch AtomicMoveNotSupportedException _
              (move! part target)))
          (finally
            (Files/deleteIfExists (.toPath part))))
        (log/info "Add-on" (:id descriptor) (:version descriptor) "installed as" (.getAbsolutePath target))
        {:file target :replaced? replaced? :descriptor (descriptor-keys descriptor)}))))

(defn unload-all!
  "Unregister every add-on driver and exporter and close each jar's classloader,
   once no engine runs (app/stop!), so the next start loads them again. Their
   namespaces stay loaded. Returns the ids unregistered."
  []
  (into []
        (mapcat (fn [{:keys [registered unregister!]}]
                  (for [entry (sort-by (comp str :id) (registered))
                        :when (::driver/addon entry)
                        :let [loader (::driver/loader entry)]]
                    (do
                      (unregister! (:id entry))
                      (when (and (::jar-loader? entry) (instance? URLClassLoader loader))
                        (try
                          (.close ^URLClassLoader loader)
                          (catch Exception e
                            (log/warn "Could not close the classloader of add-on" (::driver/addon entry) (ex-message e)))))
                      (:id entry)))))
        kinds))
