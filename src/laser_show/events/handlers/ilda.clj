(ns laser-show.events.handlers.ilda
  "Importing an ILDA file (.ild) as a clip, from the preset bank's ILDA tab:
   :ilda/import opens a file chooser, :ilda/chosen reads the file it gave
   (the :ilda/read effect, off the event thread, which puts it in the ILDA
   store), or :ilda/import-built-in one of the test patterns the app ships
   (ilda/test-patterns, the same effect), and :ilda/imported adds an :ilda preset that plays it, by
   dispatching the bank's own add event (:then: a cue's
   :cue-chain/add-preset or a track's :timeline/add-preset-to-track) with
   :item-id :ilda and the file as its :params. A file that can't be read
   adds nothing and says why. None of them changes the show itself."
  (:require [clojure.string :as str]
            [laser-show.animation.ilda :as ilda]
            [laser-show.events.helpers :as h]))

(defn- handle-import
  [{:keys [state then]}]
  {:state state
   :fx/show-file-chooser {:title "Import an ILDA file"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "ILDA files (.ild)" :extensions ["*.ild" "*.ILD"]}]
                          :on-result {:event/type :ilda/chosen :then then}}})

(defn- handle-chosen
  [{:keys [state file-path then]}]
  (if (string? file-path)
    {:state state
     :ilda/read {:path file-path :on-result {:event/type :ilda/imported :then then}}}
    {:state state}))

(defn- handle-import-built-in
  [{:keys [state resource then]}]
  (if (some? (ilda/test-pattern resource))
    {:state state
     :ilda/read {:resource resource :on-result {:event/type :ilda/imported :then then}}}
    {:state state}))

(defn- skipped-text [file projector skipped-projectors]
  (str (:name file) " has frames for more than one projector: the clip plays projector "
       projector "'s, not " (str/join " or " (sort skipped-projectors)) "'s."))

(defn- handle-imported
  [{:keys [state then file error projector skipped-projectors]}]
  (if (string? error)
    (h/show-notice state error :error)
    (cond-> {:state state
             :dispatch (assoc then :item-id :ilda :params (ilda/clip-params file))}
      (seq skipped-projectors) (merge (h/show-notice state (skipped-text file projector skipped-projectors) :warning)))))

(defn handle
  "Dispatch :ilda/* events."
  [{:keys [event/type] :as event}]
  (case type
    :ilda/import (handle-import event)
    :ilda/chosen (handle-chosen event)
    :ilda/import-built-in (handle-import-built-in event)
    :ilda/imported (handle-imported event)
    {}))
