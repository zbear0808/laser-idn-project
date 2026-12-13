(ns laser-show.events.ilda-handlers-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.ilda-store :as store]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.timeline.model :as model]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private ilda-then {:event/type :cue-chain/add-preset :col 1 :row 2})

(defn- ilda-handle [event]
  (handlers/handle-event (assoc event :state (domains/build-initial-state))))

(defn- ilda-read-result [path]
  (let [p (promise)]
    (@#'events/effect-ilda-read {:path path :on-result {:event/type :ilda/imported :then ilda-then}} #(deliver p %))
    (deref p 10000 ::timed-out)))

(deftest import-opens-a-chooser-for-ild-files-test
  (let [fc (:fx/show-file-chooser (ilda-handle {:event/type :ilda/import :then ilda-then}))]
    (is (= :open (:mode fc)))
    (is (= ["*.ild" "*.ILD"] (:extensions (first (:extension-filters fc)))))
    (is (= {:event/type :ilda/chosen :then ilda-then} (:on-result fc)))))

(deftest chosen-reads-the-file-test
  (is (= {:path "/x/GHOST.ild" :on-result {:event/type :ilda/imported :then ilda-then}}
         (:ilda/read (ilda-handle {:event/type :ilda/chosen :file-path "/x/GHOST.ild" :then ilda-then}))))
  (testing "a cancelled chooser reads nothing"
    (is (not (contains? (ilda-handle {:event/type :ilda/chosen :file-path nil :then ilda-then}) :ilda/read)))))

(deftest imported-adds-the-clip-where-asked-test
  (let [file {:sha "abc" :name "GHOST.ild" :frames 916}
        r (ilda-handle {:event/type :ilda/imported :then ilda-then :file file :projector 0 :skipped-projectors #{}})]
    (is (= (assoc ilda-then :item-id :ilda :params {:file file}) (:dispatch r)))
    (is (nil? (get-in r [:state :ui :notice]))))
  (testing "other projectors' frames are named"
    (let [r (ilda-handle {:event/type :ilda/imported :then ilda-then :file {:sha "abc" :name "two.ild" :frames 3}
                          :projector 0 :skipped-projectors #{2 1}})]
      (is (= :ilda (get-in r [:dispatch :item-id])))
      (is (= :warning (get-in r [:state :ui :notice :level])))
      (is (str/includes? (get-in r [:state :ui :notice :text]) "projector 0's, not 1 or 2's"))))
  (testing "a refused file adds nothing and says why"
    (let [r (ilda-handle {:event/type :ilda/imported :then ilda-then :error "EARTH.ILD isn't an ILDA file."})]
      (is (nil? (:dispatch r)))
      (is (= {:text "EARTH.ILD isn't an ILDA file." :level :error}
             (select-keys (get-in r [:state :ui :notice]) [:text :level]))))))

(deftest read-effect-puts-the-file-in-the-store-test
  (let [{:keys [file projector skipped-projectors] :as result} (ilda-read-result "test-resources/ilda-files/GHOST.ild")]
    (is (= {:event/type :ilda/imported :then ilda-then} (select-keys result [:event/type :then])))
    (is (= {:name "GHOST.ild" :frames 916} (select-keys file [:name :frames])))
    (is (= 0 projector))
    (is (= #{} skipped-projectors))
    (is (= "GHOST.ild" (:name (store/entry (:sha file)))))
    (is (= (:sha file) (store/sha-256 (java.nio.file.Files/readAllBytes
                                       (.toPath (java.io.File. "test-resources/ilda-files/GHOST.ild"))))))))

(deftest read-file-refusals-test
  (is (= "EARTH.ILD isn't an ILDA file." (:error (ilda-files/read-file "test-resources/ilda-files/EARTH.ILD"))))
  (is (str/starts-with? (:error (ilda-files/read-file "test-resources/ilda-files/none.ild")) "Couldn't read none.ild"))
  (is (str/includes? (:error (ilda-files/read-file "test-resources/ilda-files/none.ild")) "none.ild") "names the file")
  (with-redefs [ilda-files/max-bytes 100]
    (is (str/starts-with? (:error (ilda-files/read-file "test-resources/ilda-files/GHOST.ild")) "GHOST.ild is larger than")))
  (is (= {} @@#'store/files) "nothing refused is kept"))

(deftest imported-clip-lands-in-the-cue-test
  (let [result (ilda-read-result "test-resources/ilda-files/GHOST.ild")
        s (domains/build-initial-state)
        add (:dispatch (handlers/handle-event (assoc result :state s)))
        s (:state (handlers/handle-event (assoc add :state s)))
        [item] (get-in s [:chains :cue-chains [1 2] :items])]
    (is (= :ilda (:preset-id item)))
    (is (= (:file result) (get-in item [:params :file])))
    (is (= {:playback :loop :timing :fps :fps 30.0 :beats 4.0}
           (select-keys (:params item) [:playback :timing :fps :beats])))))

(defn- ilda-pipeline [state event]
  (let [{:keys [state dispatch] :as fx} (events/handle-event-pipeline (assoc event :state state))]
    (if (map? dispatch)
      (recur state dispatch)
      (assoc fx :state state))))

(defn- undo-depth [s] (count (get-in s [:history :undo-stack])))

(deftest import-is-one-undo-step-test
  (let [result (ilda-read-result "test-resources/ilda-files/GHOST.ild")
        s0 (domains/build-initial-state)
        imported (events/handle-event-pipeline (assoc result :state s0))]
    (is (= (undo-depth s0) (undo-depth (:state imported))) "the import writes nothing itself")
    (let [s1 (:state (ilda-pipeline s0 result))]
      (is (= 1 (- (undo-depth s1) (undo-depth s0))) "the add it dispatches is one step")
      (is (= "Add Preset" (history/undo-label (:history s1))))
      (is (= [:ilda] (mapv :preset-id (get-in s1 [:chains :cue-chains [1 2] :items])))))))

(deftest imported-clip-lands-on-a-track-test
  (let [show-id #uuid "00000000-0000-4000-8000-0000000011da"
        track-id #uuid "00000000-0000-4000-8000-0000000011db"
        result (assoc (ilda-read-result "test-resources/ilda-files/GHOST.ild")
                      :then {:event/type :timeline/add-preset-to-track :show-id show-id :track-id track-id})
        s0 (assoc-in (domains/build-initial-state) [:chains :shows show-id]
                     (model/normalize-timeline-cue {:editor-type :timeline :items []
                                                    :tracks [{:id track-id :type :track}]}))
        clip-of #(first (get-in % [:chains :shows show-id :items]))
        clip (clip-of (:state (ilda-pipeline s0 result)))]
    (is (= [:ilda track-id] [(:preset-id clip) (:track-id clip)]))
    (is (= (:file result) (get-in clip [:params :file])))
    (testing "a track deleted while the chooser was open: the clip goes on the show's first track, as a click there does"
      (let [other #uuid "00000000-0000-4000-8000-0000000011dc"
            s (assoc-in s0 [:chains :shows show-id :tracks] [{:id other :type :track}])]
        (is (= other (:track-id (clip-of (:state (ilda-pipeline s result))))))))
    (testing "a show deleted meanwhile: nothing"
      (let [s (update-in s0 [:chains :shows] dissoc show-id)]
        (is (= (:chains s) (:chains (:state (ilda-pipeline s result)))))))))

(deftest test-patterns-import-as-files-test
  (testing "read-resource reads a shipped test pattern as read-file reads a file"
    (let [{:keys [file]} (ilda-files/read-resource "ilda/TEST_30K.ILD")]
      (is (= {:name "TEST_30K.ILD" :frames 1} (select-keys file [:name :frames])))
      (is (= "TEST_30K.ILD" (:name (store/entry (:sha file)))))
      (is (= (:sha file) (store/sha-256 (ilda-support/fixture-bytes "TEST_30K.ILD"))))))
  (testing "only a resource of test-patterns is read"
    (is (= "ilda/GHOST.ild isn't a test pattern this app ships." (:error (ilda-files/read-resource "ilda/GHOST.ild"))))
    (is (= "logback.xml isn't a test pattern this app ships." (:error (ilda-files/read-resource "logback.xml")))))
  (testing ":ilda/import-built-in reads it, and the import adds it where asked"
    (is (= {:resource "ilda/TEST_12K.ILD" :on-result {:event/type :ilda/imported :then ilda-then}}
           (:ilda/read (ilda-handle {:event/type :ilda/import-built-in :resource "ilda/TEST_12K.ILD" :then ilda-then}))))
    (is (not (contains? (ilda-handle {:event/type :ilda/import-built-in :resource "logback.xml" :then ilda-then}) :ilda/read)))
    (let [p (promise)]
      (@#'events/effect-ilda-read {:resource "ilda/TEST_12K.ILD" :on-result {:event/type :ilda/imported :then ilda-then}} #(deliver p %))
      (let [result (deref p 10000 ::timed-out)
            s (:state (ilda-pipeline (domains/build-initial-state) result))]
        (is (= ["TEST_12K.ILD"] (mapv #(get-in % [:params :file :name]) (get-in s [:chains :cue-chains [1 2] :items]))))))))

(deftest an-error-reading-gives-the-sentence-an-exception-does-test
  (testing "an Error while reading names the file as a thrown exception does, by its name only"
    (let [path "test-resources/ilda-files/deep/GHOST.ild"]
      (with-redefs [ilda-files/read-file (fn [_] (throw (StackOverflowError. "too deep")))]
        (is (= {:event/type :ilda/imported :then ilda-then :error "Couldn't read GHOST.ild: too deep."}
               (ilda-read-result path)))))))
