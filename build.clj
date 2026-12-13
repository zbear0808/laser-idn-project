(ns build
  (:require [clojure.tools.build.api :as b]
            [clojure.java.io :as io]))

(def lib 'laser-idn-project/laser-show)
(def version (.trim ^String (slurp "VERSION")))
(def class-dir "target/classes")
(def jfr-class-dir "classes")
(def uber-file (format "target/%s-%s-standalone.jar" (name lib) version))

(def basis (delay (b/create-basis {:project "deps.edn"})))

(defn- make-platform-basis
  [platform]
  (b/create-basis {:project "deps.edn" :aliases [platform]}))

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

(defn uber
  "Build the uberjar with platform's JavaFX (required: :win, :mac, :mac-arm or
   :linux, the version pinned by deps.edn's alias for it):
   clj -T:build uber :platform :mac-arm."
  [{:keys [platform]}]
  (when-not platform
    (throw (ex-info "Platform is required. Use :platform :win, :mac, :mac-arm, or :linux" {})))
  (when-not (#{:win :mac :mac-arm :linux} platform)
    (throw (ex-info (str "Invalid platform: " platform ". Must be :win, :mac, :mac-arm, or :linux") {})))
  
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
    
    (println "Compiling Clojure...")
    (b/compile-clj {:basis platform-basis
                    :ns-compile '[laser-show.app]
                    :class-dir class-dir})
    
    (println "Building uberjar...")
    (b/uber {:class-dir class-dir
             :uber-file uber-file
             :basis platform-basis
             :main 'laser-show.app
             :manifest {"Implementation-Title" (name lib)
                        "Implementation-Version" version}
             :conflict-handlers {"META-INF/.*\\.SF$" :ignore
                                "META-INF/.*\\.DSA$" :ignore
                                "META-INF/.*\\.RSA$" :ignore}})
    
    (println (str "✅ Built: " uber-file))))
