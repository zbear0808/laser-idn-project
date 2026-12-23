(ns build
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.build.api :as b]
            [clojure.tools.build.tasks.uber :as uber])
  (:import [java.time LocalDate]
           [java.time.format DateTimeParseException]))

(def lib 'laser-idn-project/laser-show)
(def version (.trim ^String (slurp "VERSION")))
(def class-dir "target/classes")
(def jfr-class-dir "classes")
(def uber-file (format "target/%s-%s-standalone.jar" (name lib) version))
(def jpackage-input-dir "target/jpackage-input")
(def legal-dir "target/legal")
(def package-dir "target/dist")

(def legal-files
  "The licence files every artifact carries: the jar under META-INF/, the app
   image under legal/."
  ["LICENSE" "LICENSE-EXCEPTIONS.md" "THIRD-PARTY-NOTICES.md" "licenses"])

(def unused-javafx
  "The JavaFX modules the platform aliases bring that the app never loads: the
   dev help window and the UI tests' snapshot use them, the jar leaves them out."
  #{"javafx-web" "javafx-media" "javafx-swing"})

(def upgrade-uuid
  "The MSI upgrade code: one for every build, so each MSI replaces the last."
  "FDD4A622-4D6A-4929-8DAC-65B8BC040542")

(def ^:private platforms #{:win :mac :mac-arm :linux})

(def ^:private package-types
  {:win #{"msi" "exe"}
   :mac #{"dmg" "pkg"}
   :mac-arm #{"dmg" "pkg"}
   :linux #{"deb" "rpm"}})

(def ^:private icons
  {:win "resources/laser-warning-square.ico"
   :mac "resources/laser-warning-square.icns"
   :mac-arm "resources/laser-warning-square.icns"
   :linux "resources/laser-warning-square.png"})

(def basis (delay (b/create-basis {:project "deps.edn"})))

(defn- check-platform!
  [platform]
  (when-not (platforms platform)
    (throw (ex-info (str "Platform must be one of :win, :mac, :mac-arm or :linux, not " (pr-str platform))
                    {:platform platform}))))

(defn make-platform-basis
  "deps.edn's basis with platform's alias, which brings its JavaFX."
  [platform]
  (b/create-basis {:project "deps.edn" :aliases [platform]}))

(defn- lib-artifact
  [lib-sym]
  (first (str/split (name lib-sym) #"\$")))

(defn- unused-javafx-lib?
  [lib-sym]
  (and (= "org.openjfx" (namespace lib-sym))
       (contains? unused-javafx (lib-artifact lib-sym))))

(defn shipped-basis
  "The platform's basis with the unused JavaFX libs out of :libs: what the jar
   holds."
  [platform-basis]
  (update platform-basis :libs #(into {} (remove (comp unused-javafx-lib? key)) %)))

(defn release-java-options
  "The JVM flags the installed app runs with: deps.edn's :laser-show alias."
  []
  (get-in (edn/read-string (slurp "deps.edn")) [:aliases :laser-show :jvm-opts]))

(defn print-java-options
  "Print the installed app's JVM flags on one line, for a shell to split:
   clj -T:build print-java-options."
  [_]
  (let [opts (release-java-options)]
    (when-let [split (seq (filter #(re-find #"\s" %) opts))]
      (throw (ex-info (str "A shell would split " (pr-str split)) {:options split})))
    (print (str (str/join " " opts) "\n"))
    (flush)))

(def ^:private display-version-pattern
  #"\d+\.\d+\.\d+(-[0-9A-Za-z]+(\.[0-9A-Za-z]+)*)?")

(defn package-version
  "The installers' <yy>.<month>.<run>, from the run's UTC date (yyyy-MM-dd) and
   run number: it rises every run, and never starts with 0 (jpackage on macOS).
   display-version, VERSION, must be x.y.z or x.y.z-pre."
  [display-version run-date run-number]
  (when-not (and (string? display-version) (re-matches display-version-pattern display-version))
    (throw (ex-info (str "VERSION isn't x.y.z or x.y.z-pre: " (pr-str display-version))
                    {:display-version display-version})))
  (let [date (try (LocalDate/parse (str run-date))
                  (catch DateTimeParseException e
                    (throw (ex-info (str "The run date isn't yyyy-MM-dd: " (pr-str run-date))
                                    {:run-date run-date} e))))
        yy (mod (.getYear date) 100)
        month (.getMonthValue date)]
    (when-not (<= 1 yy 255)
      (throw (ex-info (str "The package version's first field is " yy ": it must be 1 to 255")
                      {:run-date run-date})))
    (when-not (and (int? run-number) (<= 1 run-number 65535))
      (throw (ex-info (str "The run number is " (pr-str run-number) ": an MSI build field is 1 to 65535")
                      {:run-number run-number})))
    (str yy "." month "." run-number)))

(defn print-package-version
  "Print the installers' version for a run: clj -T:build print-package-version
   :run-date '\"2026-12-20\"' :run-number 7."
  [{:keys [run-date run-number]}]
  (println (package-version version run-date run-number)))

(defn print-version
  "Print VERSION, the display version: clj -T:build print-version."
  [_]
  (println version))

(defn clean [_]
  (b/delete {:path "target"}))

(defn compile-java
  "Compile java/'s JFR event classes into the classes dir on the dev
   classpath: clj -T:build compile-java."
  [_]
  (println "Compiling Java JFR event classes...")
  (let [java-src "java"
        out-dir jfr-class-dir]
    (.mkdirs (io/file out-dir))

    (b/javac {:src-dirs [java-src]
              :class-dir out-dir
              :basis @basis
              :javac-opts ["--release" "17"]})

    (println (str "✅ Java classes compiled to " out-dir "/"))))

(defn clean-java
  "Clean compiled Java classes."
  [_]
  (b/delete {:path jfr-class-dir})
  (println "✅ Cleaned Java classes"))

(defn- copy-legal-files!
  [target-dir]
  (doseq [f legal-files]
    (if (.isDirectory (io/file f))
      (b/copy-dir {:src-dirs [f] :target-dir (str target-dir "/" f)})
      (b/copy-file {:src f :target (str target-dir "/" f)}))))

(defn- keep-own-license
  [{:keys [lib path ^java.io.File existing] :as params}]
  (cond
    (not (.equalsIgnoreCase "META-INF/LICENSE" ^String path)) (#'uber/conflict-append-dedupe params)
    (nil? lib) (do (io/delete-file existing)
                   (uber/conflict-overwrite params))
    :else nil))

(defn- commit
  []
  (str/trim (b/git-process {:git-args "rev-parse --short HEAD"})))

(defn uber
  "Build the uberjar with platform's JavaFX (required: :win, :mac, :mac-arm or
   :linux, the version pinned by deps.edn's alias for it):
   clj -T:build uber :platform :mac-arm."
  [{:keys [platform]}]
  (check-platform! platform)
  (println (str "Building uberjar for platform: " (name platform)))
  (clean nil)

  (let [platform-basis (make-platform-basis platform)]
    (println "Compiling Java JFR event classes...")
    (b/javac {:src-dirs ["java"]
              :class-dir class-dir
              :basis platform-basis
              :javac-opts ["--release" "17"]})

    (b/copy-dir {:src-dirs ["src" "resources"]
                 :target-dir class-dir})
    (copy-legal-files! (str class-dir "/META-INF"))

    (println "Compiling Clojure...")
    (b/compile-clj {:basis platform-basis
                    :ns-compile '[laser-show.app]
                    :class-dir class-dir})

    (println "Building uberjar...")
    (b/uber {:class-dir class-dir
             :uber-file uber-file
             :basis (shipped-basis platform-basis)
             :main 'laser-show.app
             :manifest {"Implementation-Title" (name lib)
                        "Implementation-Version" version
                        "Laser-Show-Commit" (commit)
                        "Enable-Native-Access" "ALL-UNNAMED"}
             :conflict-handlers {"META-INF/.*\\.SF$" :ignore
                                 "META-INF/.*\\.DSA$" :ignore
                                 "META-INF/.*\\.RSA$" :ignore
                                 "(?i)^(META-INF/)?(COPYRIGHT|NOTICE|LICENSE)(\\.(txt|md))?$" keep-own-license}})

    (println (str "✅ Built: " uber-file))))

(defn- os-args
  [platform]
  (case platform
    :win ["--win-menu" "--win-menu-group" "Laser Show" "--win-shortcut" "--win-dir-chooser"
          "--win-upgrade-uuid" upgrade-uuid]
    (:mac :mac-arm) ["--mac-package-identifier" "com.zubair.lasershow" "--resource-dir" "packaging/macos"]
    :linux ["--linux-shortcut" "--linux-menu-group" "AudioVideo" "--linux-app-category" "misc"
            "--linux-package-name" "lasershow" "--linux-deb-maintainer" "zahmed0808@gmail.com"
            "--resource-dir" "packaging/linux"]))

(defn jpackage-args
  "Every jpackage argument for platform's installer of type, at the installers'
   version."
  [platform type package-version]
  (into ["--type" type
         "--input" jpackage-input-dir
         "--main-jar" (.getName (io/file uber-file))
         "--main-class" "laser_show.app"
         "--name" "LaserShow"
         "--app-version" package-version
         "--vendor" "Zubair Ahmed"
         "--description" "Laser show control over IDN"
         "--about-url" "https://github.com/zbear0808/laser-idn-project"
         "--license-file" "LICENSE-EXCEPTIONS.md"
         "--app-content" legal-dir
         "--icon" (icons platform)
         "--dest" package-dir
         "--verbose"]
        (concat (mapcat (fn [opt] ["--java-options" opt]) (release-java-options))
                (os-args platform))))

(defn- jpackage-command
  []
  (let [bin (io/file (System/getProperty "java.home") "bin")]
    (or (some #(when (.isFile ^java.io.File %) (str %))
              [(io/file bin "jpackage") (io/file bin "jpackage.exe")])
        (throw (ex-info (str "No jpackage in " bin ": build with a full JDK 25") {:bin (str bin)})))))

(defn package
  "Package `uber`'s jar into platform's installer of type at package-version:
   clj -T:build package :platform :linux :type '\"deb\"' :package-version
   '\"26.12.7\"'."
  [{:keys [platform type package-version]}]
  (check-platform! platform)
  (when-not (contains? (package-types platform) type)
    (throw (ex-info (str "Type " (pr-str type) " isn't one of " (package-types platform) " for " platform)
                    {:platform platform :type type})))
  (when-not (and (string? package-version) (re-matches #"\d+\.\d+\.\d+" package-version))
    (throw (ex-info (str "The package version isn't three numbers: " (pr-str package-version))
                    {:package-version package-version})))
  (when-not (.isFile (io/file uber-file))
    (throw (ex-info (str "No uberjar at " uber-file ": run uber first") {:uber-file uber-file})))
  (b/delete {:path jpackage-input-dir})
  (b/delete {:path legal-dir})
  (b/copy-file {:src uber-file :target (str jpackage-input-dir "/" (.getName (io/file uber-file)))})
  (copy-legal-files! legal-dir)
  (let [command (into [(jpackage-command)] (jpackage-args platform type package-version))
        _ (println (str/join " " command))
        {:keys [exit]} (b/process {:command-args command})]
    (when-not (zero? exit)
      (throw (ex-info (str "jpackage exited with " exit) {:exit exit})))
    (println (str "✅ Packaged into " package-dir "/"))))
