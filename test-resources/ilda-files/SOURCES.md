# Outside ILDA files

Published `.ild` files the ILDA reader (`laser-show.animation.ilda`) is checked against, in `laser-show.animation.ilda-oracle-test`. No code in this repo wrote them. Never edit, regenerate or replace one to make a test pass: stop and report the mismatch. A deliberate change carries an `Oracle-change: <reason>` commit trailer.

| File | sha256 | Source |
|---|---|---|
| `GHOST.ild` | `3fc849f35b79e9329096618aa6c7ecfac2194b6a871d80508f6a50568e87a3ac` | ILDA's sample and test files, https://www.ilda.com/resources/Tech/ILDA-FILE-FORMAT-FILES.zip (zip sha256 `054172464bb7c71292f1be7cdc1cf7ca4eb0f8e5038861f023c9b2e0195c9aff`, read 2026-12-08). Published by ILDA for testing readers of the format; no licence is stated. |
| `TEST_12K.ILD` | `fbba313bb3a43c955c91375922728f3860372990a29e8a8d5785cd14de9ca367` | the same zip |
| `TEST_30K.ILD` | `dc3f2b427a83d6613927431ed0288889b576d7178474bbbaafd031d5618b212a` | the same zip |
| `EARTH.ILD` | `fff3423876dba93439a657c3f282a7230dd6f6c8fedddb16b1fb977c3c571741` | the same zip. It starts `LAZR`, not `ILDA`: a file the reader refuses |
| `laser-dac-test.ild` | `68294223a720f044575771573c92a121c428c847ba8380ba425f27c88125aa60` | `packages/ilda-writer/test.ild` of https://github.com/Volst/laser-dac at commit `13440aaca7656e6c4f3bacf2edca7afa4ee0062f`, MIT licence (below) |

## laser-dac's licence

```
MIT License

Copyright (c) 2024 Volst

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
