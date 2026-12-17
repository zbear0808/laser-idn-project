(ns laser-show.rekordbox-import-subs-test
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.subs.rekordbox :as rekordbox-subs]))

(def u #uuid "00000000-0000-0000-0000-0000000000a1")
(def v #uuid "00000000-0000-0000-0000-0000000000a2")

(def library
  {:source {:kind :usb :path "/Volumes/DJ"}
   :tracks {"a" {:title "Strobe (Original Mix)" :artist "deadmau5" :bpm 128.0 :duration-ms 637000}
            "b" {:title "Glue" :artist "Bicep" :bpm 130.0 :duration-ms 269400}}
   :playlists [{:id 3 :name "Gigs" :folder? true
                :children [{:id 12 :name "Friday" :folder? false :tracks ["a" "b"]}]}
               {:id 4 :name "Warm up" :folder? false :tracks []}]
   :histories [{:id 1 :name "HISTORY 001" :tracks ["b"]}]})

(def a-show
  {:name "Strobe" :editor-type :timeline :items [] :tracks [] :timeline/tempo-bpm 126.0 :timeline/length 1200.0})

(defn- context [dialog shows]
  (fx/create-context (-> (domains/build-initial-state)
                         (assoc-in [:chains :shows] shows)
                         (update-in [:ui :dialogs :rekordbox-import] merge dialog))
                     state/cache-factory))

(def rows
  [{:index 0 :track-key "a" :track (get-in library [:tracks "a"])
    :match {:status :matched :show-id u :by :isrc} :choice {:show-id u}}
   {:index 1 :track-key "b" :track (get-in library [:tracks "b"])
    :match {:status :ambiguous :by :name :candidates [u v]} :choice nil}])

(deftest playlists-flattened-with-history-test
  (is (= [{:id 3 :name "Gigs" :depth 0 :folder? true :count 0 :selected? false}
          {:id 12 :name "Friday" :depth 1 :folder? false :count 2 :selected? true}
          {:id 4 :name "Warm up" :depth 0 :folder? false :count 0 :selected? false}
          {:id :laser-show.subs.rekordbox/history :name "History" :depth 0 :folder? true :heading? true}
          {:id [:history 1] :name "HISTORY 001" :depth 1 :folder? false :count 1 :selected? false}]
         (fx/sub-ctx (context {:open? true :library library :playlist-id 12} {}) rekordbox-subs/rekordbox-import-playlists)))
  (is (= [] (fx/sub-ctx (context {:open? true} {}) rekordbox-subs/rekordbox-import-playlists)) "nothing read yet"))

(deftest rows-view-test
  (let [ctx (context {:open? true :library library :playlist-id 12 :rows rows} {u a-show v (assoc a-show :name "Strobe 2")})
        [r0 r1] (fx/sub-ctx ctx rekordbox-subs/rekordbox-import-rows)]
    (is (= ["128.00" "10:37" "Matched by ISRC" :matched] [(:bpm r0) (:length r0) (get-in r0 [:status :text]) (get-in r0 [:status :kind])]))
    (is (= {:choice {:show-id u} :name "Strobe"} (:selected r0)))
    (is (= {:show-bpm 126.0 :track-bpm 128.0} (:tempo r0)) "RK-6: the difference is shown")
    (is (= "01:00:00:00" (get-in r0 [:sync :text])))
    (testing "an ambiguous row: no pick, and no show another row has"
      (is (nil? (:selected r1)))
      (is (= ["Strobe 2" "New show" "Skip"] (mapv :name (:options r1))))
      (is (= "Ambiguous" (get-in r1 [:status :text])))
      (is (= "—" (get-in r1 [:sync :text]))))
    (is (= {:text "1 matched · 0 new · 1 skipped" :can-apply? true :offsets? true}
           (fx/sub-ctx ctx rekordbox-subs/rekordbox-import-summary))))
  (testing "a new show's start, before it exists"
    (let [ctx (context {:open? true :rows [(assoc (first rows) :choice :new)]} {})
          [r0] (fx/sub-ctx ctx rekordbox-subs/rekordbox-import-rows)]
      (is (= "Matched by ISRC" (get-in r0 [:status :text])) "the match decides the chip, not the choice")
      (is (= "01:00:00:00" (get-in r0 [:sync :text])))))
  (testing "a refusal is the row's sync text"
    (let [ctx (context {:open? true :rows [(update-in (first rows) [:track] dissoc :bpm)]}
                       {u (dissoc a-show :timeline/tempo-bpm)})
          [r0] (fx/sub-ctx ctx rekordbox-subs/rekordbox-import-rows)]
      (is (= {:text "Needs a BPM." :refused? true} (:sync r0)))))
  (testing "a BPM or length that isn't finite shows as none"
    (let [bad-row (fn [track] (assoc (first rows) :track track))
          ctx (context {:open? true :rows [(bad-row {:title "x" :bpm ##Inf :duration-ms ##Inf})
                                           (assoc (bad-row {:title "y" :bpm ##NaN :duration-ms ##NaN}) :index 1)]}
                       {u a-show})]
      (is (= [[nil nil] [nil nil]] (mapv (juxt :bpm :length) (fx/sub-ctx ctx rekordbox-subs/rekordbox-import-rows))))))
  (testing "follow the CDJs"
    (let [ctx (context {:open? true :rows rows :timecode {:scheme :djlink}} {u a-show})
          [r0] (fx/sub-ctx ctx rekordbox-subs/rekordbox-import-rows)]
      (is (= "CDJ" (get-in r0 [:sync :text]))))))
