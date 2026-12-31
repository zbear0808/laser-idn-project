# Live sliders: the data

For [`00-plan.md`](00-plan.md). Every level is 0.0 to 1.0, in the input store and in `:faders`.

## 1. What is saved (P3)

`[:config :input :macro-map]`, one control for each slot. New: the values `:size`, `:x` and `:y`.

```clojure
{[:midi "APC40 mkII" 0 7]  :slider-1   ; as today
 [:midi "APC40 mkII" 0 48] :size
 [:osc "/live/x"]          :x}
```

**Pin:** `persistent-test` already round-trips `:macro-map`, and gets a `:size` row in the same commit. No golden or migration is needed. On-screen levels are never saved.

## 2. Where a slot's level comes from (P1)

The learned control's value if it has one, else the on-screen level of the open document, else none (the Fader's **Until moved**; size and position at rest).

`d` is the open document's id.

| Store | Macro map | `:faders` |
|---|---|---|
| `{}` | `{}` | `{}` |
| `{[:screen d :slider-1] 0.4}` | `{}` | `{:slider-1 0.4}` |
| `{[:screen other :slider-1] 0.4}` | `{}` | `{}` |
| `{[:screen d :slider-1] 0.4, [:midi 0 7] 0.9}` | `{[:midi 0 7] :slider-1}` | `{:slider-1 0.9}` |
| `{[:screen d :slider-1] 0.4}` | `{[:midi 0 7] :slider-1}` | `{:slider-1 0.4}` |

What a drag to 0.4 writes (`hand-keys`):

| Learned for the slot | Keys |
|---|---|
| nothing | `[[:screen d :slider-1]]` |
| `[:midi 0 7]` | `[[:midi 0 7]]` |

- Newest hand wins: drag 0.4, CC 0.9, drag 0.3 gives 0.4, 0.9, 0.3.
- Back to rest removes the `:screen` key. With a control learned, it writes the rest level to that control's key.
- After **Clear Fader** the slot has the last level set on screen before the learn, if any, else none.
- A drag never reaches the input router, so it can't be learned as a control.
- With no `:screen` key and nothing learned, `:input-values` is the store's own map: no garbage each tick.

## 3. What size and position do (P2)

`hand-effects`: size = 0.1 + 0.9 × level; move = 2 × level − 1. Rest: `:size` 1.0, `:x` and `:y` 0.5. A level that isn't finite counts as rest; others are clamped to 0..1.

| Levels | Effects, in order |
|---|---|
| `{}` or all at rest | nil |
| `{:size 0.0}` | Scale 0.1 |
| `{:size 0.4444}` | Scale 0.5 |
| `{:x 0.75}` | Translate x 0.5, Clip −1..1 |
| `{:size 0.4444 :y 0.25}` | Scale 0.5, Translate y −0.5, Clip −1..1 |
| `{:size ##NaN}` | nil |

- Scale and Translate carry `:clamp-after? false`, so Clip sees the points that left before they are clamped to the edge.
- Each is `made-each-tick`.
- Order in a tick: the effects grid, size, position, clip, the Masters. The safety zone is later and unchanged.
- Each target's picture shrinks towards the middle of that target, and moves within it.

## 4. One cue (P4)

`[:screen slot run-id]`, for `:slider-1 :size :x :y`. Run ids are unique, so no document id is needed, and a cue started again is at rest. The cue's own levels act first, then the row's levels for everything act on the result: a cue at size 50 % under everything at 50 % draws at 25 %, and brightness multiplies the same way.
