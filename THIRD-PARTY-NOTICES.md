# Third-party notices

Laser Show includes, or is distributed with, the components below. Each is under its own licence, whose text is in [`licenses/`](licenses/). Laser Show's own licence is in [`LICENSE`](LICENSE) and [`LICENSE-EXCEPTIONS.md`](LICENSE-EXCEPTIONS.md).

The source code of each component is at its project page. Versions are those `deps.edn` names on 2026-12-13; the build includes what `deps.edn` resolves to.

## Libraries

| Component | Version | Licence | Copyright | Project |
|---|---|---|---|---|
| Clojure | 1.12.4 | EPL-1.0 | Rich Hickey and contributors | https://github.com/clojure/clojure |
| core.cache, core.specs.alpha, spec.alpha, data.priority-map, tools.logging, tools.reader | see `deps.edn` | EPL-1.0 | Rich Hickey and contributors | https://github.com/clojure |
| beat-link | 8.0.0 | EPL-1.0 | Deep Symmetry, LLC | https://github.com/Deep-Symmetry/beat-link |
| beat-carabiner | 8.0.0 | EPL-1.0 | Deep Symmetry, LLC | https://github.com/Deep-Symmetry/beat-carabiner |
| crate-digger | 0.2.1 | EPL-1.0 | Deep Symmetry, LLC | https://github.com/Deep-Symmetry/crate-digger |
| electro | 0.1.4 | EPL-1.0 | Deep Symmetry, LLC | https://github.com/Deep-Symmetry/electro |
| lib-carabiner | 1.2.0 | EPL-2.0 | Deep Symmetry, LLC | https://github.com/Deep-Symmetry/lib-carabiner |
| timbre, encore, truss | 6.7.1, 3.142.0, 2.0.5 | EPL-1.0 | Peter Taoussanis | https://github.com/taoensso |
| edn-java | 0.7.1 | EPL-1.0 | Ben Smith-Mannschott | https://github.com/bpsm/edn-java |
| logback-classic, logback-core | 1.5.16 | EPL-1.0 (dual-licensed EPL-1.0 / LGPL-2.1; used under EPL-1.0) | QOS.ch Sarl | https://logback.qos.ch |
| SLF4J API | 2.0.16 | MIT | QOS.ch Sarl | https://www.slf4j.org |
| overtone at-at | 1.1.1 | EPL-1.0 | Sam Aaron, Jeff Rose and contributors | https://github.com/overtone/at-at |
| overtone midi-clj | 0.5.0 | none stated (see below) | Overtone contributors | https://github.com/overtone/midi-clj |
| overtone osc-clj | 0.9.0 | none stated (see below) | Overtone contributors | https://github.com/overtone/osc-clj |
| cljfx | 1.10.6 | MIT | cljfx | https://github.com/cljfx/cljfx |
| cljfx/css | 1.1.0 | MIT | cljfx | https://github.com/cljfx/css |
| cljfx-svg | 0.1.4 | MIT | Zubair Ahmed | https://clojars.org/org.clojars.zubad/cljfx-svg |
| fxsvgimage | 1.4 | BSD-3-Clause | Hervé Girod | https://github.com/hervegirod/fxsvgimage |
| clj-font-awesome | 0.0.7 | MIT (code) | Zubair Ahmed | https://github.com/zbear0808/clj-font-awesome |
| Font Awesome Free (icons in clj-font-awesome) | 7 | CC-BY-4.0 (icons), OFL-1.1 (fonts) | Fonticons, Inc. | https://fontawesome.com |
| Jamepad | 1.4.0 | Zlib | William Hartman | https://github.com/williamahartman/Jamepad |
| Kaitai Struct Java runtime | 0.10 | MIT | Kaitai Project | https://github.com/kaitai-io/kaitai_struct_java_runtime |
| clj-commons pretty | 3.3.2 | Apache-2.0 | clj-commons contributors | https://github.com/clj-commons/pretty |
| sqlite-jdbc | 3.49.0.0 | Apache-2.0; parts BSD (David Crawshaw) | the sqlite-jdbc authors | https://github.com/Willena/sqlite-jdbc-crypt |
| SQLite (inside sqlite-jdbc) | | public domain | | https://sqlite.org |
| JmDNS | 3.4.1 | Apache-2.0 | the JmDNS authors | https://github.com/jmdns/jmdns |
| Apache Commons Net | 3.0.1 | Apache-2.0 | The Apache Software Foundation | https://commons.apache.org/net |
| Apache Commons Math | 3.6.1 | Apache-2.0 | The Apache Software Foundation | https://commons.apache.org/math |
| apiguardian-api | 1.1.2 | Apache-2.0 | the API Guardian authors | https://github.com/apiguardian-team/apiguardian |
| Remote Tea ONC/RPC | 1.1.4 | LGPL-2.0 | the Remote Tea authors | https://sourceforge.net/projects/remotetea |
| OpenJFX (JavaFX) | 28-ea+11 | GPL-2.0 with the Classpath Exception | Oracle and/or its affiliates | https://openjfx.io |
| OpenJDK runtime (bundled by the installers) | 25 | GPL-2.0 with the Classpath Exception | Oracle and/or its affiliates | https://openjdk.org |

The licence texts are `licenses/EPL-1.0.txt`, `EPL-2.0.txt`, `MIT.txt`, `BSD-3-Clause.txt`, `Zlib.txt`, `Apache-2.0.txt`, `LGPL-2.0-only.txt`, `GPL-2.0-only.txt` with `Classpath-exception-2.0.txt`, `OFL-1.1.txt`, `CC-BY-4.0.txt` and `CC0-1.0.txt`. For the MIT, BSD and Zlib components, the copyright line in the table above stands in for the `<year> <copyright holders>` placeholder in their licence text.

midi-clj and osc-clj state no licence in their jars or repositories. They come from the Overtone project and are used here as published on Clojars.

## Bundled files

| File | Source | Terms |
|---|---|---|
| `resources/ilda/TEST_12K.ILD`, `TEST_30K.ILD` | ILDA's sample and test files (`resources/ilda/SOURCES.md`) | Published by the International Laser Display Association for testing laser systems; no licence stated |
| `resources/laser-warning.svg` (the laser buttons' sign) | ISO 7010 sign W004, "Warning; Laser beam", drawn by Maxxl2: https://commons.wikimedia.org/wiki/File:ISO_7010_W004.svg, version of 2023-08-27, its shapes flattened to three paths and scaled to 16 px wide (original sha256 `34c18d8d3ca328b6ea73c5ef4dd2f2bad61db64ecce86dafcab13be7657c3806`) | Public domain: released by its author for any purpose, without conditions |
| `src/laser_show/animation/fonts/hershey_simplex.clj`, `hershey_script.clj`, `hershey_duplex.clj` (the Hershey fonts) | Hershey Simplex Roman, Simplex Script and Duplex Roman (`futural.jhf`, `scripts.jhf`, `futuram.jhf`) from https://github.com/kamalmostafa/hershey-fonts (`hershey-fonts.notes`; the data first came from http://emergent.unpythonic.net/software/hershey), converted by `scripts/stroke_fonts.clj` | May be used by anyone for any purpose, commercial or otherwise, provided the acknowledgements below are distributed with the font data; may be converted into any other format except the one distributed by the U.S. NTIS |
| `src/laser_show/animation/fonts/newstroke.clj` (the NewStroke font) | NewStroke by Vladimir Uryvaev, `font.lib`, `symbol.lib` and `charlist.txt` of `newstroke-font.tgz` (dated 2015-11-18), http://vovanium.ru/sledy/newstroke/en, converted by `scripts/stroke_fonts.clj` | CC0-1.0 (`licenses/CC0-1.0.txt`): the author's README says "Now released under CC0 licence, to give it right to be used in any project" |

### The Hershey fonts' acknowledgements

The font terms (`hershey-fonts.notes`) require these to be distributed with the font data:

- The Hershey Fonts were originally created by Dr. A. V. Hershey while working at the U. S. National Bureau of Standards.
- The format of the Font data in this distribution was originally created by James Hurt, Cognition, Inc., 900 Technology Park Drive, Billerica, MA 01821 (mit-eddie!ci-dandelion!hurt).

## Trademarks

Ableton and Link are trademarks of Ableton AG. Pioneer DJ, rekordbox and Pro DJ Link are trademarks of AlphaTheta Corporation. ILDA is a trademark of the International Laser Display Association. Laser Show is not affiliated with or endorsed by any of them.
