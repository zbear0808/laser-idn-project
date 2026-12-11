(ns laser-show.state.subscription-cache
  "The app's subscription cache (state.core/cache-factory), which cljfx's
   context keeps every subscription and function component in: two
   generations of entries, young and old. An entry goes into young; once
   young holds generation-size entries it becomes old, and the old old
   generation is dropped, so the cache holds between generation-size and
   twice that (after a scripted editing session 8 to 10 MB, against
   core.cache's LRU's 6 MB: the editor-fps plan's M6; a longer session is
   unmeasured). An entry found only in old is copied into young when it is
   hit, so what renders keep using outlives every rotation.

   A render looks up, and after any write misses, every entry on screen
   (its working set). While a render's misses, working set and new
   descriptions together, are at most half a generation, a rotation never
   drops an entry the next render uses (subscription-cache-test). Unlike an
   LRU it keeps no use order: a hit in young returns the cache itself and a
   miss is one map assoc, where core.cache's LRU also updates a priority map
   on each (editor-fps findings, cause 2)."
  (:require [clojure.core.cache :as cache]))

(declare ->TwoGenerationCache)

(defn- put
  [young old generation-size k v]
  (if (and (>= (count young) generation-size) (not (contains? young k)))
    (->TwoGenerationCache {k v} young generation-size)
    (->TwoGenerationCache (assoc young k v) old generation-size)))

(deftype TwoGenerationCache [young old ^long generation-size]
  cache/CacheProtocol
  (lookup [_ k]
    (let [v (get young k ::absent)]
      (if (identical? ::absent v) (get old k) v)))
  (lookup [_ k not-found]
    (let [v (get young k ::absent)]
      (if (identical? ::absent v) (get old k not-found) v)))
  (has? [_ k]
    (or (contains? young k) (contains? old k)))
  (hit [this k]
    (if (or (contains? young k) (not (contains? old k)))
      this
      (put young old generation-size k (get old k))))
  (miss [_ k v]
    (put young old generation-size k v))
  (evict [this k]
    (if (or (contains? young k) (contains? old k))
      (->TwoGenerationCache (dissoc young k) (dissoc old k) generation-size)
      this))
  (seed [_ base]
    (->TwoGenerationCache base {} generation-size))

  clojure.lang.Seqable
  (seq [_]
    (seq (concat young (remove #(contains? young (key %)) old))))

  clojure.lang.Counted
  (count [_]
    (+ (count young) (count (remove #(contains? young %) (keys old))))))

(defn two-generation-cache
  "A cache seeded with base, its generations generation-size entries each."
  [base generation-size]
  (->TwoGenerationCache base {} generation-size))

(def ^:const generation-size
  "The app's generation: 4096 entries. The largest working set measured,
   1036 entries (a cue in every cell, both chain editors open: state.core's
   cache-factory), with its new descriptions, is well under half of it."
  4096)

(defn factory
  "The app's cache for fx/create-context: a two-generation-cache seeded
   with base."
  [base]
  (two-generation-cache base generation-size))
