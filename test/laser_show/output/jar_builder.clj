(ns laser-show.output.jar-builder
  "Builds add-on jars for the loader's tests from test-resources/addons with
   java.util.jar: build! from a fixture, its namespace root renamed per jar
   so no two share one unless asked to; write-jar! from a map of entries."
  (:require [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io File]
           [java.nio.file Files]
           [java.util.jar Attributes$Name JarEntry JarOutputStream Manifest]))

(def fixtures-dir
  "Where the fixture sources are (relative to the repo root, where tests run)."
  (io/file "test-resources" "addons"))

(def ^:private placeholder "laser-show-test-addon")

(def ^:private placeholder-path "laser_show_test_addon")

(defonce ^:private !builds (atom 0))

(defn- entry-name
  [^File root ^File file]
  (str/join "/" (map str (.relativize (.toPath root) (.toPath file)))))

(defn- fixture-files
  [fixture]
  (let [root (io/file fixtures-dir fixture)]
    (when-not (.isDirectory root)
      (throw (ex-info (str "No add-on fixture " fixture) {:fixture fixture})))
    (into {} (comp (filter #(.isFile ^File %))
                   (map (fn [f] [(entry-name root f) f])))
          (file-seq root))))

(defn write-jar!
  "Write a jar to file with a manifest and entries, {name content}, where
   content is a string (written as UTF-8) or a byte array. Returns file."
  ^File [^File file entries]
  (io/make-parents file)
  (let [manifest (doto (Manifest.)
                   (-> .getMainAttributes (.put Attributes$Name/MANIFEST_VERSION "1.0")))]
    (with-open [out (JarOutputStream. (io/output-stream file) manifest)]
      (doseq [[entry content] (sort-by key entries)]
        (.putNextEntry out (JarEntry. ^String entry))
        (.write out ^bytes (if (string? content) (.getBytes ^String content "UTF-8") content))
        (.closeEntry out))))
  file)

(defn- text-entry? [entry]
  (or (str/ends-with? entry ".clj") (str/ends-with? entry ".edn")))

(defn build!
  "Build fixture into dir as a jar under :ns-root, its own if not given: {:file
   :ns-root}. opts: :file-name, :descriptor (its text), :replace {from to},
   :without (entry names), :extra {entry content}, :ns-root."
  [dir fixture & {:keys [file-name descriptor replace without extra ns-root]}]
  (let [ns-root (or ns-root (str placeholder "-" (swap! !builds inc)))
        path-root (str/replace ns-root "-" "_")
        rename #(-> %
                    (str/replace placeholder ns-root)
                    (str/replace placeholder-path path-root))
        files (merge (fixture-files "sample") (when (not= "sample" fixture) (fixture-files fixture)))
        entries (into {}
                      (comp (remove (comp (set without) key))
                            (map (fn [[entry ^File f]]
                                   [(rename entry)
                                    (if (text-entry? entry)
                                      (reduce-kv str/replace (rename (slurp f :encoding "UTF-8")) replace)
                                      (Files/readAllBytes (.toPath f)))])))
                      files)
        entries (cond-> (merge entries extra)
                  descriptor (assoc "laser-show-addon.edn" (rename descriptor)))
        file (io/file dir (or file-name (str fixture ".jar")))]
    {:file (write-jar! file entries)
     :ns-root ns-root}))

(defn fixture-ns
  "The symbol of the namespace that is suffix (\"sample.driver\") in the jar
   build! returned."
  [{:keys [ns-root]} suffix]
  (symbol (str ns-root "." suffix)))
