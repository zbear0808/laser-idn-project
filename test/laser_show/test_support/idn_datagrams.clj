(ns laser-show.test-support.idn-datagrams
  "IDN-Stream channel messages as the datagrams idn-mock.wire reads."
  (:require [laser-show.idn.hello :as hello]))

(defn datagrams
  "messages (channel messages, byte arrays) as idn-mock.wire datagrams from
   one sender on port 1: each in an IDN-Hello channel-message header, its
   sequence and :ns counting from 1."
  [messages]
  (into []
        (map-indexed (fn [i m]
                       {:port 1 :ns (inc i)
                        :bytes (hello/wrap-channel-message m {:sequence (inc i)})}))
        messages))
