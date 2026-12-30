(ns laser-show.views.key-triggers
  "Keyboard input for the main window and non-modal editors. A capture filter, before
   controls and menu accelerators, asks keyboard/decide whether a press is the router's or
   the focused editor's. A closed drop-down sends its press on again: the same press until
   the first is over. An Escape the menu bar takes with no menu open goes on to the focus."
  (:require [cljfx.api :as fx]
            [laser-show.events.core :as events]
            [laser-show.input.events :as input-events]
            [laser-show.input.keyboard :as keyboard]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.views.keys :as keys]
            [laser-show.views.popups :as popups])
  (:import [javafx.beans.value ChangeListener]
           [javafx.event Event EventDispatcher EventHandler]
           [javafx.scene Scene]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.stage Window]))

(defn- modifiers [^KeyEvent e]
  (cond-> #{}
    (.isControlDown e) (conj :ctrl)
    (.isMetaDown e) (conj :meta)
    (.isAltDown e) (conj :alt)
    (.isShiftDown e) (conj :shift)))

(defn- release-all!
  [held]
  (let [before @held]
    (vreset! held {})
    (doseq [[id owner] before :when (= :binding owner)]
      (router/dispatch! (input-events/trigger :keyboard id :released)))))

(defn- handle-key! [^Scene scene held window-keys ^KeyEvent e]
  (let [phase (if (= KeyEvent/KEY_PRESSED (.getEventType e)) :pressed :released)
        id (keyboard/key-id (.name (.getCode e)))
        s (state/get-raw-state)
        event (input-events/trigger :keyboard id phase)
        holder (get @held id)
        owner (when-not (and (= :passing holder) (= :pressed phase)) holder)
        enabled? (get-in s [:backend :input :keyboard :enabled?] true)
        typing? (keys/typing-target? e)
        mods (modifiers e)
        window-key (get window-keys id)
        recording? (some? (get-in s [:recording :session]))
        claimed? (and (or (some? window-key) (not recording?)) (keys/claims? (.getFocusOwner scene) id))
        attempt (get-in s [:ui :input-learn :active])
        learning (when (and attempt (not= :settings (:owner attempt))) (:capture attempt))
        {:keys [consume? emit cancel-learn?]}
        (keyboard/decide {:key-id id :phase phase :enabled? enabled? :modifiers mods
                          :text-target? typing? :claimed? claimed? :window-key? (some? window-key) :held? (some? owner) :learning learning
                          :bound? (and enabled? (= :pressed phase) (nil? owner) (nil? learning)
                                       (not typing?) (not claimed?) (nil? window-key) (bindings/bound? s event))})]
    (when consume? (.consume e))
    (when cancel-learn?
      (events/dispatch! (merge {:event/type :input/cancel-learn} (select-keys attempt [:learn-id :document-id]))))
    (case emit
      :hold (vswap! held assoc id (if consume? :passed :passing))
      :window (do (vswap! held assoc id :window)
                  (window-key e))
      :pressed (do (vswap! held assoc id (if (= :press learning) :learn :binding))
                   (router/dispatch! (cond-> event (= :press learning) (assoc :learn-only? true))))
      :released (do (vswap! held dissoc id)
                    (when (= :binding owner) (router/dispatch! event)))
      nil)))

(defn- passed
  [held]
  (update-vals held #(if (= :passing %) :passed %)))

(defn- plain-escape?
  [^KeyEvent e]
  (and (= KeyEvent/KEY_PRESSED (.getEventType e)) (= KeyCode/ESCAPE (.getCode e)) (empty? (modifiers e))))

(defn- menu-dispatcher
  [menu? ^EventDispatcher dispatcher]
  (reify EventDispatcher
    (dispatchEvent [_ e chain]
      (when (instance? KeyEvent e)
        (vreset! menu? (popups/menu-open?)))
      (.dispatchEvent dispatcher e chain))))

(defn- send-escape-on!
  [^Scene scene]
  (Event/fireEvent (or (.getFocusOwner scene) scene)
                   (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/ESCAPE false false false false)))

(defn- press-dispatcher
  [scene held menu? ^EventDispatcher dispatcher]
  (let [depth (volatile! 0)
        reached? (volatile! false)
        reach (reify EventDispatcher
                (dispatchEvent [_ e chain]
                  (vreset! reached? true)
                  (.dispatchEvent chain e)))
        menu-bar-took? (fn [e]
                         (and (= 1 (long @depth)) (plain-escape? e) (not @reached?) (not @menu?)
                              (= :passing (:escape @held))))]
    (reify EventDispatcher
      (dispatchEvent [_ e chain]
        (if (instance? KeyEvent e)
          (try
            (when (zero? (long @depth)) (vreset! reached? false))
            (vswap! depth inc)
            (let [result (.dispatchEvent dispatcher e (.prepend chain reach))]
              (when (menu-bar-took? e) (send-escape-on! scene))
              result)
            (finally
              (when (zero? (long (vswap! depth dec)))
                (vswap! held passed))))
          (.dispatchEvent dispatcher e chain))))))

(defn- uninstall! [^Scene scene]
  (when-let [cleanup (.remove (.getProperties scene) ::cleanup)] (cleanup)))

(defn- install! [^Scene scene window-keys]
  (let [held (volatile! {})
        menu? (volatile! false)
        window-dispatcher (volatile! nil)
        filter (reify EventHandler (handle [_ e] (handle-key! scene held window-keys e)))
        blur (reify ChangeListener
               (changed [_ _ _ focused?] (when-not focused? (release-all! held))))
        attach (fn [^Window w]
                 (when w
                   (.addListener (.focusedProperty w) ^ChangeListener blur)
                   (.setEventDispatcher w (menu-dispatcher menu? (vreset! window-dispatcher (.getEventDispatcher w))))))
        detach (fn [^Window w]
                 (when w
                   (.removeListener (.focusedProperty w) ^ChangeListener blur)
                   (.setEventDispatcher w @window-dispatcher)))
        window-change (reify ChangeListener
                        (changed [_ _ old new]
                          (detach old)
                          (release-all! held)
                          (attach new)))
        dispatcher (.getEventDispatcher scene)]
    (.setEventDispatcher scene (press-dispatcher scene held menu? dispatcher))
    (.addEventFilter scene KeyEvent/KEY_PRESSED filter)
    (.addEventFilter scene KeyEvent/KEY_RELEASED filter)
    (.addListener (.windowProperty scene) ^ChangeListener window-change)
    (attach (.getWindow scene))
    (.put (.getProperties scene) ::cleanup
          (fn []
            (.setEventDispatcher scene dispatcher)
            (.removeEventFilter scene KeyEvent/KEY_PRESSED filter)
            (.removeEventFilter scene KeyEvent/KEY_RELEASED filter)
            (.removeListener (.windowProperty scene) ^ChangeListener window-change)
            (detach (.getWindow scene))
            (release-all! held)))))

(defn wrap-scene
  "Install once on this scene, remove on disposal. window-keys are the keys
   the whole window has a use for (Space in the timeline editor), key id →
   a fn of the press, run once per press before the focused control sees it."
  [scene window-keys]
  {:fx/type fx/ext-on-instance-lifecycle
   :desc scene
   :on-created #(install! % window-keys)
   :on-advanced (fn [old new] (uninstall! old) (install! new window-keys))
   :on-deleted uninstall!})
