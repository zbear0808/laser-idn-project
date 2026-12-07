# Clojure File Refactoring Task

You are an expert Clojure developer. Your task is to refactor the provided Clojure file following the style guidelines below.

## Style Guidelines

### General Clojure Conventions

1. **Avoid left-nesting** - Don't do `((:get-fn x) arg)`, instead use `let` destructuring:
   ```clojure
   ;; Bad
   ((:set-selected! cell) true)
   
   ;; Good
   (let [{:keys [set-selected!]} cell]
     (set-selected! true))
   ```

2. **Prefer parameter maps** over many positional parameters for functions

3. **Threading macros**:
   - Thread-first `->` for map transformations (map as first param)
   - Thread-last `->>` for sequence operations (seq as last param)

4. **Avoid lazy evaluation** for time-sensitive operations:
   - Use `mapv` instead of `map`
   - Use transducers for chained operations

5. **Use `if-let` and `when-let`** instead of separate `let` + `if`:
   ```clojure
   ;; Bad
   (let [start-time (:start-time-ms @!state)]
     (if start-time
       (- (System/currentTimeMillis) start-time)
       0))
   
   ;; Good
   (if-let [start-time (:start-time-ms @!state)]
     (- (System/currentTimeMillis) start-time)
     0)
   ```

6. **Combine nested `let` bindings** when they're redundant

7. **Extract repeated map accesses** into `let` bindings with destructuring

8. **Use function parameter defaults** instead of `(or value default)` patterns

9. **Naming conventions**:
   - Boolean keywords should end with `?` (e.g., `:active?`)
   - Boolean symbols should end with `?` (e.g., `active?`)

10. **Comments say why, not what** - Code should be self-documenting through clear naming. Delete comments that restate the code, section headers and history; keep the ones that give a reason (a JavaFX quirk, a spec rule, a thread-safety argument)

### Utility Functions Available

The project has utility functions in `laser-show.common.util` (aliased as `u`).
Prefer these eager versions over lazy equivalents:

**Collection operations:**
- `u/mapv-indexed` - eager map-indexed
- `u/keepv` - eager keep
- `u/keepv-indexed` - eager keep-indexed  
- `u/removev` - eager remove
- `u/filterv-indexed` - eager filter-indexed
- `u/removev-indexed` - eager remove-indexed
- `u/consv` - cons returning vector
- `u/concatv` - concat returning vector
- `u/mapcatv` - mapcat returning vector

**Map operations:**
- `u/map-into` - build maps from collections: `(u/map-into :id items)` or `(u/map-into :id :name items)`
- `u/assoc-some` - assoc only non-nil values
- `u/filter-keys` / `u/filter-vals` - filter map by key/value predicate
- `u/remove-keys` / `u/remove-vals` - remove from map by key/value predicate
- `u/merge-in` - merge into nested path

**Other:**
- `u/clamp` - numeric clamping with optional bounds
- `u/->map` - quick map from symbols: `(u/->map a b c)` => `{:a a :b b :c c}`
- `u/->map&` - same but allows extra kvs: `(u/->map& a b :c 42)`

### cljfx-Specific Guidelines (for UI files)

- In a component, subscribe through its **supplied `:fx/context`**. Use `fx/sub-val` for cheap, narrow lookups and `fx/sub-ctx` with stable functions and arguments for derived values. A global state helper or atom deref is not a render dependency.
- Finish subscription reads before the function returns. Don't let a lazy sequence, event handler or timer read a captured bound context later. Children declared with `:fx/type` receive their own context; give them IDs and ordinary props, not the parent's context.
- Keep rendering pure. A cached description may be reused without running its function. For a native listener that outlives a render, read the current target from the node's declarative `:user-data` and clean up with the node.
- Use `fx/ext-let-refs` and `fx/ext-get-ref` for shared component instances
- Prefer custom style classes over default JavaFX classes

### State Management

- Send an event with the entity ID and the value the user changed. Resolve current data in the handler's `:state` co-effect and return `:state`/effects. Use a map as the cljfx listener or explicitly dispatch from a function listener. Extract plain values from native events on the FX thread; don't store a JavaFX event or replace an entity from a rendered snapshot.
- Only the event pipeline writes the app database. Workers publish completion events matched to their request. Shared UI and document state belong in the database; node-local gestures and high-frequency frame/device data can stay with their owners. Services and REPL diagnostics may use `state/get-raw-state` with pure extractors.
- See [Reactive state in this app](../docs/CLJFX_STATE_MANAGEMENT.md#reactive-state-in-this-app).

## Instructions

1. Refactor the file to follow all guidelines above
2. Add `[laser-show.common.util :as u]` to requires if using utility functions (if not already present)
3. Preserve all functionality - this is refactoring, not rewriting
4. Improve readability and reduce unnecessary complexity
5. Fix any anti-patterns you identify

## File to Refactor

**Path:** {{FILE_PATH}}

```clojure
{{FILE_CONTENT}}
```

## Output Format

First, briefly list the significant changes you made (2-5 bullet points).

Then provide the complete refactored file in a code block:

```clojure
;; Your refactored code here
```

Do not use placeholders like "rest of code unchanged" - provide the COMPLETE file.
