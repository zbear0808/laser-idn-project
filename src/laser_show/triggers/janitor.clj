(ns laser-show.triggers.janitor
  "Pure expiry helpers for trigger state.")

(defn expired?
  [now-ms ttl-ms last-seen-ms]
  (and (some? last-seen-ms) (>= (- now-ms last-seen-ms) ttl-ms)))
