(ns laser-show.events.export-handlers-test
  "The Export dialog's events, from opening on a cue to the notice after the write
   (what is written is services.export-test's)."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.effects.files :as file-effects]
            [laser-show.events.handlers :as handlers]
            [laser-show.output.exporter :as exporter]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.rig-shows :as rig-shows]))

(def ^:private points
  {:id :acme/points :name "Points" :extension "Txt" :kinds #{:cue :show :page}
   :fields [{:key :size :label "Size" :type :int :min 1 :max 9 :default 3}]
   :export! (fn [{:keys [config frame-count]} write!] (write! (.getBytes (str (:size config) " " frame-count))) nil)})

(defn- state []
  (-> (rig-shows/open-show "item-zones")
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:backend :output :exporters] {:acme/points (dissoc points :export!)})))

(defn- step [state event]
  (handlers/handle-event (assoc event :state state)))

(defn- dialog [r] (get-in r [:state :ui :dialogs :export]))

(defn- notice [r] (select-keys (get-in r [:state :ui :notice]) [:text :level]))

(def ^:private open-cue {:event/type :export/open :exporter :acme/points :kind :cue :key (tg/ck 0 0)})

(defn- opened [] (:state (step (state) open-cue)))

(deftest open-test
  (is (= {:open? true :exporter :acme/points :kind :cue :key (tg/ck 0 0) :title "Item beats the cue"
          :beats 4.0 :fps 30.0 :inputs {:size 3}}
         (dialog (step (state) open-cue))))
  (testing "effects are sampled more finely than a picture is drawn"
    (let [s (-> (state)
                (assoc-in [:backend :output :exporters :acme/points :kinds] #{:effects})
                (tg/with-fx [0 0] {:name "Turn" :active? false
                                   :items [{:type :effect :id #uuid "00000000-0000-0000-0000-0000000000e8" :effect-id :rotation
                                            :enabled? true :params {:angle 45.0}}]}))]
      (is (= ["Turn" 120.0] ((juxt :title :fps) (dialog (step s (assoc open-cue :kind :effects :key (tg/fxk [0 0])))))))))
  (let [s (state)]
    (doseq [[why change] {"no such cue" {:key (tg/ck 9 9)} "an exporter that's gone" {:exporter :acme/gone}
                          "a kind it doesn't take" {:kind :effects :key (tg/fxk [0 0])}}]
      (is (= s (:state (step s (merge open-cue change)))) why))))

(deftest set-test
  (let [set-to (fn [field value] (get (dialog (step (opened) {:event/type :export/set :field field :value value})) field))]
    (is (= 8.0 (set-to :beats 8)))
    (is (= 60.0 (set-to :fps 60)))
    (doseq [bad [##NaN ##Inf "8" nil 0.0 1e9]]
      (is (= [4.0 30.0] [(set-to :beats bad) (set-to :fps bad)]) (pr-str bad)))
    (is (= :cue (set-to :kind 5.0)) "only those two")
    (is (= "7" (get-in (dialog (step (opened) {:event/type :export/set-field :key :size :value "7"})) [:inputs :size])))))

(deftest save-asks-where-test
  (is (= {:title "Export Item beats the cue" :mode :save :initial-directory (System/getProperty "user.home")
          :initial-file-name "Item beats the cue.Txt"
          :extension-filters [{:description "Points (.Txt)" :extensions ["*.Txt" "*.txt" "*.TXT"]}]
          :on-result {:event/type :export/chosen}}
         (:fx/show-file-chooser (step (opened) {:event/type :export/save}))))
  (let [id #uuid "00000000-0000-4000-8000-00000000e4b0"
        s (-> (state)
              (assoc-in [:chains :shows id] {:editor-type :timeline :name "Intro" :tracks [] :items [] :timeline/length 16.0})
              (step {:event/type :export/open :exporter :acme/points :kind :show :key [:show id]})
              :state)]
    (is (= 16.0 (get-in s [:ui :dialogs :export :beats])) "the show's length")
    (is (= [:directory "Choose where Intro's folder goes"] ((juxt :mode :title) (:fx/show-file-chooser (step s {:event/type :export/save})))))))

(deftest chosen-writes-what-is-still-there-test
  (let [chosen {:event/type :export/chosen :file-path "/tmp/a"}
        r (step (opened) chosen)]
    (is (= {:path "/tmp/a.Txt" :exporter :acme/points
            :export {:kind :cue :key (tg/ck 0 0) :beats 4.0 :fps 30.0 :config {:size 3}}
            :on-result {:event/type :export/done}}
           (dissoc (:export/write r) :state)))
    (is (false? (:open? (dialog r))))
    (is (= "/tmp/a.TXT" (get-in (step (opened) (assoc chosen :file-path "/tmp/a.TXT")) [:export/write :path])))
    (is (not (contains? (step (opened) (assoc chosen :file-path nil)) :export/write)))
    (doseq [[why s] {"the add-on gone" (assoc-in (opened) [:backend :output :exporters] {})
                     "the cue gone" (assoc-in (opened) [:ui :dialogs :export :key] (tg/ck 9 9))
                     "a bad field" (assoc-in (opened) [:ui :dialogs :export :inputs :size] "12")}]
      (let [r (step s chosen)]
        (is (not (contains? r :export/write)) why)
        (is (= :error (:level (notice r))) why)))))

(deftest done-says-what-happened-test
  (doseq [[result text level] [[{:path "/x/a.txt"} "Exported a.txt." :info]
                               [{:path "/x/Intro" :files 2} "Exported Intro: 2 files." :info]
                               [{:path "/x/Intro" :files 1} "Exported Intro: 1 file." :info]
                               [{:path "/x/a.txt" :warning "Clip is left out."} "Exported a.txt. Clip is left out." :warning]
                               [{:error "Too long."} "Too long." :error]]]
    (is (= {:text text :level level} (notice (step (state) (assoc result :event/type :export/done)))))))

(defn- write-result [request]
  (let [p (promise)]
    (file-effects/effect-export-write request #(deliver p %))
    (deref p 60000 ::timed-out)))

(deftest write-effect-test
  (let [dir (test-files/temp-dir! "export-effect")
        request (:export/write (step (opened) {:event/type :export/chosen :file-path (str (io/file dir "a"))}))]
    (try
      (is (= "The add-on that exports this is gone: nothing was written." (:error (write-result request))))
      (exporter/register! points)
      (testing "it writes and answers"
        (is (= {:event/type :export/done :path (str (io/file dir "a.Txt"))} (write-result request)))
        (is (= "3 60" (slurp (io/file dir "a.Txt")))))
      (finally
        (exporter/unregister! :acme/points)
        (test-files/delete-tree! dir)))))
