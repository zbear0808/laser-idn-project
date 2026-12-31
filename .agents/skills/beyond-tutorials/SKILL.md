---
name: beyond-tutorials
description: Pangolin's official BEYOND tutorial videos as searchable text with times, and pictures of any stretch to count clicks. Use when asked how BEYOND does something, what is easier in BEYOND than in this app, or to write ui-walk jobs from what laser operators are taught to do.
---

# BEYOND's own tutorials

`tutorials.py` lists Pangolin's YouTube channel, keeps the BEYOND lessons in English, and saves each one's captions with times. Needs `uv` (it runs yt-dlp) and, for pictures, `ffmpeg`. Everything goes in `~/bench/beyond-tutorials`, or `BEYOND_TUTORIALS_HOME`.

**Never commit what it saves.** The words and pictures are Pangolin's and this repo is public. Write in your own words, and cite a video as its id and a time: `qc6p4ZWjOPU 1:45`.

```sh
tutorials.py fetch                          # everything not here yet, about 5 s a video; stops when YouTube refuses, run it again later
tutorials.py fetch --refresh                # look for new videos first
tutorials.py hear                           # transcribe here the lessons YouTube has no words for: slow, and many are only music
tutorials.py list                           # id, year, length, words, captions, title
tutorials.py list --left-out                # what was left out, and why
tutorials.py read qc6p4ZWjOPU               # one lesson's text
rg -il "time shift" ~/bench/beyond-tutorials/videos/*/text.md     # which lessons mention something
tutorials.py sheet qc6p4ZWjOPU 1:23 2:10 --every 4                # pictures of a stretch in one image, with their times
```

- A lesson that should be in and isn't: add its id to `ALSO`. QuickShow, LD2000 and LivePRO are other programs and are left out, as are the German copies of English lessons.
- A lesson with no words is usually music over a screen recording, and its pictures still teach: use sheets.
- Captions mishear names ("quick show", "Beyond", "pango script"). Search for several spellings.
- The year matters. Lessons go back to 2012, and a button may have moved since.
- For anything you claim about how many steps a job takes, look at a sheet. The narrator skips clicks, and what was set up before the recording is never said. For small text, use fewer columns and more width: `--columns 1 --width 1280`.

## From a lesson to a walk

1. Take the **job** the lesson does, not its feature: "four lasers do the same move, each a beat after the last", not "use Q-Shift".
2. Count BEYOND's inputs as `ui-walk` does: a click, double-click, right-click, drag, scroll, key or typed text is one; looking and hovering are free. Say what was already open or made.
3. Find the shortest way here, by reading the README and the code, and count the same way from the same start.
4. A job that costs twice as much here, or can't be done, makes a good card: `ui-walk` step 1 says how to write one. Keep BEYOND's count out of the card, and compare it with the walk's second try afterwards.

`plans/2026-12-30-beyond-tutorials/` has the first comparison made this way.
