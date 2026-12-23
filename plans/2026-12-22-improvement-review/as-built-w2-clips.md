# As built: the clips lane of wave 2 (2.4, D4 A)

**Branch:** `improvement-review/w2-clips`, from `34dec829`

## Brief: what a clip's time is

A clip's time in seconds is the real time its show has played since the clip's first beat (its start less its offset). A seek, a restart and a loop wrap set it from the beats: the tempo at that moment counts as if it had always been the tempo. Beats are as they were, bit for bit, and so are seconds while the tempo doesn't change.

120 BPM is 500 ms a beat, 60 is 1,000, 128 is 468.75. Clip C starts at beat 8, in a show with no locked tempo, played from beat 0 at 120.

| What happens | C's time |
|---|---|
| Beat 40, then the tempo goes to 128 (a tap, a typed tempo) | 16,000 ms before and after (today: 15,000) |
| It plays on to beat 48 | 16,000 + 8 × 468.75 = 19,750 |
| Beat 40, Link nudges the tempo to 120.1, then back | 16,000 through both |
| The tempo goes to 60 at beat 4, before C starts; beat 10 | 2 × 1,000 = 2,000 |
| Paused at beat 40, the tempo goes to 60 | 16,000 while paused |
| Resumed, one beat later | 17,000 |
| Seek to beat 24 at 128, whatever came before | 16 × 468.75 = 7,500 |
| Seek to beat 24 at 120 while paused, then the tempo goes to 60 | 8,000, held |
| Loop 0 to 16, the tempo went to 60 at beat 12; it wraps and is at beat 10 | 2 × 1,000 = 2,000 |
| Loop 16 to 32, 60 BPM since beat 20; it wraps to 16 | 8 × 1,000 = 8,000 |
| Retrigger, or the show's restart | from the show's top: 0 at beat 8 |
| Locked at 100 BPM, the global tempo changes | nothing: 600 ms a beat throughout |
| The lock itself is changed | as a tempo change |
| Timecode or a CDJ drives it, at any beat, after any jump | its beats at the show's tempo, as today: the position is set each tick, not played |
| The clip is moved or trimmed while it plays | the time since its new first beat |

- **Look clock.** An FX item with beat offset 4 counts from 4 beats before the show's top. At beat 8 at 120 it's at 6,000 ms, stays there when the tempo goes to 60, and after a seek to beat 2 at 60 it's at 6 × 1,000.
- **Recorded presses.** A press's age in ms is the real time since it, by the same rule.
- **Offline render.** It steps the same clock at one tempo, so its frames are the clock's.
- **How.** The run keeps the tempos it has played at since the last seek, restart or wrap (`:tempos`: the beat each began at, its ms there, ms a beat). A clip's time is the difference of two reads of that line.
