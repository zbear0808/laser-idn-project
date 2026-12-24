(ns laser-show.css.typography
  "Typography styles: headers, labels and text variants (monospace, small, tiny)."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(def typography
  "Typography styles for the application."
  (css/register ::typography
    (let [{:keys [text-primary text-secondary text-muted accent-warning accent-danger]} theme/semantic-colors]
      
      {".header-primary"
       {:-fx-text-fill text-primary
        :-fx-font-size 16
        :-fx-font-weight "bold"}

       ".section-title"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-font-weight "bold"}

       ".hint"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}

       ".hint.compact"
       {:-fx-font-size 10}

       ".field-label"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}

       ".label-small"
       {:-fx-text-fill text-primary
        :-fx-font-size 11}

       ".label-secondary"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11}

       ".label-warning"
       {:-fx-text-fill accent-warning
        :-fx-font-size 11}

       ".label-error"
       {:-fx-text-fill accent-danger
        :-fx-font-size 11}

       ".label-bold"
       {:-fx-text-fill text-primary
        :-fx-font-weight "bold"}

       ".text-monospace"
       {:-fx-text-fill text-secondary
        :-fx-font-size 11
        :-fx-font-family theme/mono-family}
       
       ".text-small"
       {:-fx-text-fill text-secondary
        :-fx-font-size 10}

       ".text-count"
       {:-fx-text-fill text-muted
        :-fx-font-size 11}})))
