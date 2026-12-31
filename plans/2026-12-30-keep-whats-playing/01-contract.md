# Contract: a saved look

**Status:** Proposed (2026-12-30)   **Last verified against:** 475e97221
**Depends on:** 2026-12-30-keep-whats-playing   **Supersedes:** none

What `:grid/save-playing` writes at `[:chains :cue-chains id]`, and so in `content.edn` and a cue file. `#1` … stand for new uuids.

## P1: no new key

Playing: Box (no target, in a column set to Left) and X (target Right).

```clojure
{:name "Box + X"
 :items [{:type :group :id #1 :name "Box" :enabled? true :collapsed? false
          :target :auto/left
          :items [{:type :preset :id #2 :preset-id :square :params {…} :effects [] :enabled? true}]}
         {:type :group :id #3 :name "X" :enabled? true :collapsed? false
          :target :auto/right
          :items [{…} {…}]}]}
```

Box steps between Left and Right instead. Its group has no target, so it follows the cue's steps:

```clojure
{:name "Box + X"
 :target-steps {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 1.0 …}
 :items [{:type :group :name "Box" …}
         {:type :group :name "X" :target :auto/right …}]}
```

- `:speed` and `:reroutes` are on the cue, and only when every part had the same.
- A Box that steps and also has a `:target` of its own: that goes on the cue beside the steps, as it was.

## P2: two new keys on a group

```clojure
{:type :group :name "Box" :target :all :speed 2.0 :beat-offset 8.0 :items […]}
```

| Key | Range | Missing, or not a finite number |
|---|---|---|
| `:speed` | 0.25 to 4.0, clamped | 1.0 |
| `:beat-offset` | 0 or more, clamped | 0.0 |

A group in a group: the inner one counts on the outer one's clock.

| The cue's clock | Group | Its items' clock |
|---|---|---|
| 3 beats, 1500 ms, 120 BPM | `:speed 2.0 :beat-offset 8.0` | 14 beats, 7000 ms |
| 3 beats, 1500 ms, 120 BPM | neither | 3 beats, 1500 ms, the same map |
| 3 beats and 0.25 of glide | `:speed 2.0` | 6 beats, 6.25 with the glide |

## P3: no new key

`:effects` on each group, and `:reroutes` on the cue, both as they are today.

## Pins

- What must not change: groups without the new keys, held by `laser-show.services.frame-service-test/replay-show-frames-golden-test`. It exists and stays.
- What a look must match: `laser-show.services.frame-service-test/a-saved-look-draws-what-played-test`, from P1 on. It's a lasting test, so there is no pin to delete.
