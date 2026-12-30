(ns laser-show.common.process-priority.windows
  "Windows: the whole process above normal, its power throttling refused."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.process-priority.ffi :as ffi])
  (:import [java.lang.foreign Arena SymbolLookup]))

(def ^:private ^:const ABOVE_NORMAL_PRIORITY_CLASS 0x8000)
(def ^:private ^:const ProcessPowerThrottling 4)
(def ^:private ^:const POWER_THROTTLING_VERSION 1)
(def ^:private ^:const THROTTLE_EXECUTION_SPEED 1)
(def ^:private ^:const THROTTLE_IGNORE_TIMER_RESOLUTION 4)

(defn- windows-api
  [^Arena arena]
  (let [kernel32 (SymbolLookup/libraryLookup "kernel32" arena)
        process ((ffi/native-call kernel32 "GetCurrentProcess" ffi/pointer []))
        set-class (ffi/native-call kernel32 "SetPriorityClass" ffi/int32 [ffi/pointer ffi/int32])
        get-class (ffi/native-call kernel32 "GetPriorityClass" ffi/int32 [ffi/pointer])
        set-information (ffi/native-call kernel32 "SetProcessInformation" ffi/int32 [ffi/pointer ffi/int32 ffi/pointer ffi/int32])]
    {:raise! #(not (zero? (int (set-class process (int ABOVE_NORMAL_PRIORITY_CLASS)))))
     :raised? #(= ABOVE_NORMAL_PRIORITY_CLASS (int (get-class process)))
     :refuse-throttling! (fn []
                           (let [state (.allocateFrom arena ffi/int32
                                                      (int-array [POWER_THROTTLING_VERSION
                                                                  (bit-or THROTTLE_EXECUTION_SPEED THROTTLE_IGNORE_TIMER_RESOLUTION)
                                                                  0]))]
                             (not (zero? (int (set-information process (int ProcessPowerThrottling)
                                                               state (int (.byteSize state))))))))}))

(defn- raise!
  []
  (with-open [arena (Arena/ofConfined)]
    (let [{:keys [raise! raised? refuse-throttling!]} (windows-api arena)
          result {:raised? (and (raise!) (raised?))
                  :unthrottled? (refuse-throttling!)}]
      (if (every? true? (vals result))
        (log/info "Windows priority: above normal, power throttling refused")
        (log/warn "Windows priority: not all of it was granted" result))
      result)))

(defn system
  "What process-priority runs on Windows."
  [_]
  {:raise! raise!})
