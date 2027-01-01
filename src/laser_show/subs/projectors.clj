(ns laser-show.subs.projectors
  "The UI's reads of the lasers: streaming status, connection, discovery,
   output drivers and add-ons, calibration, and the Rig tab's cards and
   checks."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.animation.safety :as safety]
            [laser-show.idn.host :as idn-host]
            [laser-show.output.driver :as driver]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.rig-check :as rig-check]
            [laser-show.state.extractors :as ex]
            [laser-show.status.lead-test :as lead-test-words]
            [laser-show.status.words :as words]
            [laser-show.subs :as subs]))

(defn stream-on?
  "Is Stream on: what the user asked for, whatever streams yet?"
  [context]
  (boolean (fx/sub-val context get-in [:backend :streaming :running?])))

(defn streaming-status
  "The output runtime's last published status ([:backend :streaming :status],
   nil when nothing runs), see backend/output_runtime.clj status."
  [context]
  (fx/sub-val context get-in [:backend :streaming :status]))

(defn projector-output-status
  "{:state :streaming|:starting|:error :fps :error} of one projector, or nil
   when it isn't streaming."
  [context projector-id]
  (get-in (fx/sub-ctx context streaming-status) [:projectors projector-id]))

(defn projector-load
  "What the fit guard made of projector-id's frames, for its card: {:load
   {:points-in :points :budget :min-fps … :regions} :low? bool}, or nil while
   it isn't streaming one (output-runtime/status)."
  [context projector-id]
  (let [{:keys [load low?]} (fx/sub-ctx context projector-output-status projector-id)]
    (when load
      {:load load :low? (boolean low?)})))

(defn connection-status-of
  "The streaming status: {:running? :state (:stopped :stopping :starting :mixed :streaming
   :error :idle) :status-text :retiring? :all-failing? :errors}, :errors in words
   (words/laser-error). Only a :streaming report counts as streaming; lasers is the rig's."
  [running? {:keys [engines wanted pending? projectors] :as status} lasers]
  (let [wanted (or wanted 0)
        {streaming :streaming starting :starting :or {streaming 0 starting 0}}
        (frequencies (map :state (vals projectors)))
        errors (if running?
                 (into []
                       (keep (fn [[id status]]
                               (let [laser (get lasers id)]
                                 (:text (words/laser-error status (assoc (select-keys laser [:host :port])
                                                                         :name (rig/display-name laser id)))))))
                       (sort-by key projectors))
                 [])
        retiring? (> (count projectors) wanted)
        settled? (and (some? status) (not pending?) (= wanted (count projectors)))
        ratio (when (and settled? (pos? wanted))
                (str (if (pos? streaming)
                       (str "Streaming to " streaming " of " wanted)
                       (str "0 of " wanted " streaming"))
                     (when (pos? starting) (str " · " starting " starting"))))
        state (cond
                (not running?) (if (pos? (or engines 0)) :stopping :stopped)
                (seq errors) :error
                (not settled?) :starting
                (zero? wanted) :idle
                (= streaming wanted) :streaming
                (and (pos? streaming) (= wanted (+ streaming starting))) :mixed
                :else :starting)]
    {:running? running?
     :state state
     :errors errors
     :retiring? retiring?
     :all-failing? (and settled? (pos? wanted) (= wanted (count errors)))
     :status-text (case state
                    :stopped "Not streaming"
                    :stopping "Stopping…"
                    :idle "No projectors enabled"
                    :starting (if (or (pos? streaming) retiring?)
                                "Updating outputs…"
                                "Starting…")
                    (:mixed :streaming) ratio
                    :error (str (or ratio "Updating outputs…")
                                " · " (count errors) (if (= 1 (count errors)) " error" " errors")))}))

(defn connection-status
  "The streaming status (connection-status-of): from
   [:backend :streaming :running?], streaming-status and the rig's
   projectors."
  [context]
  (connection-status-of (fx/sub-ctx context stream-on?)
                        (fx/sub-ctx context streaming-status)
                        (fx/sub-val context :projectors)))

(defn projectors-list
  "Get list of configured projectors as [{:id :proj-1 :name ...} ...].
   Sorted by service-id (projectors with no service-id or 0 first).
   Depends on: projectors domain (which IS the map of projector-id -> config)"
  [context]
  (let [items (fx/sub-val context :projectors)]
    (->> items
         (mapv (fn [[id config]] (assoc config :id id)))
         (sort-by (fn [proj] [(rig/output-number (:service-id proj))])))))

(defn- active-projector-id
  [context]
  (:active-projector (fx/sub-val context :projector-ui)))

(defn active-projector
  "The selected projector's config with its :id; nil when none is selected
   or the id has no projector (an undo took it away)."
  [context]
  (let [active-id (:active-projector (fx/sub-val context :projector-ui))
        projector (when active-id (get (fx/sub-val context :projectors) active-id))]
    (when projector
      (assoc projector :id active-id))))

(defn- discovered-devices
  [context]
  (:discovered-devices (fx/sub-val context :projector-ui) []))

(defn projector-scanning?
  "Check if a device scan is in progress.
   Depends on: projector-ui domain"
  [context]
  (:scanning? (fx/sub-val context :projector-ui) false))

(defn- driver-descriptors
  [context]
  (fx/sub-val context get-in [:backend :output :drivers]))

(defn driver-descriptor
  "The descriptor of output driver id, or nil when it isn't installed."
  [context id]
  (get (fx/sub-ctx context driver-descriptors) id))

(defn add-manual-types
  "What the Add Projector dialog's Type offers: [{:id :name}], IDN first,
   then the other installed drivers by name."
  [context]
  (->> (vals (fx/sub-ctx context driver-descriptors))
       (map #(select-keys % [:id :name]))
       (sort-by (fn [{:keys [id name]}] [(if (= :idn id) 0 1) (str/lower-case (str name)) (str id)]))
       vec))

(defn add-manual-form
  "The Add Projector form as typed: {:driver :descriptor :fields :inputs :config :errors :host-warning
   :can-add? :default-name}, :errors driver/coerce-config's, :host-warning about an IDN host more than
   one unit takes; Add needs an installed driver and no error. IDN's :default-name is nil: its host."
  [context]
  (let [{:keys [driver-config] :as data} (fx/sub-ctx context subs/dialog-data :add-projector-manual)
        id (rig/driver-id data)
        idn? (= :idn id)
        descriptor (fx/sub-ctx context driver-descriptor id)
        fields (:fields descriptor [])
        inputs (or driver-config {})
        {:keys [config errors]} (driver/coerce-config fields inputs)
        shared (when idn? (idn-host/typed-shared (:host config) (fx/sub-val context ex/known-interfaces)))]
    (cond-> {:driver id
             :descriptor descriptor
             :fields fields
             :inputs inputs
             :config config
             :errors errors
             :can-add? (boolean (and descriptor (empty? errors)))
             :default-name (when-not idn?
                             (driver/default-projector-name (fx/sub-val context :projectors) descriptor id))}
      shared (assoc :host-warning (words/shared-host-text shared)))))

(defn projector-driver
  "projector-id's output driver as its settings show it: {:driver :idn?
   :installed? :name :fields :config :summary}, :config driver/stored-config's;
   nil for an unknown projector."
  [context projector-id]
  (when-let [p (fx/sub-val context get-in [:projectors projector-id])]
    (let [id (rig/driver-id p)
          descriptors (fx/sub-ctx context driver-descriptors)
          d (get descriptors id)]
      {:driver id
       :idn? (= :idn id)
       :installed? (or (= :idn id) (some? d))
       :name (or (:name d) (if (= :idn id) "IDN" (subs (str id) 1)))
       :fields (:fields d [])
       :config (if d (merge (driver/field-defaults (:fields d)) (driver/stored-config p)) (driver/stored-config p))
       :summary (driver/summary p descriptors)})))

(defn- info-value-text [v]
  (cond
    (keyword? v) (name v)
    (double? v) (if (== v (Math/rint v)) (str (long v)) (format "%.1f" v))
    :else (str v)))

(defn driver-info-text
  "A driver's :driver-info as one line: its plain entries, by key, joined
   by \" · \" (\"buffer-ms 40 · scan-rate 30303\"); nil when none."
  [info]
  (when (map? info)
    (let [entries (->> info
                       (filter (fn [[_ v]] (or (string? v) (keyword? v) (number? v) (boolean? v))))
                       (sort-by (comp str key))
                       (map (fn [[k v]] (str (if (keyword? k) (name k) k) " " (info-value-text v)))))]
      (when (seq entries)
        (str/join " · " entries)))))

(defn projector-driver-info
  "driver-info-text of projector-id's :driver-info, or nil."
  [context projector-id]
  (driver-info-text (:driver-info (fx/sub-ctx context projector-output-status projector-id))))

(defn computer-lead-ms
  "This computer's lead, for the lasers without one of their own."
  [context]
  (fx/sub-val context ex/computer-lead-ms))

(defn- lead-test-facts
  [context]
  {:projectors (fx/sub-val context :projectors)
   :config {:output (fx/sub-val context get-in [:config :output])}
   :backend {:output {:drivers (fx/sub-val context get-in [:backend :output :drivers])}
             :streaming {:running? (fx/sub-val context get-in [:backend :streaming :running?])}}})

(defn lead-test
  "Settings → Buffer (status.lead-test's texts): {:now :why-not :running :result :what-it-does
   :caveat}, :running while the test runs, :result once it has ended."
  [context]
  (let [facts (fx/sub-ctx context lead-test-facts)
        {:keys [phase result] :as run} (fx/sub-val context get-in [:backend :lead-test])]
    {:now (lead-test-words/now-texts facts (fx/sub-ctx context computer-lead-ms))
     :why-not (lead-test-words/why-not facts)
     :running (when (= :running phase) (lead-test-words/progress run))
     :result (when (= :done phase) (lead-test-words/result-texts result))
     :what-it-does lead-test-words/what-it-does
     :caveat lead-test-words/caveat}))

(defn addons-dir
  "The add-ons folder's path as the OS writes it (written by :addons/loaded).
   Depends on: backend domain"
  [context]
  (fx/sub-val context get-in [:backend :output :dir]))

(defn- source-file-name
  [source]
  (-> (str source)
      (str/replace #"!/laser-show-addon\.edn$" "")
      (str/split #"[/\\]")
      last))

(defn- named-ids
  [descriptors ids]
  (when (seq ids)
    (str/join ", " (for [id ids]
                     (if-let [n (get-in descriptors [id :name])]
                       (str n " (" id ")")
                       (str id))))))

(defn addon-rows
  "Settings → Add-ons: a row per add-on the loader tried, in its order:
   {:title :state :state-text :drivers :exporters :file}."
  [context]
  (let [descriptors (fx/sub-ctx context driver-descriptors)
        exporter-descriptors (fx/sub-val context get-in [:backend :output :exporters])]
    (mapv (fn [{:keys [state error drivers exporters source] :as status}]
            (let [file (source-file-name source)]
              {:title (driver/addon-title status file)
               :state state
               :state-text (case state
                             :loaded "Loaded"
                             :skipped (str "Skipped: " error)
                             (str "Failed: " error))
               :drivers (named-ids descriptors drivers)
               :exporters (named-ids exporter-descriptors exporters)
               :file file}))
          (fx/sub-val context get-in [:backend :output :addons]))))

(defn pending-install-rows
  "Settings → Add-ons: the jars Install add-on… copied in since startup,
   {:title :state-text :file}.
   Depends on: backend domain"
  [context]
  (mapv (fn [{:keys [file] :as pending}]
          (let [file-name (source-file-name file)]
            {:title (driver/addon-title pending file-name)
             :state-text "Installed, loads at next start"
             :file file-name}))
        (fx/sub-val context get-in [:backend :output :pending-installs])))

(defn calibrating-projector-id
  "Get the ID of the projector currently in calibration mode.
   Returns nil if no projector is calibrating.
   Depends on: projector-ui domain"
  [context]
  (fx/sub-val context get-in [:projector-ui :calibrating-projector-id]))

(defn calibration-brightness
  "Get the current calibration test pattern brightness.
   Depends on: projector-ui domain"
  [context]
  (fx/sub-val context get-in [:projector-ui :calibration-brightness]))

(defn calibration-warp-grid-effect
  "The Grid Warp effect ID whose mesh size sets projector-id's test pattern
   grid while calibrating, or nil."
  [context projector-id]
  (fx/sub-val context get-in [:projector-ui :calibration-warp-grid projector-id]))

(defn projector-effect-ui-state
  "projector-id's effect chain UI state: {:ui-modes {effect-id modes}}
   (animation.chain-paths/ui-key). Its selection is list-ui's."
  [context projector-id]
  (get-in (fx/sub-val context :ui)
          [:projector-effect-ui-state projector-id]
          {:ui-modes {}}))

(defn projector-effect-chain
  "Get the effects chain for a specific projector.
   Depends on: that projector's chain only"
  [context projector-id]
  (fx/sub-val context get-in [:chains :projector-effects projector-id :items] []))

(defn- found-outputs
  [devices]
  (into #{} (mapcat (fn [{:keys [driver address services device-key outputs] :as device}]
                      (cond
                        (not (rig/idn? device)) (map (fn [o] [driver device-key (:output-id o)]) outputs)
                        (seq services) (map (fn [s] [address (rig/output-number (:service-id s))]) services)
                        :else [[address 0]])))
        devices))

(defn projector-reach
  "{id reach}: the last address check of each projector that exists ([:rig-ui :reach]),
   without one of a host it no longer has."
  [context]
  (let [projectors (fx/sub-val context :projectors)]
    (into {}
          (filter (fn [[id reach]] (idn-host/check-of (get-in projectors [id :host]) reach)))
          (fx/sub-val context get-in [:rig-ui :reach]))))

(defn- card-zone
  [p]
  (let [zone (safety/readable (:safety p))]
    (cond
      (not (rig/zone-set? p)) :never-set
      (nil? zone) :unreadable
      (= safety/default-safety zone) :whole
      :else :set)))

(defn rig-cards
  "One map per rig strip card, in rig order: {:id :position :name :host :port :reach :shared-host :service-id
   :driver :driver-installed? :host-label :address-lines :enabled? :excluded? :tags :identity :selected?
   :found? :multi-output? :device-key :identifiable? :limit :blocked-areas :audience? :zone :blocked}."
  [context]
  (let [projectors (fx/sub-val context :projectors)
        descriptors (fx/sub-ctx context driver-descriptors)
        inputs (rig/rig-inputs {:projectors projectors :rig (fx/sub-val context :rig)})
        position (zipmap (rig/e-order inputs) (iterate inc 1))
        selected (fx/sub-ctx context active-projector-id)
        found (when (fx/sub-val context get-in [:rig-ui :scanned?])
                (found-outputs (fx/sub-ctx context discovered-devices)))
        devices (frequencies (keep #(some-> (rig/output-key %) pop) (vals projectors)))
        reaches (fx/sub-ctx context projector-reach)
        interfaces (fx/sub-val context ex/known-interfaces)]
    (mapv (fn [id]
            (let [{:keys [host port service-id tags] :as p} (get projectors id)
                  zone (safety/readable (:safety p))
                  driver-id (rig/driver-id p)
                  idn (= :idn driver-id)
                  output (rig/output-key p)
                  reach (get reaches id)
                  shared-host (when idn (idn-host/shared-host host reach interfaces))
                  looked-for? (if idn (nil? shared-host) (and output (get-in descriptors [driver-id :discover?])))]
              {:id id
               :position (position id)
               :name (rig/display-name (get projectors id) id)
               :host host
               :port (when idn port)
               :reach reach
               :shared-host shared-host
               :service-id service-id
               :driver driver-id
               :driver-installed? (or idn (contains? descriptors driver-id))
               :host-label (driver/summary p descriptors)
               :address-lines (driver/summary-parts p descriptors)
               :enabled? (rig/enabled? p)
               :excluded? (true? (:exclude-from-all? p))
               :tags (set tags)
               :identity (rig/identity-label p)
               :selected? (= id selected)
               :found? (or (nil? found) (not looked-for?) (contains? found output) (= :answering (:state reach)))
               :multi-output? (< 1 (get devices (some-> output pop) 0))
               :device-key (when-not idn (second output))
               :identifiable? (or (not idn) (not (str/blank? (str host))))
               :limit (:limit zone)
               :blocked-areas (:blocked zone)
               :audience? (rig/audience? p)
               :zone (card-zone p)
               :blocked (count (:blocked zone))}))
          (:order inputs))))

(defn- rig-check-inputs
  [context]
  {:projectors (fx/sub-val context :projectors)
   :rig (fx/sub-val context :rig)
   :projector-ui {:calibrating-projector-id (fx/sub-val context get-in [:projector-ui :calibrating-projector-id])}
   :rig-ui {:looked-at (fx/sub-val context get-in [:rig-ui :looked-at])
            :last-scan (fx/sub-val context get-in [:rig-ui :last-scan])
            :reach (fx/sub-val context get-in [:rig-ui :reach])}
   :backend {:streaming {:running? (fx/sub-val context get-in [:backend :streaming :running?])}}})

(defn rig-problems
  "Check rig's rows (routing.rig-check/problems), worked out again only when
   what it reads changes."
  [context]
  (rig-check/problems (fx/sub-ctx context rig-check-inputs)))

(defn rig-matrix
  "The group rows under the cards (routing.rig/matrix): {:columns [id …]
   :rows [{:id :name :color :kind :cells {id mark}}]}."
  [context]
  (rig/matrix {:projectors (fx/sub-val context :projectors)
               :rig (fx/sub-val context :rig)
               :zone-groups (fx/sub-val context :zone-groups)}))

(defn rig-settings
  "The middle laser and the split width as the strip offers them: {:middle
   :split-width :n (lasers in E) :middle-on? (n is 3, 5, 7…) :split-on? (one
   laser, or the middle split or in both)}."
  [context]
  (let [inputs (rig/rig-inputs {:projectors (fx/sub-val context :projectors) :rig (fx/sub-val context :rig)})
        n (count (rig/e-order inputs))
        middle (:middle inputs)
        middle-on? (and (odd? n) (<= 3 n))]
    {:middle middle
     :split-width (:split-width inputs)
     :n n
     :middle-on? middle-on?
     :split-on? (or (= 1 n) (and middle-on? (contains? #{:split :both} middle)))
     :middle-name (when middle-on?
                    (let [id (nth (rig/e-order inputs) (quot n 2))]
                      (rig/display-name (get (fx/sub-val context :projectors) id) id)))}))
