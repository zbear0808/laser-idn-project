(ns laser-show.views.components.export-menu
  "The Export submenu of a cue, a show or an effects cell: an item per exporter an add-on
   brought that takes it, and on a cue those that take the whole grid."
  (:require [cljfx.api :as fx]
            [laser-show.subs.export :as export-subs]))

(defn- item
  [suffix {:keys [id name]} kind k]
  {:fx/type :menu-item
   :id (str "export-" (clojure.core/name kind) "-" (namespace id) "-" (clojure.core/name id))
   :text (str name suffix)
   :on-action {:event/type :export/open :exporter id :kind kind :key k}})

(defn menu-items
  "[the Export submenu] for the content of kind (:cue, :show or :effects) at key, or []
   when no exporter takes it."
  [context kind k]
  (let [own (mapv #(item "…" % kind k) (fx/sub-ctx context export-subs/exporters-for kind))
        page (if (= :cue kind)
               (mapv #(item ", every cue…" % :page nil) (fx/sub-ctx context export-subs/exporters-for :page))
               [])]
    (if (or (seq own) (seq page))
      [{:fx/type :menu
        :id (str "export-" (clojure.core/name kind) "-menu")
        :text "Export"
        :items (into own page)}]
      [])))
