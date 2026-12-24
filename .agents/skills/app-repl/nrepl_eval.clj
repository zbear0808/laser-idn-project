(ns nrepl-eval
  "The app-repl skill's client: evaluates a form in the REPL .nrepl-port names.
   Run as a script."
  (:require [clojure.string :as str]
            [nrepl.core :as nrepl]
            [nrepl.transport :as transport]))

(def ^:private limit
  20000)

(def ^:private usage
  "Usage: nrepl_eval.clj [--timeout SECONDS] <form | @file | -> [namespace]")

(defn- stream
  [w]
  (volatile! {:writer w :line-done? true}))

(def ^:private stdout (stream *out*))

(def ^:private stderr (stream *err*))

(defn- write!
  [s ^String text]
  (when (seq text)
    (let [^java.io.Writer w (:writer @s)]
      (.write w text)
      (.flush w)
      (vswap! s assoc :line-done? (= \newline (.charAt text (dec (count text))))))))

(defn- end-line!
  [s]
  (when-not (:line-done? @s)
    (write! s "\n")))

(defn- note!
  [& parts]
  (end-line! stderr)
  (write! stderr (str (apply str "nrepl_eval: " parts) "\n")))

(defn- parse-args
  [args]
  (loop [[a b :as args] args
         opts {:timeout-s 120}]
    (cond
      (= "--timeout" a) (let [s (some-> b parse-long)]
                          (if (and s (pos? s))
                            (recur (nnext args) (assoc opts :timeout-s s))
                            {:error (str "--timeout takes a whole number of seconds. " usage)}))
      (or (nil? a) (< 2 (count args))) {:error usage}
      :else (assoc opts :form a :ns b))))

(defn- read-code
  [form]
  (cond
    (= "-" form) (slurp *in*)
    (str/starts-with? form "@") (slurp (subs form 1))
    :else form))

(defn- budget
  [s]
  (volatile! {:stream s :left limit :cut 0}))

(defn- emit!
  [b ^String text]
  (let [{:keys [stream left]} @b
        n (count text)
        shown (min n (long left))]
    (write! stream (subs text 0 shown))
    (vswap! b #(-> % (update :left - shown) (update :cut + (- n shown))))))

(defn- status? [msg s]
  (boolean (some #{s} (:status msg))))

(defn- read-until
  [t deadline handle]
  (loop []
    (let [left-ms (quot (- deadline (System/nanoTime)) 1000000)]
      (if (pos? left-ms)
        (let [msg (transport/recv t left-ms)]
          (if (and msg (= :stop (handle msg)))
            :stopped
            (recur)))
        :timeout))))

(defn- clone!
  [t deadline]
  (let [id (str (random-uuid))
        session (volatile! nil)]
    (transport/send t {:op "clone" :id id})
    (read-until t deadline (fn [m]
                             (when (= id (:id m))
                               (some->> (:new-session m) (vreset! session))
                               (when (status? m "done") :stop))))
    @session))

(defn- close!
  [t session]
  (let [id (str (random-uuid))]
    (transport/send t {:op "close" :id id :session session})
    (read-until t (+ (System/nanoTime) 2000000000)
                #(when (and (= id (:id %)) (status? % "done")) :stop))))

(defn- interrupt!
  [t session eval-id show!]
  (let [id (str (random-uuid))
        said (volatile! #{})]
    (transport/send t {:op "interrupt" :id id :session session :interrupt-id eval-id})
    (read-until t (+ (System/nanoTime) 5000000000)
                (fn [m]
                  (condp = (:id m)
                    eval-id (do (show! m) (vswap! said into (:status m)) nil)
                    id (do (vswap! said into (:status m)) (when (status? m "done") :stop))
                    nil)))
    (let [said (disj @said "done" "eval-error")]
      (cond
        (said "interrupted") "the REPL interrupted it."
        (said "session-idle") "it had finished just before."
        (empty? said) "the REPL didn't answer within 5 s."
        :else (str "the REPL answered " (str/join ", " (sort said)) ".")))))

(defn- eval-in!
  [t code ns-name timeout-s]
  (let [deadline (+ (System/nanoTime) (* (long timeout-s) 1000000000))
        session (clone! t deadline)]
    (if-not session
      (do (note! "Timed out after " timeout-s " s: the REPL opened no session.") 2)
      (let [out (budget stdout)
            err (budget stderr)
            eval-id (str (random-uuid))
            failed? (volatile! false)
            cut-values (volatile! 0)
            show! (fn [m]
                    (some->> (:out m) (emit! out))
                    (some->> (:err m) (emit! err))
                    (when (contains? m :value)
                      (end-line! stdout)
                      (write! stdout (str (:value m) "\n"))
                      (when (status? m "nrepl.middleware.print/truncated")
                        (vswap! cut-values inc)))
                    (when (status? m "eval-error")
                      (vreset! failed? true))
                    (when (status? m "namespace-not-found")
                      (vreset! failed? true)
                      (note! "No namespace " ns-name " in the REPL. Require it first, or leave the namespace out."))
                    (when (status? m "need-input")
                      (transport/send t {:op "stdin" :id (str (random-uuid)) :session session :stdin ""})))
            _ (transport/send t (cond-> {:op "eval" :id eval-id :session session :code code
                                         :nrepl.middleware.caught/caught "clojure.repl/pst"
                                         :nrepl.middleware.print/quota limit}
                                  ns-name (assoc :ns ns-name)))
            outcome (read-until t deadline (fn [m]
                                             (when (= eval-id (:id m))
                                               (show! m)
                                               (when (status? m "done") :stop))))
            interrupted (when (= :timeout outcome)
                          (interrupt! t session eval-id show!))
            more " For more, write it to a file under debug-output/ and read the file."]
        (end-line! stdout)
        (when (pos? (:cut @out))
          (note! "Cut " (:cut @out) " characters of printed output after the first " limit "." more))
        (when (pos? @cut-values)
          (note! (if (= 1 @cut-values) "A value was" (str @cut-values " values were"))
                 " cut at " limit " bytes (nREPL's print quota)." more))
        (when (pos? (:cut @err))
          (note! "Cut " (:cut @err) " characters of err after the first " limit "."))
        (when interrupted
          (note! "Timed out after " timeout-s " s. Sent interrupt: " interrupted))
        (close! t session)
        (cond
          interrupted 2
          @failed? 1
          :else 0)))))

(defn- run
  [args]
  (let [{:keys [error form timeout-s] ns-name :ns} (parse-args args)
        port-file (java.io.File. ".nrepl-port")]
    (cond
      error
      (do (note! error) 1)

      (not (.exists port-file))
      (do (note! "No .nrepl-port in the current directory. Start the REPL first (see the app-repl skill).") 1)

      :else
      (let [port (parse-long (str/trim (slurp port-file)))
            code (try
                   (read-code form)
                   (catch java.io.IOException e
                     (note! "Can't read " form ": " (.getMessage e))
                     nil))]
        (cond
          (nil? code) 1
          (nil? port) (do (note! ".nrepl-port holds no port number.") 1)
          :else
          (try
            (with-open [^java.io.Closeable t (nrepl/connect :port port)]
              (eval-in! t code ns-name timeout-s))
            (catch java.net.ConnectException _
              (note! "Nothing listens on port " port ". The .nrepl-port file may be stale.")
              1)
            (catch java.net.SocketException e
              (note! "Lost the connection to the REPL: " (.getMessage e))
              1)))))))

(let [status (run *command-line-args*)]
  (flush)
  (System/exit status))
