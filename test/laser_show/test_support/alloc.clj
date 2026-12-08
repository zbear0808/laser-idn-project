(ns laser-show.test-support.alloc
  "Bytes the current thread allocates, for tests that count allocations (a
   count, not a timing)."
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(defn counts-allocations?
  "Whether this JVM counts the bytes each thread allocates."
  []
  (let [mx (ManagementFactory/getThreadMXBean)]
    (and (instance? ThreadMXBean mx) (.isThreadAllocatedMemorySupported ^ThreadMXBean mx))))

(defn allocated-bytes
  "The bytes the current thread has allocated so far."
  ^long []
  (.getCurrentThreadAllocatedBytes ^ThreadMXBean (ManagementFactory/getThreadMXBean)))
