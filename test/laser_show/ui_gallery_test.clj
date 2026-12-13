(ns laser-show.ui-gallery-test
  "dev/laser_show/ui_gallery.clj, the screenshots for UI design audits: a
   scene for every main tab and every registered dialog, unique file names,
   and a whole run on the probe's app that takes every scene and lists each
   in index.md. dev/ is on the classpath only with the :dev alias, so CI
   runs this namespace in a :dev step (build-and-test.yml); without it, each
   test checks only that this JVM isn't in dev mode."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.dev-config :as dev-config]
            [laser-show.test-support.files :as test-files]))

(defn- g-with-gallery
  [f]
  (if (io/resource "laser_show/ui_gallery.clj")
    (f (fn [sym] @(requiring-resolve (symbol "laser-show.ui-gallery" (name sym)))))
    (is (not (dev-config/dev-mode?)) "dev mode, but no dev/ on the classpath")))

(deftest every-tab-and-dialog-has-a-scene-test
  (g-with-gallery
   (fn [gallery]
     (is (= {:tabs [] :dialogs []} (update-vals ((gallery 'uncovered)) vec)))
     (let [files (map :file (gallery 'scenes))]
       (is (= (count files) (count (set files))) "each scene saves a file of its own")))))

(deftest the-gallery-takes-every-scene-test
  (g-with-gallery
   (fn [gallery]
     (let [dir (test-files/temp-dir! "laser-show-ui-gallery-test")
           results (atom nil)
           run @(requiring-resolve 'laser-show.probe/run)]
       (try
         (let [code (run "the UI gallery test" #(reset! results ((gallery 'take-gallery!) (str dir) [])))
               index (slurp (io/file dir "index.md"))]
           (is (= 0 code))
           (is (= [] (vec (keep :error @results))) "no scene failed")
           (doseq [{:keys [file]} (gallery 'scenes)]
             (testing file
               (is (.isFile (io/file dir (str file ".png"))))
               (is (str/includes? index (str "`" file ".png`"))))))
         (finally
           (test-files/delete-tree! dir)))))))
