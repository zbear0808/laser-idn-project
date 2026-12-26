(ns laser-show.output.exporter-test
  "The exporter registry: what makes an exporter valid, one per id, and the copy
   without its fn that app state holds."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.output.exporter :as exporter]))

(def ^:private good
  {:id :acme/points :name "Points" :extension "txt" :kinds #{:cue} :fields [] :export! (fn [_ _])})

(deftest validate-test
  (is (= [] (exporter/validate good)))
  (is (= [] (exporter/validate (assoc good :max-points 8192 :kinds #{:cue :show :page :effects}))))
  (is (= ["an exporter must be a map"] (exporter/validate :x)))
  (is (= ["missing :kinds" "missing :export!"] (exporter/validate (dissoc good :kinds :export!))))
  (doseq [[k bad problem] [[:id :points ":id must be a qualified keyword"]
                           [:name " " ":name must be text"]
                           [:extension ".txt" ":extension must be 1 to 16 letters and digits"]
                           [:kinds #{} ":kinds must be a set of :cue :show :page :effects"]
                           [:kinds #{:laser} ":kinds must be a set of :cue :show :page :effects"]
                           [:kinds [:cue] ":kinds must be a set of :cue :show :page :effects"]
                           [:fields {} ":fields must be a vector of field specs"]
                           [:max-points 0 ":max-points must be a whole number from 1 to 65535"]
                           [:max-points 65536 ":max-points must be a whole number from 1 to 65535"]
                           [:export! :x ":export! must be a function"]]]
    (is (= [problem] (exporter/validate (assoc good k bad))) (str k " " (pr-str bad)))))

(deftest register-test
  (try
    (exporter/register! good)
    (is (= good (exporter/lookup :acme/points)))
    (is (= {:id :acme/points :name "Points" :extension "txt" :kinds #{:cue} :fields [] :addon nil}
           (get (exporter/descriptors) :acme/points)))
    (testing "an id is taken once"
      (is (= ["Exporter id :acme/points is already taken"]
             (:problems (ex-data (is (thrown? clojure.lang.ExceptionInfo (exporter/register! good))))))))
    (finally (exporter/unregister! :acme/points)))
  (is (nil? (exporter/lookup :acme/points))))
