(ns laser-show.common.process-priority.linux-walk-test
  "The kernel ends the app when one thread has run 200 ms in the real-time class since it last woke in it, and counts
   on while the class comes and goes. Whatever the threads, the limit and the system do, the manager's passes and the
   watchdog's looks keep every count under that."
  (:require [clojure.test :refer [deftest is]]
            [clojure.tools.logging :as log]
            [laser-show.common.process-priority.linux :as linux]
            [laser-show.test-support.walk :as walk])
  (:import [java.util Random]))

(def ^:private seeds (walk/seeds "LINUX_PRIORITY_FUZZ" [20261230 7 4242]))

(def ^:private ^:const STEPS 4000)
(def ^:private ^:const LOOK_MS 20)
(def ^:private ^:const HANDLER_MS 50)
(def ^:private ^:const KILL_MS 200)

(def ^:private pass! @#'linux/pass!)
(def ^:private watch! @#'linux/watch!)

(def ^:private roles {:watchdog :watchdog :clock :clock :one :sender :two :sender})

(defn- run-a-ms
  [{:keys [limited? handler? nap-clears?] :as kernel} thread]
  (let [{:keys [rt? asleep?]} (get-in kernel [:threads thread])
        kernel (cond-> (update-in kernel [:threads thread :cpu] inc)
                 asleep? (assoc-in [:threads thread :asleep?] false)
                 (and rt? asleep?) (assoc-in [:threads thread :count] 0)
                 rt? (update-in [:threads thread :count] inc))
        ran (get-in kernel [:threads thread :count])]
    (cond
      (not (and rt? limited?)) kernel
      (<= KILL_MS ran) (assoc kernel :killed thread)
      (and handler? (<= HANDLER_MS ran)) (-> kernel
                                             (update :acted inc)
                                             (assoc-in [:threads thread :rt?] false)
                                             (cond-> nap-clears? (assoc-in [:threads thread :count] 0)))
      :else kernel)))

(defn- run-ms
  [kernel thread ms]
  (nth (iterate #(run-a-ms % thread) kernel) ms))

(defn- sleeps
  [kernel thread]
  (-> kernel
      (assoc-in [:threads thread :asleep?] true)
      (update-in [:threads thread :waits] inc)))

(defn- live
  [kernel thread ms]
  (let [{:keys [mode rt?]} (get-in kernel [:threads thread])]
    (case mode
      :stuck (run-ms (if rt? kernel (sleeps kernel thread)) thread ms)
      :heavy (sleeps (run-ms kernel thread (max 1 (dec ms))) thread)
      :light (sleeps (run-ms kernel thread 1) thread)
      :idle kernel)))

(def ^:private new-thread
  {:mode :light :rt? false :asleep? false :count 0 :cpu 0 :waits 0})

(defn- new-kernel
  [limited?]
  {:limited? limited? :handler? false :nap-clears? true :acted 0
   :threads (zipmap (keys roles) (repeat new-thread))})

(defn- system-over
  [!kernel ask-ms]
  (let [grant! (fn [tid _]
                 (swap! !kernel #(-> % (assoc-in [:threads tid :rt?] true) (live tid ask-ms)))
                 (if (get-in @!kernel [:threads tid :rt?]) :granted :refused))]
    {:!state (atom (assoc @#'linux/nobody
                          :after (doto (promise) (deliver :done))
                          :threads (into {} (for [[thread role] roles] [thread (@#'linux/newcomer thread role (name thread))]))))
     :warn-once! (constantly nil)
     :wake-watchdog! (constantly nil)
     :alive? (constantly true)
     :real-time? #(get-in @!kernel [:threads % :rt?])
     :direct! grant!
     :with-rtkit #(% grant!)
     :lower! (fn [tid] (swap! !kernel assoc-in [:threads tid :rt?] false))
     :guard! (fn [_] (swap! !kernel #(assoc % :handler? (:limited? %))) true)
     :guard-acted #(:acted @!kernel)
     :cores (constantly 64)
     :waits #(get-in @!kernel [:threads % :waits])
     :cpu-ns #(* 1000000 (get-in @!kernel [:threads % :cpu]))}))

(defn- random-step
  [^Random rng one-in]
  (let [thread ([:clock :one :two] (.nextInt rng 3))]
    (case (.nextInt rng one-in)
      (0 1 2) [:mode thread ([:stuck :heavy :light :idle] (.nextInt rng 4))]
      3 [:take-away]
      4 [:lose-the-handler]
      5 [:limit]
      6 [:nap-clears? (.nextBoolean rng)]
      (7 8) [:pass]
      9 [:another thread]
      [:look])))

(defn- event
  [kernel [what a b]]
  (case what
    :mode (assoc-in kernel [:threads a :mode] b)
    :take-away (update kernel :threads update-vals #(assoc % :rt? false))
    :lose-the-handler (assoc kernel :handler? false)
    :limit (cond-> kernel (not (:limited? kernel)) (assoc :limited? true :handler? false))
    :another (assoc-in kernel [:threads a] new-thread)
    :nap-clears? (assoc kernel :nap-clears? a)
    kernel))

(defn- replay
  [limited? ask-ms steps]
  (let [!kernel (atom (new-kernel limited?))
        {:keys [!state] :as system} (system-over !kernel ask-ms)]
    (loop [i 0 now 0 passed 0 load nil]
      (cond
        (:killed @!kernel) {:step (dec i) :killed (:killed @!kernel)}
        (= i (count steps)) nil
        :else
        (let [step (nth steps i)
              up? (:up? @!state)
              now (+ now (* 1000000 (if up? LOOK_MS 1000)))
              pass? (or (= [:pass] step) (not up?) (< 1000000000 (- now passed)))]
          (swap! !kernel event step)
          (when (= :another (first step))
            (let [thread (second step)]
              (swap! !state assoc-in [:threads thread] (@#'linux/newcomer thread (roles thread) (name thread)))))
          (doseq [thread [:clock :one :two]]
            (swap! !kernel live thread LOOK_MS))
          (when pass? (pass! system now))
          (recur (inc i) now (if pass? now passed) (watch! system load now)))))))

(deftest no-thread-runs-into-the-kernels-kill-test
  (with-redefs [log/log* (constantly nil)]
    (doseq [seed seeds
            limited? [true false]
            :let [rng (Random. seed)
                  ask-ms (inc (.nextInt rng 5))
                  one-in ([12 40 400 4000] (.nextInt rng 4))
                  steps (into [[:mode :clock :stuck] [:mode :one :heavy] [:nap-clears? (.nextBoolean rng)]]
                              (repeatedly STEPS #(random-step rng one-in)))]]
      (when (replay limited? ask-ms steps)
        (let [{:keys [steps failure]} (walk/shrink steps #(replay limited? ask-ms %))]
          (is (nil? failure) (str "LINUX_PRIORITY_FUZZ_SEED=" seed " limited? " limited? " ask-ms " ask-ms "\n" (pr-str steps))))))
    (is (seq seeds))))
