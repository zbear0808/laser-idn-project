(ns laser-show.views.keys
  "Who a key press belongs to. The scene's trigger filter checks the focused
   editor's claimed keys. A component that handles keys for a whole region
   (a list) leaves them alone while someone is typing. Also the walk up a
   node's parents (lineage) these and the views' event handlers use, and the
   node a window's keyboard goes home to (set-home!) when a text box lets go."
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.event Event]
           [javafx.scene Node Scene]
           [javafx.scene.control ComboBoxBase Spinner TextInputControl]
           [javafx.scene.input KeyEvent MouseEvent]))

(defn lineage
  "node, its parent, its parent's … up to the root; empty when node isn't a
   Node (an event's target can be a Scene)."
  [node]
  (take-while #(instance? Node %) (iterate #(.getParent ^Node %) node)))

(defn- typed-into?
  [node]
  (boolean
   (or (instance? TextInputControl node)
       (and (instance? ComboBoxBase node) (.isEditable ^ComboBoxBase node))
       (and (instance? Spinner node) (.isEditable ^Spinner node)))))

(defn typing-target?
  "Is the key press going to something you type in: a text field or text
   area, an editable combo or spinner, or one's editor?"
  [^KeyEvent e]
  (typed-into? (.getTarget e)))

(defn set-home!
  "Makes node the one its window's keyboard returns to (go-home!). Call on
   the FX thread, once node is in its scene."
  [^Node node]
  (when-let [scene (.getScene node)]
    (.put (.getProperties scene) ::home node)))

(defn- scene-home
  ^Node [^Scene scene]
  (when-let [^Node home (.get (.getProperties scene) ::home)]
    (when (identical? scene (.getScene home))
      home)))

(defn home
  "The home of node's window (set-home!); nil when it has none, or it has
   left the window. Call on the FX thread."
  ^Node [^Node node]
  (some-> (.getScene node) scene-home))

(defn go-home!
  "Gives the keyboard to the home of node's window (home), if it has one.
   Call on the FX thread."
  [node]
  (some-> (home node) .requestFocus))

(defn- leave-to!
  [scene ^Node layout]
  (.requestFocus ^Node (or (scene-home scene) layout)))

(defn leave-text-field-on-click
  "An event filter for a window's layout: a press on nothing that takes the
   focus moves it out of a box you type in, to the window's home, or to the
   layout in a window without one."
  [^Event e]
  (when (= MouseEvent/MOUSE_PRESSED (.getEventType e))
    (let [^Node layout (.getSource e)]
      (when (typed-into? (some-> layout .getScene .getFocusOwner))
        (when-not (some #(.isFocusTraversable ^Node %)
                        (take-while #(not (identical? % layout)) (lineage (.getTarget e))))
          (leave-to! (.getScene layout) layout))))))

(defn take-focus-from-removed-owners!
  "When the focused node leaves layout's window (a rename that ends), the
   focus goes to the window's home, or to layout in a window without one."
  [^Node layout]
  (when-let [scene (.getScene layout)]
    (.addListener (.focusOwnerProperty scene)
                  ^ChangeListener
                  (reify ChangeListener
                    (changed [_ _ old _]
                      (when (and (instance? Node old) (nil? (.getScene ^Node old)))
                        (Platform/runLater #(leave-to! scene layout))))))))

(defn focus-within?
  "Is the focus on node or anywhere inside it?"
  [^Node node]
  (boolean (some-> node .isFocusWithin)))

(defn list-key-target?
  "Is the key press e one for the list at node: the focus inside it, and
   nobody typing?"
  [node e]
  (and (focus-within? node) (not (typing-target? e))))

(defn claim-keys!
  "Declare the bare keys node edits with (lower-case KeyCode enum names).
   Adds to any claims already on the node. Call on the FX thread."
  [^Node node key-ids]
  (when (seq key-ids)
    (let [props (.getProperties node)]
      (.put props ::claimed-keys (into (get props ::claimed-keys #{}) key-ids)))))

(defn set-key-claim-predicate!
  "For a reusable editor whose keys depend on its latest props or local
   selection. pred receives a key id; nil removes this dynamic claim only.
   Call on the FX thread."
  [^Node node pred]
  (if pred
    (.put (.getProperties node) ::claims-key? pred)
    (when (.hasProperties node)
      (.remove (.getProperties node) ::claims-key?))))

(defn- node-claims? [^Node node key-id]
  (when (.hasProperties node)
    (let [props (.getProperties node)]
      (or (contains? (get props ::claimed-keys) key-id)
          (when-let [pred (get props ::claims-key?)] (pred key-id))))))

(defn claims?
  "Does the focus owner, or any of its ancestors, edit with key-id?
   Call on the FX thread. A scene with no focus owner has no node claims."
  [^Node focus-owner key-id]
  (boolean (some #(node-claims? % key-id) (lineage focus-owner))))
