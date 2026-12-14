# Laser Show: licence and additional permissions

Copyright (C) 2025-2026 Zubair Ahmed

Laser Show is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, version 3 of the License, with the two additional permissions below, granted under section 7 of that licence. The licence's full text is in [`LICENSE`](LICENSE).

Laser Show is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.

Laser light can injure eyes and skin and start fires. Nothing in this software, including its safety zones, makes a laser installation safe or lawful; that is the responsibility of whoever operates the laser.

## Additional permission 1: libraries

Additional permission under GNU GPL version 3 section 7

If you modify this Program, or any covered work, by linking or combining it with a Library, or with a modified or later version of a Library, containing parts covered by the terms of that Library's own licence, the licensors of this Program grant you additional permission to convey the resulting work.

A "Library" is:
- any library listed in [`THIRD-PARTY-NOTICES.md`](THIRD-PARTY-NOTICES.md), including Clojure and its contrib libraries, beat-link and the other Deep Symmetry libraries, timbre, edn-java, logback, OpenJFX (JavaFX) and the Java runtime; and
- any other library released under the Eclipse Public License version 1.0 or 2.0.

You must still meet, for each Library, the terms of that Library's own licence.

## Additional permission 2: add-ons

Additional permission under GNU GPL version 3 section 7

The licensors of this Program give you permission to combine this Program with Add-ons, and to convey the resulting combination, regardless of the licence terms of those Add-ons, provided that you also meet, for each Add-on, the terms of its own licence. The Add-on itself may be conveyed under terms of your choice.

The "Add-on Interface" is:
- the add-on descriptor `laser-show-addon.edn` and the add-on folder the Program loads add-on jars from;
- the namespace `laser-show.output.api` and the driver contract (the driver map and its functions) described in [`docs/OUTPUT_DRIVERS.md`](docs/OUTPUT_DRIVERS.md);
- the LSPS point stream described in the same document; and
- any other interface that the Program's documentation names as an interface for add-ons.

An "Add-on" is a module that is not derived from or based on this Program, except that it may use the Add-on Interface. Using the Add-on Interface includes requiring, compiling against and calling the namespaces it names, implementing the driver contract, and starting from the example add-on in `test-resources/addons/sample/`, whose code you may use in an Add-on under any licence.

A module that copies other code of this Program, or requires namespaces of this Program outside the Add-on Interface, is not an Add-on under this permission.

## Modified versions

If you modify this Program, you may extend either additional permission to your version, but you are not obliged to. If you do not wish to, delete that permission from your version. These permissions grant rights beyond the GNU General Public License; they do not take any away.

## Contributions

By contributing to this Program, you agree to license your contribution under the GNU General Public License version 3 with both additional permissions above.
