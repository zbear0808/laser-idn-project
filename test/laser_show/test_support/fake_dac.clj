(ns laser-show.test-support.fake-dac
  "The loopback fake DAC (idn-mock-receiver) as laser-show's tests use it:
   the commands the app sends, and a mock whose stream is checked against
   the IDN rules when the test is done. Not a test namespace: tests require
   it."
  (:require [clojure.test :refer [is]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]))

(def app-commands
  "The IDN-RT commands laser-show sends: channel messages and the graceful
   close, never their acknowledged forms or an abort. For the :commands
   option of idn-mock's violations and check."
  #{wire/cmd-channel-message wire/cmd-close})

(defn with-checked-dac
  "Start a loopback fake DAC, reset skip (an atom of the rules a test breaks
   on purpose) to #{}, and call (f fake). Afterwards it asserts that what
   arrived breaks no IDN rule but those in skip, then stops the DAC."
  [skip f]
  (let [fake (dac/start!)]
    (reset! skip #{})
    (try
      (f fake)
      (finally
        (let [found (dac/violations fake :commands app-commands :skip @skip)]
          (is (empty? found) (str "the stream breaks IDN rules: " (pr-str (take 5 found)))))
        (dac/stop! fake)))))
