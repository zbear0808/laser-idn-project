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

(def int64
  "A C long, of 64 bits."
  ValueLayout/JAVA_LONG)

(defn- caller
  [^SymbolLookup library fn-name result args options]
  (let [^MethodHandle handle (.downcallHandle (Linker/nativeLinker)
                                              ^MemorySegment (.get (.find library fn-name))
                                              (FunctionDescriptor/of result (into-array MemoryLayout args))
                                              (into-array Linker$Option options))]
    (fn [& xs]
      (.invokeWithArguments handle ^objects (object-array xs)))))

(defn native-call
  "A fn that calls library's function fn-name, whose result and args have the given layouts."
  [library fn-name result args]
  (caller library fn-name result args []))

(defn variadic-call
  "native-call for a C function whose args from index first-variadic on are its variable ones."
  [library fn-name result args first-variadic]
  (caller library fn-name result args [(Linker$Option/firstVariadicArg (int first-variadic))]))
