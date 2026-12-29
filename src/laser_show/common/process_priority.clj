(ns laser-show.common.process-priority
  "This process's standing with the Windows scheduler, so another program's
   burst of work, or a hidden window, doesn't hold up the lasers' frames.
   Needs no admin rights. Other systems are left alone."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.app-dirs :as app-dirs])
  (:import [java.lang.foreign Arena FunctionDescriptor Linker Linker$Option MemoryLayout MemorySegment
            SymbolLookup ValueLayout ValueLayout$OfInt]
           [java.lang.invoke MethodHandle]))

;; Win32 processthreadsapi.h: priority classes, PROCESS_INFORMATION_CLASS and PROCESS_POWER_THROTTLING_STATE
(def ^:private ^:const ABOVE_NORMAL_PRIORITY_CLASS 0x8000)
(def ^:private ^:const ProcessPowerThrottling 4)
(def ^:private ^:const POWER_THROTTLING_VERSION 1)
(def ^:private ^:const THROTTLE_EXECUTION_SPEED 1)
(def ^:private ^:const THROTTLE_IGNORE_TIMER_RESOLUTION 4)

(def ^:private ^ValueLayout$OfInt int32 ValueLayout/JAVA_INT)
(def ^:private pointer ValueLayout/ADDRESS)

(defn- native-call
  [^SymbolLookup library fn-name result args]
  (let [^MethodHandle handle (.downcallHandle (Linker/nativeLinker)
                                              ^MemorySegment (.get (.find library fn-name))
                                              (FunctionDescriptor/of result (into-array MemoryLayout args))
                                              (make-array Linker$Option 0))]
    (fn [& xs]
      (.invokeWithArguments handle ^objects (object-array xs)))))

(defn- windows-api
  [^Arena arena]
  (let [kernel32 (SymbolLookup/libraryLookup "kernel32" arena)
        process ((native-call kernel32 "GetCurrentProcess" pointer []))
        set-class (native-call kernel32 "SetPriorityClass" int32 [pointer int32])
        get-class (native-call kernel32 "GetPriorityClass" int32 [pointer])
        set-information (native-call kernel32 "SetProcessInformation" int32 [pointer int32 pointer int32])]
    {:raise! #(not (zero? (int (set-class process (int ABOVE_NORMAL_PRIORITY_CLASS)))))
     :raised? #(= ABOVE_NORMAL_PRIORITY_CLASS (int (get-class process)))
     :refuse-throttling! (fn []
                           (let [state (.allocateFrom arena int32
                                                      (int-array [POWER_THROTTLING_VERSION
                                                                  (bit-or THROTTLE_EXECUTION_SPEED THROTTLE_IGNORE_TIMER_RESOLUTION)
                                                                  0]))]
                             (not (zero? (int (set-information process (int ProcessPowerThrottling)
                                                               state (int (.byteSize state))))))))}))

(defn raise!
  "On Windows, puts the whole process (so E-STOP and the compiler too, not only the senders)
   above other programs, its timers exact with the window hidden. {:raised? :unthrottled?},
   or nil on another system or when Windows can't be asked. Logs which."
  []
  (when (= :windows (:os (app-dirs/platform)))
    (try
      (with-open [arena (Arena/ofConfined)]
        (let [{:keys [raise! raised? refuse-throttling!]} (windows-api arena)
              result {:raised? (and (raise!) (raised?))
                      :unthrottled? (refuse-throttling!)}]
          (if (every? true? (vals result))
            (log/info "Windows priority: above normal, power throttling refused")
            (log/warn "Windows priority: not all of it was granted" result))
          result))
      (catch Throwable t
        (log/warn t "Windows priority: couldn't be set; other programs can hold up the lasers")
        nil))))
