(ns tlc-test
  "Tests for scripts/tlc.clj over TLC 2.19's real output in
  test-resources/tlc-fixture/out: no download, no Java child.
  Run: clj -X:tlc tlc-test/run"
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :as test :refer [deftest is testing]]
            [tlc]))

(def ^:private fixture "test-resources/tlc-fixture")

(defn- temp-dir [prefix]
  (io/file (System/getProperty "java.io.tmpdir") (str prefix (System/nanoTime))))

(defn- delete-tree! [dir]
  (doseq [^java.io.File f (reverse (file-seq (io/file dir)))]
    (.delete f)))

(def ^:private exits (read-string (slurp (io/file fixture "out" "exits.edn"))))

(defn- raw [name]
  {:exit (exits name) :out (slurp (io/file fixture "out" (str name ".out"))) :err ""})

(defn- output [name]
  (tlc/read-output (raw name)))

(deftest reads-a-violation-trace
  (let [{:keys [version states violation passed? error]} (output "StopRace")]
    (is (= "2.19" version))
    (is (= 7 states))
    (is (not passed?))
    (is (nil? error))
    (is (= "NoSendAfterClose" (:invariant violation)))
    (is (= ["Initial predicate" "Check" "Stop" "Close" "Send"] (map :action (:trace violation))))
    (is (= [nil 9 19 23 14] (map :line (:trace violation))))
    (is (= {"session" "\"open\"" "badSend" "FALSE" "running" "TRUE" "pc" "\"check\""}
           (:vars (first (:trace violation)))))
    (is (= "TRUE" (get-in (peek (:trace violation)) [:vars "badSend"])))))

(deftest reads-a-pass
  (is (= {:version "2.19" :states 5 :passed? true} (output "StopRaceFixed"))))

(deftest reads-the-last-count-not-a-progress-line
  (let [{:keys [out] :as r} (raw "StopRaceFixed")
        progress "Progress(2) at 2026-12-21 00:00:03: 3 states generated (3 s/min), 2 distinct states found (2 ds/min), 1 states left on queue."
        lines (str/split-lines out)
        at (count (take-while #(not (str/includes? % "distinct states found")) lines))
        out' (str/join "\n" (concat (take at lines) [progress] (drop at lines)))]
    (is (= 5 (:states (tlc/read-output (assoc r :out out')))))))

(deftest reads-a-violation-by-the-initial-state
  (is (= {:invariant "Zero"
          :trace [{:action "Initial predicate" :line nil
                   :vars {"rec" "[n |-> 0, tag |-> \"x\"]" "pc" "<<\"a\", \"a\">>"}}]}
         (:violation (output "Par"))))
  (is (nil? (:states (output "Par")))))

(deftest reads-a-value-that-spans-lines
  (is (= (str "<< " (str/join ", " (for [i (range 1 5)] (str "[step |-> " i ", said |-> \"a long string value to make TLC wrap\"]"))) " >>")
         (get-in (output "Wide") [:violation :trace 0 :vars "log"])))
  (is (= ["n" "log"] (keys (get-in (output "Wide") [:violation :trace 1 :vars])))))

(deftest reads-a-parse-error
  (let [{:keys [error violation passed?]} (output "Bad")]
    (is (nil? violation))
    (is (not passed?))
    (is (= "***Parse Error***" (first error)))
    (is (some #(str/includes? % "Parsing or semantic analysis failed") error))))

(deftest reads-a-crash-with-no-error-line
  (is (= ["Exception in thread \"main\" util.Assert$TLCRuntimeException: that directory already exists."
          "\tat util.Assert.check(Assert.java:91)"
          "TLC exited 1"]
         (:error (tlc/read-output {:exit 1
                                   :out ""
                                   :err (str "Exception in thread \"main\" util.Assert$TLCRuntimeException: that directory already exists.\n"
                                             "\tat util.Assert.check(Assert.java:91)\n")})))))

(defn- edited [name from to]
  (update (raw name) :out #(str/replace % from to)))

(deftest a-pass-needs-a-clean-exit
  (let [{:keys [passed? error]} (tlc/read-output (assoc (raw "StopRaceFixed") :exit 137 :err "Killed\n"))]
    (is (not passed?))
    (is (= ["Killed" "TLC exited 137"] (take-last 2 error)))))

(deftest a-pass-needs-the-completion-banner
  (is (:error (tlc/read-output (edited "StopRaceFixed" "Model checking completed. No error has been found." "")))))

(deftest a-violation-needs-tlc-s-violation-exit
  (let [{:keys [violation error]} (tlc/read-output (assoc (raw "StopRace") :exit 137))]
    (is (nil? violation))
    (is (= "TLC exited 137" (peek error)))))

(deftest a-truncated-trace-is-an-error
  (let [out (:out (raw "StopRace"))
        cut (subs out 0 (str/index-of out "State 4:"))]
    (let [{:keys [violation error]} (tlc/read-output {:exit 12 :out cut :err ""})]
      (is (nil? violation))
      (is (some #(str/includes? % "trace is cut short") error)))
    (is (:error (tlc/read-output {:exit 12 :out (subs out 0 (str/index-of out "/\\ pc = \"check\"")) :err ""})))
    (is (:error (tlc/read-output (edited "Par" "Finished in" "Unfinished"))))))

(deftest a-malformed-state-header-is-an-error
  (is (:error (tlc/read-output (edited "StopRace" "State 3: <Stop" "State 3 <Stop"))))
  (is (:error (tlc/read-output (edited "StopRace" "State 4: <Close" "State 5: <Close"))))
  (is (:error (tlc/read-output (edited "StopRace" "State 1: <Initial predicate>" "State 1: <Check line 1, col 1 to line 1, col 2 of module StopRace>")))))

(deftest reads-the-cfg-invariants
  (is (= ["NoSendAfterClose"] (tlc/cfg-invariants (slurp (io/file fixture "StopRace.cfg")))))
  (is (= ["Few" "Zero"] (tlc/cfg-invariants (slurp (io/file fixture "out" "Par.cfg")))))
  (is (= ["A" "B" "C"] (tlc/cfg-invariants "INIT Init \\* the start\nINVARIANT A\n(* not D *)\nNEXT Next\nINVARIANTS B C\n")))
  (testing "a rerun drops what broke and keeps the rest of the config"
    (let [cfg (tlc/without-invariants "CONSTANTS N = 2\nINIT Init\nINVARIANTS\n  Few\n  Zero\nNEXT Next\n" ["Zero"])]
      (is (= ["Few"] (tlc/cfg-invariants cfg)))
      (is (str/includes? cfg "CONSTANTS N = 2"))
      (is (str/includes? cfg "NEXT Next")))
    (let [cfg (tlc/without-invariants "INIT Init\nINVARIANT Few\nNEXT Next\n" ["Few"])]
      (is (= [] (tlc/cfg-invariants cfg)))
      (is (not (str/includes? cfg "INVARIANT")))
      (is (str/includes? cfg "NEXT Next")))))

(deftest a-cfg-string-is-not-a-comment
  (let [cfg (slurp (io/file fixture "out" "Lit.cfg"))]
    (is (= ["Small" "PreserveMessage"] (tlc/cfg-invariants cfg)))
    (is (= (str/replace cfg "Small" "") (tlc/without-invariants cfg ["Small"]))))
  (is (= ["A"] (tlc/cfg-invariants "CONSTANT M = \"INVARIANT B\"\nINVARIANT A \\* B\n(* INVARIANT C (* D *) E *)\n")))
  (is (= ["A" "B"] (tlc/cfg-invariants "CONSTANT M = \"a \\\" (* b\"\nINVARIANTS A\nB\n"))))

(defn- canned [& names]
  (let [seen (atom [])]
    {:seen seen
     :run (fn [cfg n]
            (swap! seen conj cfg)
            (if-let [name (get (vec names) n)]
              (raw name)
              (throw (ex-info (str "no canned TLC run " n) {}))))}))

(deftest the-first-run-gets-the-cfg-as-written-and-a-rerun-drops-only-what-broke
  (let [cfg (slurp (io/file fixture "out" "Lit.cfg"))
        {:keys [seen run]} (canned "Lit-1" "Lit-2")
        result (tlc/check-spec "Lit" cfg run)]
    (is (= [cfg (str/replace cfg "Small" "")] @seen))
    (is (str/includes? (peek @seen) "Message = \"(*stage*)\" \\* the stage name, kept as written"))
    (is (= [["Small" false 1] ["PreserveMessage" false 2]]
           (map (juxt :invariant :holds? (comp dec count :trace)) (:results result))))
    (is (nil? (:error result)))
    (is (= 3 (:states result)))))



(deftest a-break-of-no-unchecked-invariant-stops-with-tlc-s-words
  (testing "a PROPERTY alone"
    (let [{:keys [seen run]} (canned "Prop" "Prop")
          {:keys [error results]} (tlc/check-spec "Prop" (slurp (io/file fixture "out" "Prop.cfg")) run)]
      (is (= 1 (count @seen)))
      (is (= [] results))
      (is (str/includes? (first error) "x"))
      (is (some #{"Error: Invariant x is violated."} error))))
  (testing "a PROPERTY beside an INVARIANT that holds"
    (let [{:keys [seen run]} (canned "PropInv" "PropInv")
          {:keys [error results]} (tlc/check-spec "PropInv" (slurp (io/file fixture "out" "PropInv.cfg")) run)]
      (is (= 1 (count @seen)))
      (is (= [{:invariant "Holds" :holds? nil}] results))
      (is (some #{"Error: Invariant x is violated."} error))))
  (testing "a name already reported"
    (let [{:keys [seen run]} (canned "StopRace" "StopRace")
          {:keys [error results]} (tlc/check-spec "StopRace" "INIT Init\nNEXT Next\nINVARIANTS NoSendAfterClose Other\n" run)]
      (is (= 2 (count @seen)))
      (is (= [["NoSendAfterClose" false] ["Other" nil]] (map (juxt :invariant :holds?) results)))
      (is (some #{"Error: Invariant NoSendAfterClose is violated."} error)))))

(deftest reads-the-step-table
  (is (= {"Check" "the streaming loop sees :running? true"
          "Send" "the loop's :send-frame!"
          "Stop" "Stop clears :running?"
          "Close" "the session is closed"}
         (tlc/labels fixture)))
  (is (= {"StopRace.NoSendAfterClose" {:property "P1" :recorded "BREAKS in 4 steps, trace 04ef9d4b"}
          "StopRaceFixed.NoSendAfterClose" {:property "P1" :recorded "holds"}}
         (tlc/invariant-rows fixture)))
  (is (nil? (tlc/labels "test-resources/no-such-skill"))))

(deftest reads-a-row-that-names-several-actions
  (let [dir (temp-dir "tlc-test-")]
    (try
      (io/make-parents (io/file dir "SKILL.md"))
      (spit (io/file dir "SKILL.md")
            (str "| Action | Step in the code | Covers |\n|---|---|---|\n"
                 "| `JoinEnds` / `JoinTimesOut` | `stop-all!`'s join | P1 |\n"
                 "| Plain / Words | a row without backticks | P2 |\n\nAfter the table.\n| Not | a row |\n"))
      (is (= {"JoinEnds" "stop-all!'s join" "JoinTimesOut" "stop-all!'s join"
              "Plain" "a row without backticks" "Words" "a row without backticks"}
             (tlc/labels dir)))
      (finally
        (delete-tree! dir)))))

(deftest reads-the-coverage-record
  (is (= {:sync "8bc04d9c"
          :covers ["src/laser_show/backend/streaming_engine.clj" "docs/OUTPUT_DRIVERS.md"]}
         (tlc/coverage fixture))))

(defn- run-of [name]
  (let [{:keys [version states violation passed?]} (output name)]
    {:spec name :version version :states states :complete? (boolean passed?) :seconds 0.25
     :results [(if violation
                 {:invariant (:invariant violation) :holds? false :trace (:trace violation)}
                 {:invariant "NoSendAfterClose" :holds? (boolean passed?)})]}))

(deftest the-report-tells-the-trace-in-the-step-tables-words
  (let [text (tlc/report [(run-of "StopRace") (run-of "StopRaceFixed")]
                         (tlc/labels fixture) (tlc/invariant-rows fixture)
                         {:sync "8bc04d9c" :commits [] :files [] :gone []})]
    (is (= ["TLC 2.19 (tla2tools 1.7.4, sha256 936a2620…), 1 worker"
            "StopRace: 7 states to the last break, 0.3 s"
            "  NoSendAfterClose (P1)  BREAKS in 4 steps, trace 04ef9d4b: as recorded"
            "     start session = \"open\", badSend = FALSE, running = TRUE, pc = \"check\""
            "     1.  Check  the streaming loop sees :running? true"
            "                pc = \"send\""
            "     2.  Stop   Stop clears :running?"
            "                running = FALSE"
            "     3.  Close  the session is closed"
            "                session = \"closed\""
            "     4.  Send   the loop's :send-frame!"
            "                badSend = TRUE, pc = \"check\""
            "StopRaceFixed: 5 states, 0.3 s"
            "  NoSendAfterClose (P1)  holds: as recorded"
            "Every result as recorded in the invariant table"
            "Covered code changed since sync 8bc04d9c: none"]
           (str/split-lines text)))))

(deftest a-step-with-no-row-is-named-a-modelling-error
  (let [text (tlc/report [(run-of "StopRace")] (dissoc (tlc/labels fixture) "Close") {} nil)]
    (is (str/includes? text "3.  Close  (no row in the step table: a modelling error)"))
    (is (str/includes? text "No Sync: line in the skill"))))

(defn- fake-git [answers]
  (fn [& args]
    (merge {:exit 0 :out "" :err ""} (get answers (first args)))))

(deftest stale-lists-an-untracked-file-under-a-covered-path
  (let [{:keys [files error]} (tlc/stale fixture (fake-git {"ls-files" {:out "src/laser_show/backend/new_covered.clj\n"}
                                                           "diff" {:out "docs/OUTPUT_DRIVERS.md\n"}}))]
    (is (nil? error))
    (is (= ["docs/OUTPUT_DRIVERS.md" "src/laser_show/backend/new_covered.clj"] files))))

(deftest stale-says-when-git-fails
  (doseq [sub ["log" "diff" "ls-files"]]
    (let [{:keys [error] :as got} (tlc/stale fixture (fake-git {sub {:exit 128 :err "fatal: not a git repository"}}))]
      (is (str/includes? (str error) "fatal: not a git repository") sub)
      (is (= 2 (tlc/exit-code [(run-of "StopRaceFixed")] {} got)) sub))))

(deftest the-stale-line-lists-files-commits-and-gone-paths
  (let [text (tlc/report [(run-of "StopRaceFixed")] {} {}
                         {:sync "8bc04d9c" :commits ["abc1234 a stop clears the session first"]
                          :files ["src/laser_show/backend/streaming_engine.clj"] :gone ["src/gone.clj"]})]
    (is (str/includes? text "Covered code changed since sync 8bc04d9c: src/laser_show/backend/streaming_engine.clj\n  abc1234 a stop clears the session first\n  gone: src/gone.clj"))))

(deftest one-warning-for-each-model-behind-its-code
  (let [warnings (fn [answers] (tlc/stale-warnings [fixture] (fake-git answers)))]
    (is (= [] (warnings {})))
    (testing "commits that cancel out leave nothing to read"
      (is (= [] (warnings {"log" {:out "abc1234 an edit\ndef5678 Revert it\n"}}))))
    (testing "one line, however many commits"
      (is (= [(str "warning: Model behind its code: tlc-fixture: src/a.clj, src/b.clj changed since its sync commit 8bc04d9c (2 commits). "
                   "Read the changes against its step table, run clj -M:tlc " fixture
                   ", then move its Sync: line (the maintain-formal-verification-skill skill)")]
             (warnings {"log" {:out "abc1234 an edit\ndef5678 another\n"} "diff" {:out "src/a.clj\nsrc/b.clj\n"}}))))
    (testing "a check that can't be made is a warning too"
      (is (= ["warning: Model not checked: tlc-fixture: the sync commit 8bc04d9c isn't a commit here"]
             (warnings {"rev-parse" {:exit 1}}))))
    (testing "and so is a skill with no Sync: line"
      (let [dir (temp-dir "tlc-no-sync-test-")]
        (try
          (io/make-parents (io/file dir "SKILL.md"))
          (spit (io/file dir "SKILL.md") "Covers: `src/a.clj`\n")
          (is (= [(str "warning: Model not checked: " (.getName dir) ": no Sync: line in its SKILL.md")]
                 (tlc/stale-warnings [dir] (fake-git {}))))
          (finally
            (delete-tree! dir)))))))

(deftest stale-never-fails
  (let [code (atom nil)
        out (with-out-str
              (with-redefs [tlc/stale-warnings (fn [_] ["warning: Model behind its code: x"])]
                (reset! code (tlc/main-code ["--stale"]))))]
    (is (= 0 @code))
    (is (= "warning: Model behind its code: x\n" out))))

(deftest a-break-in-the-initial-state-says-so
  (let [{:keys [violation]} (output "Par")
        text (tlc/report [{:spec "Par" :version "2.19" :states nil :complete? false :seconds 0.25
                           :results [{:invariant "Zero" :holds? false :trace (:trace violation)}]}]
                         {} {} nil)]
    (is (str/includes? text "Par: states not counted, 0.3 s\n  Zero  BREAKS in 0 steps, trace e3b0c442 (in the initial state): CHANGED (no row in the invariant table)\n     start rec = "))))

(deftest a-gone-covered-path-is-stale-alone
  (is (str/includes? (tlc/report [(run-of "StopRaceFixed")] {} {} {:sync "8bc04d9c" :commits [] :files [] :gone ["src/gone.clj"]})
                     "Covered code changed since sync 8bc04d9c:\n  gone: src/gone.clj")))

(deftest the-trace-id-hashes-the-steps-action-names
  (is (= "04ef9d4b" (tlc/trace-id (get-in (output "StopRace") [:violation :trace]))))
  (is (= "e3b0c442" (tlc/trace-id (get-in (output "Par") [:violation :trace]))))
  (is (= "BREAKS in 4 steps, trace 04ef9d4b" (tlc/record (first (:results (run-of "StopRace"))))))
  (is (= "holds" (tlc/record (first (:results (run-of "StopRaceFixed"))))))
  (is (nil? (tlc/record {:invariant "Other" :holds? nil}))))

(def ^:private fixture-runs [(run-of "StopRace") (run-of "StopRaceFixed")])

(defn- rows-with [k recorded]
  (assoc-in (tlc/invariant-rows fixture) [k :recorded] recorded))

(deftest exit-codes
  (let [rows (tlc/invariant-rows fixture)]
    (is (= 0 (tlc/exit-code [(run-of "StopRaceFixed")] (dissoc rows "StopRace.NoSendAfterClose") nil)))
    (is (= 1 (tlc/exit-code fixture-runs rows nil)))
    (is (= 2 (tlc/exit-code [(assoc (run-of "StopRace") :error ["***Parse Error***"])] rows nil)))
    (is (= 2 (tlc/exit-code [(run-of "StopRaceFixed")] rows {:sync "deadbeef" :error "no such commit"})))
    (is (= 2 (tlc/exit-code [] rows nil)))
    (testing "a result that differs from its record is 3"
      (is (= 3 (tlc/exit-code fixture-runs (rows-with "StopRace.NoSendAfterClose" "holds") nil)))
      (is (= 3 (tlc/exit-code fixture-runs (rows-with "StopRace.NoSendAfterClose" "BREAKS in 4 steps, trace deadbeef") nil)))
      (is (= 3 (tlc/exit-code fixture-runs (rows-with "StopRaceFixed.NoSendAfterClose" "BREAKS in 4 steps, trace 04ef9d4b") nil))))
    (testing "an invariant with no row or no Recorded cell is 3"
      (is (= 3 (tlc/exit-code fixture-runs (dissoc rows "StopRaceFixed.NoSendAfterClose") nil)))
      (is (= 3 (tlc/exit-code fixture-runs (rows-with "StopRace.NoSendAfterClose" nil) nil)))
      (is (= 3 (tlc/exit-code fixture-runs {} nil))))
    (testing "a row no .cfg checks is 3"
      (is (= 3 (tlc/exit-code [(run-of "StopRaceFixed")] rows nil))))
    (testing "2 wins over 3"
      (is (= 2 (tlc/exit-code (conj fixture-runs (assoc (run-of "StopRace") :error ["***Parse Error***"])) {} nil))))))

(deftest a-changed-result-says-what-was-recorded
  (let [text (tlc/report fixture-runs {} (rows-with "StopRace.NoSendAfterClose" "BREAKS in 4 steps, trace deadbeef") nil)]
    (is (str/includes? text "  NoSendAfterClose (P1)  BREAKS in 4 steps, trace 04ef9d4b: CHANGED (recorded: BREAKS in 4 steps, trace deadbeef)\n"))
    (is (str/includes? text "  NoSendAfterClose (P1)  holds: as recorded\n"))
    (is (str/includes? text "\n1 result CHANGED from the invariant table's Recorded column: read it against the diff\n")))
  (let [text (tlc/report [(run-of "StopRaceFixed")] {} (rows-with "StopRaceFixed.NoSendAfterClose" nil) nil)]
    (is (str/includes? text "  NoSendAfterClose (P1)  holds: CHANGED (no Recorded cell)\n"))
    (is (str/includes? text "  StopRace.NoSendAfterClose: a row in the invariant table no .cfg checks: CHANGED\n"))
    (is (str/includes? text "\n2 results CHANGED from the invariant table's Recorded column: read each against the diff\n")))
  (is (str/includes? (tlc/report fixture-runs {} (rows-with "StopRace.NoSendAfterClose" "BREAKS in four steps") nil)
                     "CHANGED (recorded: BREAKS in four steps, which isn't a record: holds, or BREAKS in N steps, trace XXXXXXXX)")))

(deftest an-unqualified-row-serves-every-spec
  (let [rows {"NoSendAfterClose" {:property "P1" :recorded "holds"}}]
    (is (= 0 (tlc/exit-code [(run-of "StopRaceFixed")] rows nil)))
    (is (= 3 (tlc/exit-code fixture-runs rows nil)))))

(deftest reads-a-table-with-no-recorded-column
  (let [dir (temp-dir "tlc-rows-test-")]
    (try
      (io/make-parents (io/file dir "SKILL.md"))
      (spit (io/file dir "SKILL.md") "| Invariant | Property | Says |\n|---|---|---|\n| `A` | P1 | a |\n")
      (is (= {"A" {:property "P1" :recorded nil}} (tlc/invariant-rows dir)))
      (finally
        (delete-tree! dir)))))

(deftest java-bin-picks-java-exe-on-windows
  (is (= (str (io/file "C:\\jdk" "bin" "java.exe")) (tlc/java-bin "C:\\jdk" "Windows Server 2022")))
  (is (= (str (io/file "/opt/jdk" "bin" "java")) (tlc/java-bin "/opt/jdk" "Linux")))
  (is (= (str (io/file "/opt/jdk" "bin" "java")) (tlc/java-bin "/opt/jdk" "Mac OS X"))))

(deftest an-operational-failure-is-a-tool-error
  (let [code (atom nil)
        out (with-out-str
              (with-redefs [tlc/run-spec (fn [_] (throw (java.nio.file.FileSystemException. "/tmp/x: Not a directory")))]
                (reset! code (tlc/main-code [fixture]))))]
    (is (= 2 @code))
    (is (str/includes? out "FileSystemException: /tmp/x: Not a directory")))
  (let [printed (with-out-str
                  (with-redefs [tlc/run-spec (fn [_] (throw (InterruptedException. "stopped")))]
                    (print (tlc/main-code [fixture]))))
        interrupted? (Thread/interrupted)]
    (is (= "2" (peek (str/split-lines printed))))
    (is interrupted?)))

(defn- no-fetch [_]
  (throw (ex-info "no download in this test" {})))

(defn- files-in [dir]
  (sort (map #(.getName ^java.io.File %) (.listFiles (io/file dir)))))

(defn- hex-sha256 [^String s]
  (.formatHex (java.util.HexFormat/of)
              (.digest (java.security.MessageDigest/getInstance "SHA-256") (.getBytes s "UTF-8"))))

(deftest refuses-a-jar-with-the-wrong-sha
  (let [dir (temp-dir "tlc-jar-test-")
        jar (io/file dir (str "tla2tools-" tlc/jar-version ".jar"))]
    (try
      (io/make-parents jar)
      (spit jar "not the pinned jar")
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"not the pinned 936a2620" (tlc/jar-file dir no-fetch)))
      (is (not (.exists jar)))
      (finally
        (delete-tree! dir)))))

(deftest a-download-is-verified-before-it-is-published
  (let [dir (temp-dir "tlc-download-test-")
        jar-name (str "tla2tools-" tlc/jar-version ".jar")
        stale-part (str jar-name ".part")
        paths (atom [])
        writes (fn [content] (fn [^java.nio.file.Path to]
                               (swap! paths conj to)
                               (spit (.toFile to) content)))]
    (try
      (io/make-parents (io/file dir stale-part))
      (spit (io/file dir stale-part) "a stale part from an older run, longer than the jar")
      (testing "a body cut short leaves nothing behind"
        (is (thrown? java.io.IOException
                     (tlc/jar-file dir (fn [^java.nio.file.Path to]
                                         (swap! paths conj to)
                                         (spit (.toFile to) "7 bytes")
                                         (throw (java.io.IOException. "connection reset"))))))
        (is (= [stale-part] (files-in dir))))
      (testing "a body with the wrong sha256 is never published"
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"not the pinned" (tlc/jar-file dir (writes "not the jar"))))
        (is (= [stale-part] (files-in dir))))
      (testing "the retry publishes exactly the verified body"
        (with-redefs [tlc/jar-sha256 (hex-sha256 "the jar")]
          (is (= jar-name (.getName ^java.io.File (tlc/jar-file dir (writes "the jar"))))))
        (is (= "the jar" (slurp (io/file dir jar-name))))
        (is (= (sort [stale-part jar-name]) (files-in dir))))
      (testing "each download writes a temp file of its own beside the jar"
        (is (= 3 (count (distinct @paths))))
        (is (every? #(= (.getCanonicalFile (io/file dir)) (.getCanonicalFile (.toFile (.getParent ^java.nio.file.Path %)))) @paths))
        (is (not-any? #(= stale-part (str (.getFileName ^java.nio.file.Path %))) @paths)))
      (finally
        (delete-tree! dir)))))

(defn run
  "Runs these tests, and exits 0 when they pass."
  [_]
  (let [{:keys [fail error]} (test/run-tests 'tlc-test)]
    (shutdown-agents)
    (System/exit (if (zero? (+ fail error)) 0 1))))
