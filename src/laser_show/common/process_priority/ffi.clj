(ns laser-show.common.process-priority.ffi
  "Calls into the system's own libraries, for the process-priority namespaces."
  (:import [java.lang.foreign FunctionDescriptor Linker Linker$Option MemoryLayout MemorySegment SymbolLookup
            ValueLayout ValueLayout$OfInt]
           [java.lang.invoke MethodHandle]))

(def ^{:tag ValueLayout$OfInt} int32
  "A C int."
  ValueLayout/JAVA_INT)

(def pointer
  "A C pointer."
  ValueLayout/ADDRESS)

(defn native-call
  "A fn that calls library's function fn-name, whose result and args have the given layouts."
  [^SymbolLookup library fn-name result args]
  (let [^MethodHandle handle (.downcallHandle (Linker/nativeLinker)
                                              ^MemorySegment (.get (.find library fn-name))
                                              (FunctionDescriptor/of result (into-array MemoryLayout args))
                                              (make-array Linker$Option 0))]
    (fn [& xs]
      (.invokeWithArguments handle ^objects (object-array xs)))))
