(ns laser-show.jar-smoke-test
  "dev/jar_smoke.clj, which CI runs on the jar it builds: loading it does
   nothing but define, so a REPL that loads every namespace in dev/ (a first
   tools.namespace or cider refresh) neither mounts a test app over its own
   nor exits. Its forms are read, not run, before it is loaded, and it is
   loaded with app/start-test! counting and throwing: a smoke run at load
   then fails this test, and a -main run at load exits this JVM with 1, not
   with a passing smoke's 0."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [laser-show.app :as app])
  (:import [clojure.lang LineNumberingPushbackReader]))

(def ^:private f-smoke-file "dev/jar_smoke.clj")

(defn- f-top-level-forms
  "The top-level forms of file, read without being evaluated."
  [file]
  (with-open [r (LineNumberingPushbackReader. (io/reader file))]
    (binding [*read-eval* false]
      (doall (take-while #(not= ::eof %) (repeatedly #(read {:eof ::eof} r)))))))

(def ^:private f-defining?
  #{'ns 'def 'defn 'defn- 'defonce})

(deftest loading-the-jar-smoke-only-defines-test
  (let [forms (f-top-level-forms f-smoke-file)
        others (remove #(and (seq? %) (f-defining? (first %))) forms)
        [_ ns-name] (first forms)
        mounts (atom 0)]
    (is (= [] (vec others)) "every top-level form defines; -main runs the smoke")
    (is (false? (:clojure.tools.namespace.repl/load (meta ns-name)))
        "a refresh that has loaded it once doesn't load it again")
    (when (empty? others)
      (with-redefs [app/start-test! (fn [& _]
                                      (swap! mounts inc)
                                      (throw (ex-info "f-mounted at load" {})))]
        (load-file f-smoke-file))
      (is (some? (resolve 'jar-smoke/-main)))
      (is (zero? @mounts) "loading it mounted no app"))))
