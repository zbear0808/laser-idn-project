(ns laser-show.dev-renderer
  "The app renderer's dev-mode middleware: cljfx.dev's description validation,
   component stacks in render errors and its F12 inspector. Only on the :dev
   classpath; app/create-app uses `middleware` when dev-config/validate-renders?
   (the :dev-validate alias). Loading it loads cljfx.dev with dev/cljfx/dev/help.clj
   in place of the jar's, and replaces two specs that reject what cljfx 1.10.6 renders."
  (:require [cljfx.dev :as dev]
            [cljfx.lifecycle :as lifecycle]
            [clojure.spec.alpha :as s]))

(s/def :cljfx.ext-many/desc
  (s/coll-of (s/and map? (s/conformer #(dissoc % :fx/key)) :cljfx/desc)))

(s/def :cljfx.composite.menu-item/style-class :cljfx/style-class)
(s/def :cljfx.composite.split-menu-button/style-class :cljfx/style-class)

(defn middleware
  "fx/create-app's :renderer-middleware in dev mode: delegate with each call's
   :fx.opt/type->lifecycle wrapped once by cljfx.dev's wrap-type->lifecycle, so
   views keep their context and lifecycles; everything else passes through."
  [delegate]
  (let [wrap (memoize #(dev/wrap-type->lifecycle :type->lifecycle % :inspector-shortcut [:f12]))
        with-dev #(update % :fx.opt/type->lifecycle wrap)]
    (reify lifecycle/Lifecycle
      (create [_ desc opts]
        (lifecycle/create delegate desc (with-dev opts)))
      (advance [_ component desc opts]
        (lifecycle/advance delegate component desc (with-dev opts)))
      (delete [_ component opts]
        (lifecycle/delete delegate component (with-dev opts))))))
