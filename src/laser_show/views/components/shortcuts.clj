(ns laser-show.views.components.shortcuts
  "Shortcut text as the platform writes it, for labels and tooltips that name
   a shortcut: ⌘C on macOS, Ctrl+C elsewhere, as the menus show their
   [:shortcut :c] accelerators."
  (:require [clojure.string :as str]))

(def ^:private this-platform
  (if (str/includes? (str/lower-case (System/getProperty "os.name" "")) "mac")
    :mac
    :other))

(defn shortcut-text
  "The shortcut key and key as platform (:mac or :other) writes them: \"⌘C\" or
   \"Ctrl+C\"; key a letter or a word (\"⌘Click\"); {:shift? true} adds Shift (\"⇧⌘U\",
   \"Ctrl+Shift+U\"), {:alt? true} Alt (\"⌥⌘B\", \"Ctrl+Alt+B\")."
  ([key] (shortcut-text this-platform key nil))
  ([platform key] (shortcut-text platform key nil))
  ([platform key {:keys [shift? alt?]}]
   (let [k (name key)
         k (if (= 1 (count k)) (str/upper-case k) k)]
     (if (= :mac platform)
       (str (when alt? "⌥") (when shift? "⇧") "⌘" k)
       (str "Ctrl+" (when alt? "Alt+") (when shift? "Shift+") k)))))

(defn alt-click-text
  "An Alt-click as platform (:mac or :other) writes it: \"⌥-click\" or \"Alt-click\"."
  ([] (alt-click-text this-platform))
  ([platform] (if (= :mac platform) "⌥-click" "Alt-click")))

(defn shortcut-text-with
  "shortcut-text for this JVM's platform, with its options."
  [key opts]
  (shortcut-text this-platform key opts))
