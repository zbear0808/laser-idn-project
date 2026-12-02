;; Evaluate Clojure in the nREPL of the running app. The port comes from
;; .nrepl-port in the current directory, so run it from the repo root:
;;
;;   clj -M:dev .agents/skills/app-repl/nrepl_eval.clj '(+ 1 2)'
;;   clj -M:dev .agents/skills/app-repl/nrepl_eval.clj @debug-output/form.clj laser-show.app
;;   clj -M:dev .agents/skills/app-repl/nrepl_eval.clj - < debug-output/form.clj
;;   clj -M:dev .agents/skills/app-repl/nrepl_eval.clj --timeout 300 @debug-output/slow.clj
;;
;; The form is the argument itself; with a leading @, the contents of that
;; file; - reads it from stdin. The optional second argument is the
;; namespace to evaluate in. --timeout SECONDS (default 120) bounds the
;; whole call.
;;
;; Each call evaluates in a session of its own, cloned and closed after.
;; What comes back prints as it arrives: printed output and values on
;; stdout, err on stderr. Each of the three is cut after 20 000 characters,
;; and each value after 20 000 bytes (nREPL's print quota); it says what it
;; cut. An error prints its stack trace (clojure.repl/pst) on stderr.
;;
;; Exit status: 0 evaluated; 1 an eval error, or no REPL to talk to; 2 timed
;; out, after asking the REPL to interrupt the eval.
;;
;; Only Clojure and nREPL, no shell, so it works the same on Windows.
(require '[clojure.string :as str]
         '[nrepl.core :as nrepl]
         '[nrepl.transport :as transport])

(def ^:private limit
  "Characters printed at most of each kind of output (printed out, values,
   err); also the print quota, in bytes, for each value."
  20000)

(def ^:private usage
  "Usage: nrepl_eval.clj [--timeout SECONDS] <form | @file | -> [namespace]")

(defn- stream
  "Where output goes: writer w, and whether what was last written on it
   ended a line."
  [w]
  (volatile! {:writer w :line-done? true}))

(def ^:private stdout (stream *out*))

(def ^:private stderr (stream *err*))

(defn- write!
  "Write text on stream s, all of it."
  [s ^String text]
  (when (seq text)
    (let [^java.io.Writer w (:writer @s)]
      (.write w text)
      (.flush w)
      (vswap! s assoc :line-done? (= \newline (.charAt text (dec (count text))))))))

(defn- end-line!
  "Write a newline on stream s unless what it wrote last ended one."
  [s]
  (when-not (:line-done? @s)
    (write! s "\n")))

(defn- note!
  "Print one of this script's own lines on stderr."
  [& parts]
  (end-line! stderr)
  (write! stderr (str (apply str "nrepl_eval: " parts) "\n")))

(defn- parse-args
  "{:form :ns :timeout-s} from the command line, or {:error message}."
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
  "The code to evaluate: form itself, the file after a leading @, or stdin
   for -."
  [form]
  (cond
    (= "-" form) (slurp *in*)
    (str/starts-with? form "@") (slurp (subs form 1))
    :else form))

(defn- budget
  "At most limit characters of one kind of output, on stream s."
  [s]
  (volatile! {:stream s :left limit :cut 0}))

(defn- emit!
  "Write text on b's stream as far as b's budget goes, and count the rest as
   cut. Returns how many characters it wrote."
  [b ^String text]
  (let [{:keys [stream left]} @b
        n (count text)
        shown (min n (long left))]
    (write! stream (subs text 0 shown))
    (vswap! b #(-> % (update :left - shown) (update :cut + (- n shown))))
    shown))

(defn- status? [msg s]
  (boolean (some #{s} (:status msg))))

(defn- read-until
  "Pass each message transport t receives to handle until handle returns
   :stop (then :stopped) or deadline, a System/nanoTime, passes (:timeout)."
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
  "A new session's id, or nil if the REPL gave none by deadline."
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
  "Close session, waiting at most 2 s for the REPL to say it did."
  [t session]
  (let [id (str (random-uuid))]
    (transport/send t {:op "close" :id id :session session})
    (read-until t (+ (System/nanoTime) 2000000000)
                #(when (and (= id (:id %)) (status? % "done")) :stop))))

(defn- interrupt!
  "Ask the REPL to interrupt eval-id in session, show! what that eval still
   sends, and say how the REPL answered."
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
  "Evaluate code in a new session on transport t (in namespace ns-name when
   given), print what comes back, then close the session. Returns the exit
   status."
  [t code ns-name timeout-s]
  (let [deadline (+ (System/nanoTime) (* (long timeout-s) 1000000000))
        session (clone! t deadline)]
    (if-not session
      (do (note! "Timed out after " timeout-s " s: the REPL opened no session.") 2)
      (let [out (budget stdout)
            values (budget stdout)
            err (budget stderr)
            eval-id (str (random-uuid))
            failed? (volatile! false)
            cut-value? (volatile! false)
            show! (fn [m]
                    (some->> (:out m) (emit! out))
                    (some->> (:err m) (emit! err))
                    (when (contains? m :value)
                      (end-line! stdout)
                      (when (pos? (emit! values (:value m)))
                        (end-line! stdout))
                      (when (status? m "nrepl.middleware.print/truncated")
                        (vreset! cut-value? true)))
                    (when (status? m "eval-error")
                      (vreset! failed? true))
                    (when (status? m "namespace-not-found")
                      (vreset! failed? true)
                      (note! "No namespace " ns-name " in the REPL. Require it first, or leave the namespace out."))
                    ;; Code that reads *in* gets end of input instead of waiting for the timeout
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
        (when (pos? (:cut @values))
          (note! "Cut " (:cut @values) " characters of values after the first " limit "." more))
        (when @cut-value?
          (note! "A value was cut at " limit " bytes (nREPL's print quota)." more))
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
  "Evaluate what the command line says. Returns the exit status."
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
