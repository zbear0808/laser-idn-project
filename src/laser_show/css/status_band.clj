(ns laser-show.css.status-band
  "The status band's styles: a tone's colours (theme/band-colors), and Perform's size, read
   from two metres."
  (:require [cljfx.css :as css]
            [laser-show.css.theme :as theme]))

(defn- tone-rules
  [[tone {:keys [line bg word]}]]
  (let [band (str ".status-band.status-band-" (name tone))]
    {band {:-fx-background-color bg :-fx-border-color line}
     (str band " .label.status-band-said") {:-fx-text-fill word}}))

(def status-band
  "The status band under the toolbar."
  (css/register ::status-band
    (let [{:keys [text-primary text-secondary bg-primary bg-interactive]} theme/semantic-colors
          chip (fn [tone]
                 (let [{:keys [line word]} (theme/band-colors tone)
                       rule (str ".status-band-chip.status-band-" (name tone))
                       text {:-fx-text-fill word :-fx-font-size 11 :-fx-font-weight "bold"}]
                   {rule {:-fx-border-color line}
                    (str rule " > .label") text
                    (str ".label" rule) text}))]
      (into {".status-band"
             {:-fx-padding ["0px" "16px"]
              :-fx-border-width ["0px" "0px" "2px" "0px"]
              :-fx-font-size 13}

             ".label.status-band-word"
             {:-fx-font-weight "bold"}

             ".label.status-band-link"
             {:-fx-cursor "hand"}

             ".label.status-band-link:hover"
             {:-fx-underline true}

             ".label.status-band-count"
             {:-fx-text-fill text-secondary}

             ".status-band-chip"
             {:-fx-background-color bg-primary
              :-fx-background-radius 10
              :-fx-border-radius 10
              :-fx-padding ["1px" "9px"]}

             ".menu-button.status-band-chip:hover"
             {:-fx-background-color bg-interactive}

             ".label.problem-text"
             {:-fx-text-fill text-primary :-fx-font-size 13}

             ".label.problem-more"
             {:-fx-text-fill text-secondary :-fx-font-size 11}

             ".problem-row"
             {:-fx-padding ["4px" "0px"]}

             ".problem-row .status-indicator"
             {:-fx-translate-y 5}

             ".button.status-band-cancel"
             {:-fx-background-color "transparent"
              :-fx-padding "0 2"
              :-fx-font-size 11
              :-fx-text-fill text-primary
              :-fx-cursor "hand"}

             ".status-band.status-band-large .label.status-band-said"
             {:-fx-font-size 18}}
            (concat (map tone-rules theme/band-colors) (map chip [:attention :lock :fault :off]))))))
