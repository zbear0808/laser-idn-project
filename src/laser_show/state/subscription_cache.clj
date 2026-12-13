(ns laser-show.state.subscription-cache
  "The subscription cache cljfx's context keeps every sub and component in:
   two generations of generation-size entries. A full young becomes old and the
   old old goes; a hit only in old is copied to young, so what renders use
   outlives a rotation. No use order: a young hit returns the cache, a miss is
   one assoc. See docs/CLJFX_STATE_MANAGEMENT.md, Cache size."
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
