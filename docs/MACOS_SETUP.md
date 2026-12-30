# macOS setup, to run from source

`<platform>` below is `mac-arm` on Apple silicon and `mac` on Intel (`uname -m` says `arm64` or `x86_64`).

## 1. JDK 27 (25 on an Intel Mac)

CI and the installers use JDK 27. Temurin has no Intel Mac build of it, so those use 25. Anything older than 25 can't load the app's JavaFX.

With [Homebrew](https://brew.sh/), and no admin password (for 25, write `openjdk@25` in the first line and `opt/openjdk@25` in the other two):

```bash
brew install openjdk
echo "export PATH=\"$(brew --prefix)/opt/openjdk/bin:\$PATH\"" >> ~/.zshrc
echo "export JAVA_HOME=\"$(brew --prefix)/opt/openjdk/libexec/openjdk.jdk/Contents/Home\"" >> ~/.zshrc
```

Or take the Temurin build CI uses: `brew install --cask temurin` (`temurin@25`), which asks for your password. [SDKMAN!](https://sdkman.io) works too.

Open a new terminal, and `java -version` should say 27 (or 25).

## 2. Clojure

```bash
brew install clojure/tools/clojure
```

This is Clojure's own tap. Homebrew's plain `clojure` also installs Homebrew's current JDK.

## 3. Run

```bash
clj -M:<platform>:laser-show
```

The first run downloads the dependencies. For a REPL, the tests and building a JAR, see [`QUICKSTART.md`](../QUICKSTART.md).

## Troubleshooting

**"Unsupported class file major version", or JavaFX won't start.** An older JDK is running: check `which java`, `java -version` and `echo $JAVA_HOME`.

**No MIDI device in the app.** Check that **Audio MIDI Setup** (Applications → Utilities) lists it. macOS needs no driver or extra package for MIDI.

**Scan, a card's address check or Ableton Link finds nothing.** They use your local network, and the packaged app asks for it the first time one of them runs. If you clicked **Don't Allow**, turn Laser Show on in **System Settings → Privacy & Security → Local Network**, then Scan again. macOS may refuse while the prompt is still up, so the first scan can fail once. Run from Terminal, macOS doesn't ask.

**Gamepads don't work**, on any system: see the known issues in [`INSTALL.md`](../INSTALL.md).
