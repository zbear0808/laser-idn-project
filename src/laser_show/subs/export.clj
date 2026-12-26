(ns laser-show.subs.export
  "Subscriptions of the Export menus and dialog: the exporters add-ons brought
   (laser-show.output.exporter), as app state has them."
  (:require [cljfx.api :as fx]
            [laser-show.output.driver :as driver]))

(defn exporters-for
  "The exporters that take kind (:cue, :show, :page or :effects), by name.
   Depends on: backend domain"
  [context kind]
  (->> (vals (fx/sub-val context get-in [:backend :output :exporters]))
       (filter #(contains? (:kinds %) kind))
       (sort-by (juxt :name (comp str :id)))
       vec))

(defn form
  "The Export dialog's {:exporter (its descriptor) :config :errors}, :errors the problem
   of each field that has one.
   Depends on: ui and backend domains"
  [context]
  (let [{:keys [exporter inputs]} (fx/sub-val context get-in [:ui :dialogs :export])
        {:keys [fields] :as descriptor} (fx/sub-val context get-in [:backend :output :exporters exporter])]
    (assoc (driver/coerce-config fields inputs) :exporter descriptor)))
