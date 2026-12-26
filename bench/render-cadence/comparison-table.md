# Steady live cue changes: Laser Show loopback vs BEYOND scheduling models

All times are ms. Our columns are p50 / p95 of cue → estimated first changed point, using measured arrivals. BEYOND columns are calculated for *emitted* points, not measured on a projector. The conditional FB3 column assumes C = Q = one scan. Lead is 30 ms on our side unless noted; BEYOND FB4 looks ahead 25 ms. See [scope and source evidence](native-comparison.md), [uncut app statistics](app-timings.csv) and [native assumptions and sensitivity](beyond-model.csv).

| kpps | Points¹ | Our lead | Clean runs | Our FB3 p50 / p95 | BEYOND FB3 scenario mean | Our FB4 p50 / p95 | BEYOND FB4 mean / worst phase |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 20 | 100 | 30 | 2 | 43.96 / 54.34 | NA | 39.94 / 47.83 | 27.75 / 30.50 |
| 20 | 250 | 30 | 2 | 45.77 / 57.80 | 31.25 | 43.91 / 53.17 | 31.50 / 38.00 |
| 20 | 383 | 30 | 2 | 46.73 / 58.44 | 47.88 | 48.24 / 59.77 | 34.83 / 44.65 |
| 20 | 500 | 30 | 2 | 49.97 / 65.20 | 62.50 | 50.96 / 66.28 | 37.75 / 50.50 |
| 20 | 1000 | 30 | 2 | 56.49 / 82.14 | 125.00 | 57.85 / 84.05 | 50.25 / 75.50 |
| 20 | 1500 | 30 | 2 | 60.27 / 83.87 | 187.50 | 61.41 / 85.98 | 62.75 / 100.50 |
| 30 | 100 | 30 | 2 | 42.50 / 52.50 | NA | 38.71 / 46.77 | 26.92 / 28.83 |
| 30 | 250 | 30 | 2 | 43.12 / 54.45 | 20.83 | 40.28 / 51.55 | 29.42 / 33.83 |
| 30 | 383 | 30 | 2 | 44.41 / 53.72 | 31.92 | 43.23 / 53.39 | 31.63 / 38.27 |
| 30 | 500 | 30 | 2 | 43.33 / 50.69 | 41.67 | 44.69 / 51.66 | 33.58 / 42.17 |
| 30 | 500 | 25 | 2 | 44.19 / 51.06 | 41.67 | 45.04 / 51.87 | 33.58 / 42.17 |
| 30 | 1000 | 30 | 2 | 54.41 / 67.10 | 83.33 | 55.76 / 68.25 | 41.92 / 58.83 |
| 30 | 1500 | 30 | 2 | 59.33 / 83.13 | 125.00 | 60.84 / 83.60 | 50.25 / 75.50 |
| 30 | 1500 | 25 | 2 | 55.49 / 79.50 | 125.00 | 56.78 / 81.03 | 50.25 / 75.50 |
| 60 | 100 | 30 | 2 | 42.65 / 50.93 | NA | 39.28 / 46.82 | 26.08 / 27.17 |
| 60 | 250 | 30 | 2 | 41.33 / 50.01 | 10.42 | 39.17 / 47.50 | 27.33 / 29.67 |
| 60 | 383 | 30 | 2 | 39.89 / 48.66 | 15.96 | 40.21 / 48.17 | 28.44 / 31.88 |
| 60 | 500 | 30 | 2 | 43.24 / 50.57 | 20.83 | 44.51 / 52.02 | 29.42 / 33.83 |
| 60 | 1000 | 30 | 2 | 43.26 / 50.79 | 41.67 | 44.62 / 51.95 | 33.58 / 42.17 |
| 60 | 1500 | 30 | 2 | 51.68 / 65.14 | 62.50 | 52.26 / 65.59 | 37.75 / 50.50 |

¹ Requested circle length for our app; emitted length for the BEYOND calculation. At 20 kpps our 1,500-point source is fitted to 1,000. At short lengths, app repeats/FB3 padding and BEYOND minimum/transition settings can give different actual counts. Do not subtract these columns as a measured application advantage.
