(ns laser-show.output-watch-test
  "dev/laser_show/output_watch.clj, the app-repl skill's output watcher:
   watch! runs only on an app start-test! mounted, and its frame count
   counts a fragmented frame once. dev/ is on the classpath only with the
   :dev alias, so CI runs this namespace in a :dev step too
   (build-and-test.yml); without it, each test checks only that this JVM
   isn't in dev mode, which would have put dev/ there."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [idn-mock.wire :as wire]
            [laser-show.app :as app]
            [laser-show.dev-config :as dev-config]
            [laser-show.idn.fragmentation :as fragmentation]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.stream :as stream]))

(defn- with-watcher
  "(f) where dev/ is on the classpath."
  [f]
  (if (io/resource "laser_show/output_watch.clj")
    (f)
    (is (not (dev-config/dev-mode?)) "dev mode, but no dev/ on the classpath")))

(defn- refused
  "What (watch!) throws: its message, or :watched if it didn't throw."
  []
  (try ((requiring-resolve 'laser-show.output-watch/watch!))
       :watched
       (catch clojure.lang.ExceptionInfo e (ex-message e))))

(deftest watch-runs-only-in-test-mode-test
  (with-watcher
    (fn []
      (testing "test mode off with an app mounted, as start! leaves it: watch! says why it won't"
        (with-redefs-fn {#'app/*app (atom ::an-app) #'app/test-mode? (constantly false)}
          #(is (= (str "This app wasn't mounted by start-test! (laser-show.app/test-mode? is false):"
                       " watch! runs only on a test-mode app, in a REPL you started (the app-repl skill).")
                  (refused)))))
      (testing "no app at all"
        (with-redefs-fn {#'app/*app (atom nil) #'app/test-mode? (constantly false)}
          #(is (= "No app is mounted. Call (laser-show.app/start-test!) first." (refused)))))
      (testing "test mode, nothing streaming: nothing refuses"
        (with-redefs-fn {#'app/*app (atom ::an-app) #'app/test-mode? (constantly true)}
          #(is (nil? ((requiring-resolve 'laser-show.output-watch/refusal) nil))))))))

(defn- line
  "n points across the middle, the first dark, as the engine sends a lit frame."
  [n]
  (into [[-1.0 0.0 0.0 0.0 0.0]]
        (for [i (range 1 n)] [(- (* 2.0 (/ i (dec n))) 1.0) 0.0 1.0 1.0 1.0])))

(deftest frame-stats-counts-a-fragmented-frame-once-test
  (with-watcher
    (fn []
      (let [buf (stream/create-packet-buffer)
            frame-ns (long (/ 1e9 60))
            ;; [ns message]: a whole frame with the config, a 300-point frame cut
            ;; into a first fragment and sequels at a 576-octet MTU, a whole one
            fragments (fragmentation/frame->fragmented-packets buf (line 300) 0 17666 16666 :target-mtu 576)
            timed (concat [[0 (stream/frame->packet-with-config buf (line 20) 0 1000 16666)]]
                          (map-indexed (fn [i m] [(+ frame-ns i) m]) fragments)
                          [[(* 2 frame-ns) (stream/frame->packet buf (line 40) 0 34332 16666)]])
            datagrams (vec (map-indexed (fn [i [ns m]] {:port 1000 :ns ns
                                                        :bytes (hello/wrap-channel-message m {:sequence (inc i)})})
                                        timed))
            msgs (wire/decode-all datagrams)]
        (is (< 2 (count fragments)) "the 300-point frame is fragmented")
        (is (= [] (wire/check datagrams :commands #{0x40 0x44})) "a stream that keeps the rules")
        (is (= {:frames 3 :points {:min 20 :max 300 :last 40} :fps 60.0}
               ((requiring-resolve 'laser-show.output-watch/frame-stats) msgs))
            "three frames, the fragmented one once, with all its points")))))
