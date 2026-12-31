(ns laser-show.events.ilda-handlers-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as store]
            [laser-show.animation.svg :as svg]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.ilda :as ilda-handlers]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.ilda-files :as ilda-files]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.pipeline :as pipeline]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.timeline.model :as model]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private ilda-then {:event/type :cue-chain/add-preset :cue-key (tg/ck 1 2)})

(defn- ilda-handle [event]
  (handlers/handle-event (assoc event :state (domains/build-initial-state))))

(defn- ilda-read-result [path]
  (let [p (promise)]
    (@#'events/effect-ilda-read {:path path :on-result {:event/type :ilda/imported :then ilda-then}} #(deliver p %))
    (deref p 10000 ::timed-out)))

(deftest import-opens-a-chooser-for-ild-and-svg-files-test
  (let [fc (:fx/show-file-chooser (ilda-handle {:event/type :ilda/import :then ilda-then}))]
    (is (= :open (:mode fc)))
    (is (= "Import an ILDA or SVG file" (:title fc)))
    (is (= [{:description "ILDA or SVG files (.ild, .svg)" :extensions ["*.ild" "*.ILD" "*.svg" "*.SVG"]}]
           (:extension-filters fc)))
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

(deftest an-import-for-a-document-that-was-replaced-changes-nothing-test
  (let [opened (fn [id] (assoc-in (domains/build-initial-state) [:project :document-id] id))
        before (opened #uuid "00000000-0000-4000-8000-0000000011e1")
        after (opened #uuid "00000000-0000-4000-8000-0000000011e2")
        handle (fn [state event] (handlers/handle-event (assoc event :state state)))
        chooser (:on-result (:fx/show-file-chooser (handle before {:event/type :ilda/import :then ilda-then})))
        chosen (assoc chooser :file-path "/x/GHOST.ild")
        read-file {:file {:sha "abc" :name "GHOST.ild" :frames 916} :projector 0 :skipped-projectors #{}}]
    (is (nil? (:ilda/read (handle after chosen))) "replaced while the chooser was open: no file is read")
    (doseq [[from asked] {"a chosen file" chosen
                          "a test pattern" {:event/type :ilda/import-built-in :resource "ilda/TEST_12K.ILD" :then ilda-then}}
            :let [reply (:on-result (:ilda/read (handle before asked)))]
            [what answer] {"read" read-file "refused" {:error "GHOST.ild isn't an ILDA file."}}
            :let [answered (merge reply answer)]]
      (testing (str from ", " what)
        (is (not= {:state before} (handle before answered)) "in the same document, it adds or says why")
        (is (= {} (handle after answered)) "in another, nothing, not even a notice")))))

(deftest read-effect-puts-the-file-in-the-store-test
  (let [{:keys [file projector skipped-projectors] :as result} (ilda-read-result "test-resources/ilda-files/GHOST.ild")]
    (is (= {:event/type :ilda/imported :then ilda-then} (select-keys result [:event/type :then])))
    (is (= {:name "GHOST.ild" :frames 916} (select-keys file [:name :frames])))
    (is (= 0 projector))
    (is (= #{} skipped-projectors))
    (is (= "GHOST.ild" (:name (store/entry (:sha file)))))
    (is (= (:sha file) (store/sha-256 (java.nio.file.Files/readAllBytes
                                       (.toPath (java.io.File. "test-resources/ilda-files/GHOST.ild"))))))))

(deftest read-svg-file-admits-an-ild-test
  (let [{:keys [file projector skipped-projectors notes]} (ilda-files/read-file "test-resources/svg/rect.svg")
        entry (store/entry (:sha file))]
    (is (= {:name "rect.svg" :frames 1} (select-keys file [:name :frames])))
    (is (= 0 projector))
    (is (= #{} skipped-projectors))
    (is (= [] notes))
    (is (= "rect.svg" (:name entry)))
    (is (= 288 (count (ilda/frame (:sha file) 0))) "the frame the SVG draws, read back from its .ild")
    (is (= (:sha file) (:sha (:file (ilda-files/read-file "test-resources/svg/rect.svg")))) "the same bytes, the same sha")))

(deftest svg-refusals-test
  (is (= "text-only.svg draws nothing this app can read: 1 text element and 1 image aren't drawn."
         (:error (ilda-files/read-file "test-resources/svg/text-only.svg"))))
  (is (= "laughs.svg isn't an SVG file this app can read: it expands entities past the parser's limit."
         (:error (ilda-files/read-file "test-resources/svg/laughs.svg"))))
  (is (str/starts-with? (:error (ilda-files/read-file "test-resources/svg/none.svg")) "Couldn't read none.svg"))
  (with-redefs [svg/max-bytes 100]
    (is (= "rect.svg is larger than 0 MB, more than an SVG this app reads."
           (:error (ilda-files/read-file "test-resources/svg/rect.svg"))))
    (is (= "rect.svg is larger than 0 MB, more than an SVG this app reads."
           (:error (ilda-files/svg-imported "rect.svg" (byte-array 101))))))
  (is (= {} @@#'store/files) "nothing refused is kept"))

(deftest svg-notes-make-a-warning-test
  (let [file {:sha "abc" :name "club.svg" :frames 1}
        notes [{:note :not-drawn :element "text" :count 1} {:note :dark-drawn-white :count 4}]
        r (ilda-handle {:event/type :ilda/imported :then ilda-then :file file :projector 0 :skipped-projectors #{} :notes notes})]
    (is (= (assoc ilda-then :item-id :ilda :params {:file file}) (:dispatch r)))
    (is (= {:level :warning
            :text "club.svg: 1 text element isn't drawn (convert text to paths in your drawing app). Black parts are drawn white: black is no light on a laser."}
           (select-keys (get-in r [:state :ui :notice]) [:text :level]))))
  (testing "no notes, no notice"
    (is (nil? (get-in (ilda-handle {:event/type :ilda/imported :then ilda-then :file {:sha "abc" :name "a.svg" :frames 1}
                                    :projector 0 :skipped-projectors #{} :notes []})
                      [:state :ui :notice])))))

(deftest read-file-refusals-test
  (is (= "EARTH.ILD isn't an ILDA file." (:error (ilda-files/read-file "test-resources/ilda-files/EARTH.ILD"))))
  (is (str/starts-with? (:error (ilda-files/read-file "test-resources/ilda-files/none.ild")) "Couldn't read none.ild"))
  (is (str/includes? (:error (ilda-files/read-file "test-resources/ilda-files/none.ild")) "none.ild") "names the file")
  (with-redefs [ilda-files/max-bytes 100]
    (is (str/starts-with? (:error (ilda-files/read-file "test-resources/ilda-files/GHOST.ild")) "GHOST.ild is larger than")))
  (is (= {} @@#'store/files) "nothing refused is kept"))

(defn- ilda-pipeline [state event]
  (let [{:keys [state dispatch] :as fx} (events/handle-event-pipeline (assoc event :state state))]
    (if (map? dispatch)
      (recur state dispatch)
      (assoc fx :state state))))

(deftest import-is-one-undo-step-test
  (let [result (ilda-read-result "test-resources/ilda-files/GHOST.ild")
        s0 (tg/with-cue (domains/build-initial-state) [1 2] {:items []})
        imported (events/handle-event-pipeline (assoc result :state s0))]
    (is (= (pipeline/undo-depth s0) (pipeline/undo-depth (:state imported))) "the import writes nothing itself")
    (let [s1 (:state (ilda-pipeline s0 result))]
      (is (= 1 (- (pipeline/undo-depth s1) (pipeline/undo-depth s0))) "the add it dispatches is one step")
      (is (= "Add Preset" (history/undo-label (:history s1))))
      (is (= [:ilda] (mapv :preset-id (get-in s1 (tg/cue-path s1 [1 2] :items))))))))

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
            s (:state (ilda-pipeline (tg/with-cue (domains/build-initial-state) [1 2] {:items []}) result))]
        (is (= ["TEST_12K.ILD"] (mapv #(get-in % [:params :file :name]) (get-in s (tg/cue-path s [1 2] :items)))))))))

(defn- export-state []
  (assoc-in (rig-shows/open-show "item-zones") [:timing :bpm] 120.0))

(defn- export-step [state event]
  (handlers/handle-event (assoc event :state state)))

(defn- export-dialog [r]
  (get-in r [:state :ui :dialogs :ilda-export]))

(deftest export-opens-the-dialog-on-the-cue-test
  (let [s (export-state)
        r (export-step s {:event/type :ilda/export :key (tg/ck 0 0)})]
    (is (= {:open? true :key (tg/ck 0 0) :title "Item beats the cue" :lasers [:p1 :p2 :p3 :p5] :projector :p1 :format 5 :beats 4.0}
           (export-dialog r))
        "the lasers that are on, left to right; the first chosen")
    (testing "the laser chosen last time, while it is still on"
      (let [s (assoc-in s [:ui :dialogs :ilda-export :projector] :p3)]
        (is (= :p3 (:projector (export-dialog (export-step s {:event/type :ilda/export :key (tg/ck 0 0)})))))
        (is (= :p1 (:projector (export-dialog (export-step (assoc-in s [:projectors :p3 :enabled?] false)
                                                           {:event/type :ilda/export :key (tg/ck 0 0)})))))))
    (testing "no laser on: nothing opens, and the notice says why"
      (let [off (reduce #(assoc-in %1 [:projectors %2 :enabled?] false) s (keys (:projectors s)))
            r (export-step off {:event/type :ilda/export :key (tg/ck 0 0)})]
        (is (false? (:open? (export-dialog r))))
        (is (= :warning (get-in r [:state :ui :notice :level])))))
    (testing "no cue there: nothing"
      (is (= s (:state (export-step s {:event/type :ilda/export :key (tg/ck 9 9)})))))))

(deftest export-set-takes-only-what-export-can-write-test
  (let [s (:state (export-step (export-state) {:event/type :ilda/export :key (tg/ck 0 0)}))
        set-to (fn [field value] (get (export-dialog (export-step s {:event/type :ilda/export-set :field field :value value})) field))]
    (is (= 1 (set-to :format 1)))
    (is (= 5 (set-to :format 4)) "format 4 isn't written")
    (is (= :p2 (set-to :projector :p2)))
    (is (= :p1 (set-to :projector :p4)) "a laser that's off isn't chosen")
    (is (= 8.0 (set-to :beats 8)))
    (doseq [bad [##NaN ##Inf "8" 0.1 5000.0 nil]]
      (is (= 4.0 (set-to :beats bad)) (str (pr-str bad) " is refused")))))

(deftest export-save-opens-a-save-chooser-test
  (let [s (:state (export-step (export-state) {:event/type :ilda/export :key (tg/ck 0 0)}))
        fc (:fx/show-file-chooser (export-step s {:event/type :ilda/export-save}))]
    (is (= :save (:mode fc)))
    (is (= "Item beats the cue.ild" (:initial-file-name fc)) "the cue's name")
    (is (= {:event/type :ilda/export-chosen} (:on-result fc)))))

(defn- ilda-write-result [request]
  (let [p (promise)]
    (@#'events/effect-ilda-write request #(deliver p %))
    (deref p 60000 ::timed-out)))

(deftest export-chain-test
  (let [dir (test-files/temp-dir! "ilda-export")
        s (:state (export-step (export-state) {:event/type :ilda/export :key (tg/ck 0 0)}))
        s (:state (export-step s {:event/type :ilda/export-set :field :projector :value :p2}))
        s (:state (export-step s {:event/type :ilda/export-set :field :beats :value 2.0}))
        chosen (export-step s {:event/type :ilda/export-chosen :file-path (str dir "/zones")})
        {:keys [path export on-result] :as write} (:ilda/write chosen)]
    (is (= (str dir "/zones.ild") path) ".ild added")
    (is (= {:key (tg/ck 0 0) :projector :p2 :format 5 :beats 2.0 :name "Item beats the cue"} export))
    (is (= {:event/type :ilda/exported} on-result))
    (is (false? (:open? (export-dialog chosen))) "the dialog closes")
    (is (= :info (get-in chosen [:state :ui :notice :level])))
    (let [result (ilda-write-result write)
          data (java.nio.file.Files/readAllBytes (.toPath (java.io.File. ^String path)))]
      (is (= {:event/type :ilda/exported :path path} result))
      (is (= 30 (count (:frames (ilda/index data)))) "2 beats at 120 BPM, 30 frames a second")
      (is (= {:text "Exported zones.ild." :level :info}
             (select-keys (get-in (export-step s result) [:state :ui :notice]) [:text :level]))))
    (testing "a name that ends .ild in any case keeps it"
      (is (= (str dir "/Z.ILD") (get-in (export-step s {:event/type :ilda/export-chosen :file-path (str dir "/Z.ILD")}) [:ilda/write :path]))))
    (testing "a cancelled chooser writes nothing"
      (is (not (contains? (export-step s {:event/type :ilda/export-chosen :file-path nil}) :ilda/write))))
    (testing "a laser turned off meanwhile writes nothing and says why"
      (let [r (export-step (assoc-in s [:projectors :p2 :enabled?] false) {:event/type :ilda/export-chosen :file-path (str dir "/x")})]
        (is (not (contains? r :ilda/write)))
        (is (= :error (get-in r [:state :ui :notice :level])))))
    (testing "a write error says why"
      (let [missing (str dir "/no/such/folder/x.ild")
            result (ilda-write-result (assoc write :path missing))]
        (is (str/starts-with? (:error result) "Couldn't write x.ild: "))
        (is (= :error (get-in (export-step s result) [:state :ui :notice :level])))))
    (testing "too many frames: the sentence the export gives"
      (let [result (ilda-write-result (-> write
                                          (assoc :path (str dir "/long.ild"))
                                          (assoc-in [:export :beats] 4096.0)
                                          (assoc-in [:state :timing :bpm] 30.0)))]
        (is (= "245760 frames are more than an ILDA file holds (65535)." (:error result)))
        (is (not (.exists (java.io.File. (str dir "/long.ild")))))))
    (test-files/delete-tree! dir)))

(defn- exported-notice
  [saved path]
  (let [s (-> (export-state)
              (assoc-in [:chains :projector-effects :p2] saved)
              (export-step {:event/type :ilda/export :key (tg/ck 0 0)}) :state
              (export-step {:event/type :ilda/export-set :field :projector :value :p2}) :state)
        notice #(select-keys (get-in (state/get-raw-state) [:ui :notice]) [:text :level])]
    (state/init-state! s)
    (events/event-handler {:event/type :ilda/export-chosen :file-path path})
    (events/flush!)
    (dac/wait-for! #(not (str/starts-with? (:text (notice)) "Exporting")) 60000)
    (events/flush!)
    (notice)))

(deftest an-export-says-why-it-is-dark-through-the-pipeline-test
  (let [dir (test-files/temp-dir! "ilda-export-dark")
        pin {:id #uuid "00000000-0000-0000-0000-0000000000e2" :effect-id :corner-pin :enabled? true :params {:tl-x -0.9}}
        before (state/get-raw-state)]
    (try
      (is (= {:text "Exported lit.ild." :level :info} (exported-notice {:items [pin]} (str dir "/lit.ild"))) "a working calibration")
      (is (= {:text "Exported none.ild." :level :info} (exported-notice nil (str dir "/none.ild"))) "none")
      (is (= {:text (str "Exported dark.ild, but every frame in it is dark. The laser's error: "
                         "Its calibration failed at Corner Pin, so it stays dark.")
              :level :warning}
             (exported-notice {:items [(assoc-in pin [:params :tl-x] "-0.9")]} (str dir "/dark.ild"))))
      (is (= #{"lit.ild" "none.ild" "dark.ild"} (set (.list (java.io.File. (str dir))))) "each file is written")
      (finally
        (state/init-state! before)
        (test-files/delete-tree! dir)))))

(deftest export-title-test
  (let [s (export-state)]
    (is (= "Item beats the cue" (ilda-handlers/export-title s (tg/ck 0 0))) "a named cell's name")
    (is (= "B3" (ilda-handlers/export-title (tg/with-cue s [2 1] {:items []}) (tg/ck 2 1))) "an unnamed cell's label")
    (let [id #uuid "00000000-0000-4000-8000-0000000011dd"]
      (is (= "Intro" (ilda-handlers/export-title (assoc-in s [:chains :shows id] {:name "Intro" :items []}) [:show id])) "a show's name"))))

(deftest write-file-is-whole-or-nothing-test
  (let [dir (test-files/temp-dir! "ilda-write")
        path (str dir "/out.ild")
        listing #(set (map (fn [^java.io.File f] (.getName f)) (.listFiles ^java.io.File dir)))]
    (try
      (is (= path (ilda-files/write-file! path (fn [write!] (write! (byte-array [1 2])) (write! (byte-array [3]))))))
      (is (= [1 2 3] (vec (java.nio.file.Files/readAllBytes (.toPath (java.io.File. ^String path))))) "each piece, in order")
      (is (= #{"out.ild"} (listing)) "nothing else left in the folder")
      (testing "a write that fails part way leaves the file it would replace as it was, and nothing else"
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"boom"
                              (ilda-files/write-file! path (fn [write!] (write! (byte-array [9 9])) (throw (ex-info "boom" {}))))))
        (is (= [1 2 3] (vec (java.nio.file.Files/readAllBytes (.toPath (java.io.File. ^String path))))))
        (is (= #{"out.ild"} (listing))))
      (testing "what a failed write says"
        (is (= {:error "245760 frames are more than an ILDA file holds (65535)."}
               (ilda-files/write-failure path (ex-info "245760 frames are more than an ILDA file holds (65535)." {}))))
        (is (= {:error "Couldn't write out.ild: disk full."} (ilda-files/write-failure path (java.io.IOException. "disk full")))))
      (is (= "out.ild" (ilda-files/file-name path)))
      (finally
        (test-files/delete-tree! dir)))))
