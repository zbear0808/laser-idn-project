# Stale closures

Two things go stale, and fixing one doesn't fix the other:

- **A callback outlives its render.** `:on-created`, `.setOnX`, `.addEventFilter` and native listeners are installed once per JavaFX node, and the node is reused. What the closure captured stays as it was then, even once the editor shows another item.
- **A queued event outlives its data.** An event map that carries a model can hold an old one by the time its handler runs. Replacing the closure with a map doesn't fix that.

**Signs:** a shortcut works when a dialog opens, then does nothing or edits old data after a change, while the button for the same command works; closing and reopening the dialog "fixes" it.

## What to do

| Where | Do |
|---|---|
| A control's handler prop | Use an event map with a stable ID and what the user did. The handler resolves the rest from its current `:state` |
| A listener that must be installed once | Put the current target in the desc's `:user-data` and read it from the node when the input comes, as [`commit-field`](../src/laser_show/views/components/commit_field.clj) does. Take plain input on the FX thread and call `events/dispatch!`: returning a map from a native listener does nothing |
| A timer or a delayed result | Stop the timer with its node. Match a result to the request, editor or document it was started for ([Identities for late results](CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app)) |

```clojure
;; the handler prop
{:fx/type :button
 :on-action {:event/type :list/clear-selection :component-id component-id}}

;; a listener installed once: the target comes from the node, not the closure
{:fx/type fx/ext-on-instance-lifecycle
 :desc {:fx/type :v-box :user-data {:component-id component-id}}
 :on-created
 (fn [node]
   (.setOnKeyPressed node
     (reify javafx.event.EventHandler
       (handle [_ e]
         (when (= javafx.scene.input.KeyCode/ESCAPE (.getCode e))
           (events/dispatch! {:event/type :list/clear-selection
                              :component-id (:component-id (.getUserData node))}))))))}
```

Don't have the render write the current values into an atom for the listener to read: a cache hit skips the render, a reopened node can miss its entry, and a retargeted one can look up the previous ID.

## Checking a fix

Keep the editor mounted, switch it from A to B, use the real input, and see that B changed and A didn't. Then close and reopen it: a cached description has to work on a new node too.
