# ILDA test patterns

The app ships these two files for the preset bank's ILDA tab (`laser-show.animation.ilda/test-patterns`). They are byte for byte the copies in `test-resources/ilda-files/`, which `laser-show.animation.ilda-oracle-test` checks.

| File | sha256 | Source |
|---|---|---|
| `TEST_12K.ILD` | `fbba313bb3a43c955c91375922728f3860372990a29e8a8d5785cd14de9ca367` | ILDA's sample and test files, https://www.ilda.com/resources/Tech/ILDA-FILE-FORMAT-FILES.zip (zip sha256 `054172464bb7c71292f1be7cdc1cf7ca4eb0f8e5038861f023c9b2e0195c9aff`, read 2026-12-08) |
| `TEST_30K.ILD` | `dc3f2b427a83d6613927431ed0288889b576d7178474bbbaafd031d5618b212a` | the same zip |

ILDA (the International Laser Display Association) publishes them for testing laser systems and readers of the format, made for scanners at 12,000 and 30,000 points a second. No licence is stated for them; the owner chose to ship them (2026-12-08).
