# Pose lane: keyframes as a lane on the timeline

**Status:** In progress (2026-12-28)   **Last verified against:** `f7e36fd0a`
**Depends on:** none   **Supersedes:** none   **Related findings:** none

## Start here

The owner's ask (2026-12-28): the old keyframe behaviour, one point holding every parameter, with the timeline's look, for Warp, Corner Pin, Translate, Scale and Set Color. D1–D3 answered, all ★. Next is the build.

- **Data:** no new format. A pose lane shows a clip effect's `:keyframe-modulator` while it is timed in beats from its clip's start (`poses/posed?`). It plays on the clip's own beats already (`playback/clip-timing-ctx`, `timeline/playback.clj`). A beat is `position × :period`; an edit past the period grows it and rescales the positions, so no pose moves.
- **D1:** an effect whose visual editor sets several values (`effects/posable?`) starts with a pose lane, others with curves; switchable while empty (`:lane-styles`, editor view, session only). An empty lane leaves the effect alone, so ∿ still works; the first pose turns keyframes on.
- **D2:** importing a cue keeps those effects' timed keyframes as poses, seconds read as beats; others become curves as before.
- **D3:** the lane's menu loops the poses every n beats, never shorter than the last pose.
- **Editing:** a click selects a pose and its clip, so its card edits it; drag moves it, and those selected with it; double-click adds, or removes the one there; Shift-click and a sweep select several; Delete, copy, paste, arrows and Shape act on them. ◆ on the card adds a pose at the insert marker. Automate can still give one parameter its own curve, which wins. "Split into Curves" is one way.
- **Not included:** tracks' and folders' effects. They run on the show's unwrapped beats, so poses played once would hold their last after the show loops.

## Rules to keep

1. An edit of the lane changes no pose's beat but those moved.
2. The preview of a drag equals its commit; each edit is one undo step.
3. Deleting every pose leaves the effect playing the first deleted one's values.

## Tests

`poses-test`, `keyframe-curves-test`, `layout-test`, `gesture-test`, `canvas-input-test`, `timeline-handlers-test`, `shows-handlers-test`; TestFX `timeline-automation-test/pose-lane-test`.
