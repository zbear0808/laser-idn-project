(ns laser-show.state.document-paths-test
  "What a show and the rig are, path by path: the project zip's mapping, the
   undo document's roots and what it takes of each, the rig file's paths,
   and which edits are undoable and which unsaved. Held as literals, so a
   change to any of them is a change to this file."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.rig-file :as rig-file]
            [laser-show.test-support.grid :as tg]))

(deftest project-zip-mapping-test
  (is (= {:project-metadata
          {:paths [{:path [:config] :owner :show :merge-defaults? true
                    :keys [:preview :input :cue :default-target :vibes]}
                   {:path [:timing] :owner :show :keys [:bpm]}
                   {:path [:grid] :owner :show :keys [:column-targets :one-at-a-time :cues :effects]}]}
          :hardware
          {:paths [{:path [:projectors] :owner :rig}
                   {:path [:virtual-projectors] :owner :rig}
                   {:path [:zone-groups] :owner :show}
                   {:path [:rig] :owner :rig :merge-defaults? true}]}
          :content
          {:paths [{:path [:chains :cue-chains] :owner :show}
                   {:path [:chains :shows] :owner :show}
                   {:path [:chains :effect-chains] :owner :show}
                   {:path [:chains :projector-effects] :owner :rig}]}
          :settings
          {:paths [{:path [:config] :owner :machine :merge-defaults? true
                    :keys [:window :midi :osc :djlink :timecode :places :link :gamepad :keyboard :output :tempo-source]}]}}
         persistent/persistent-state-mapping)))

(deftest rig-file-paths-test
  (is (= [[:projectors] [:virtual-projectors] [:rig] [:chains :projector-effects]]
         rig-file/rig-paths)))

(def ^:private every-root
  {:config {:vibes {:order [:v1]} :preview {:on? true} :osc {:port 9001} :extra 1}
   :timing {:bpm 128.0 :beat-index 3}
   :grid {:column-targets {0 :left} :one-at-a-time #{2} :cues {[0 0] (tg/cid 0 0)} :effects {[0 3] (tg/fid 0 3)} :selected-cell [1 1]}
   :projectors {:p {:name "P"}}
   :virtual-projectors {:v {:name "V"}}
   :zone-groups {:g {:name "G"}}
   :rig {:order [:p]}
   :chains {:cue-chains {(tg/cid 0 0) {:items [{:preset-id :circle}]}} :shows {}
            :effect-chains {(tg/fid 0 3) {:items [{:effect-id :scale}] :active? true}} :projector-effects {} :other {:x 1}}
   :playback {:active-cues {}}})

(deftest undo-document-test
  (testing "what the undo document takes of each root"
    (is (= {:config {:preview {:on? true} :input nil :cue nil :default-target nil :vibes {:order [:v1]}}
            :timing {:bpm 128.0}
            :grid {:column-targets {0 :left} :one-at-a-time #{2} :cues {[0 0] (tg/cid 0 0)} :effects {[0 3] (tg/fid 0 3)}}
            :projectors {:p {:name "P"}}
            :virtual-projectors {:v {:name "V"}}
            :zone-groups {:g {:name "G"}}
            :rig {:order [:p]}
            :chains {:cue-chains {(tg/cid 0 0) {:items [{:preset-id :circle}]}} :shows {}
                     :effect-chains {(tg/fid 0 3) {:items [{:effect-id :scale}] :active? true}} :projector-effects {} :other {:x 1}}}
           (history/extract-document-state every-root)))
    (is (= {:config {:preview nil :input nil :cue nil :default-target nil :vibes nil}
            :timing {:bpm nil} :grid {:column-targets nil :one-at-a-time nil :cues nil :effects nil}
            :projectors nil :virtual-projectors nil :zone-groups nil :rig nil
            :chains nil}
           (history/extract-document-state {}))
        "a root that isn't there is nil, a key that isn't there too"))
  (testing "the document's roots: a change elsewhere takes the fast path"
    (doseq [[root in?] {:config true :timing true :grid true :projectors true :virtual-projectors true
                        :zone-groups true :rig true :chains true
                        :playback false :ui false}]
      (is (= (not in?) (history/document-roots-identical? every-root (assoc every-root root {:new 1})))
          (str root)))))

(deftest undoable-and-unsaved-test
  (let [s (-> (domains/build-initial-state)
              (assoc-in [:projectors :p] {:name "P"})
              (tg/with-fx [0 0] {:items [{:effect-id :scale :id 1 :collapsed? false
                                         :keyframe-modulator {:enabled? true :keyframes []}}]
                                :active? false})
              (assoc-in [:chains :shows :s0] {:editor-type :timeline :tracks [{:id :t0 :type :track :muted? false}] :items []}))
        doc history/extract-document-state]
    (doseq [[path v undoable? unsaved?]
            [[[:config :vibes :order] [:v9] true true]
             [[:config :input :trigger-map] {{:note 1} {:type :trigger-cue}} true true]
             [[:config :preview :on?] false false true]
             [[:config :window :width] 10 false false]
             [[:config :osc :port] 9001 false false]
             [[:config :djlink :enabled?] true false false]
             [[:timing :bpm] 99.0 false false]
             [[:grid :column-targets] {0 :left} true true]
             [[:grid :one-at-a-time] #{2} true true]
             [[:projectors :p :name] "Q" true false]
             [[:virtual-projectors :v] {:name "V"} true false]
             [[:zone-groups :g] {:name "G"} true true]
             [[:rig :middle] :both true false]
             [[:chains :cue-chains (tg/cid 0 0)] {:items []} true true]
             [[:chains :shows :s] {:tracks []} true true]
             [[:chains :shows :s0 :tracks 0 :muted?] true false false]
             [[:chains :effect-chains (tg/fid 0 0) :active?] true false false]
             [[:chains :effect-chains (tg/fid 0 0) :items 0 :collapsed?] true false false]
             [[:chains :effect-chains (tg/fid 0 0) :items 0 :keyframe-modulator :enabled?] false true true]
             [[:chains :effect-chains (tg/fid 0 1)] {:items []} true true]
             [[:chains :projector-effects :p] {:items []} true false]]]
      (let [edited (assoc-in s path v)]
        (is (= [undoable? unsaved?]
               [(boolean (history/undoable-changed? (doc s) (doc edited)))
                (history/persisted-changed? (doc s) (doc edited))])
            (pr-str path))
        (is (= (get-in (if undoable? s edited) path)
               (get-in (history/restore-document edited (doc s)) path))
            (str (pr-str path) ": Undo brings back an undoable path only"))))))
