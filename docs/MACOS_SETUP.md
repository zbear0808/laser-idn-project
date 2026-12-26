# macOS Setup Guide

This guide covers setting up the development environment for **Laser Show** (`laser-idn-project`) on macOS, covering both Apple Silicon (M1/M2/M3/M4/etc.) and Intel Macs.

---

## 1. Prerequisites & Architecture Check

First, determine whether your Mac runs Apple Silicon (`arm64`) or Intel (`x86_64`):

```bash
uname -m
```

- If output is `arm64`: You have an **Apple Silicon Mac** (use `:mac-arm` platform alias in Clojure commands).
- If output is `x86_64`: You have an **Intel Mac** (use `:mac` platform alias in Clojure commands).

Make sure [Homebrew](https://brew.sh/) is installed:

```bash
brew --version
```
If not installed, install Homebrew via:
```bash
/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"
```

---

## 2. JDK 27 Installation

Use **JDK 27**, as CI and the installers do (`.github/workflows/build-and-test.yml`). JavaFX `28-ea+11` (`deps.edn`) needs JDK 25 or newer, so JDK 17 or 21 fails to load it.

**On an Intel Mac, use JDK 25**: Temurin has no Intel Mac build of JDK 27, and the Intel installer bundles 25. In the commands below, write `openjdk@25` for `openjdk`, `temurin@25` for `temurin`, and 25 for 27. The app runs the same, without JDK 27's speed-ups. The allocation scorecard's counts are from JDK 27, so on 25 that test skips itself.

You have two main installation options on macOS:

### Option A: Homebrew OpenJDK (Recommended — No Sudo Required)

Homebrew distributes OpenJDK as a formula bottle into `/opt/homebrew` (on Apple Silicon) or `/usr/local` (on Intel) without requiring administrator/root privileges:

```bash
brew install openjdk
```

Because `openjdk` is keg-only, add it to your `PATH` and set `JAVA_HOME`:

```bash
# Add to ~/.zshrc (or ~/.bash_profile if using bash)
echo 'export PATH="/opt/homebrew/opt/openjdk/bin:$PATH"' >> ~/.zshrc
echo 'export JAVA_HOME="/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home"' >> ~/.zshrc
```

*(Note for Intel Macs: replace `/opt/homebrew` with `/usr/local`).*

Apply to your active terminal session:
```bash
export PATH="/opt/homebrew/opt/openjdk/bin:$PATH"
export JAVA_HOME="/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home"
```

Optional (if you want the macOS system wrapper `/usr/libexec/java_home` to discover it globally):
```bash
sudo ln -sfn /opt/homebrew/opt/openjdk/libexec/openjdk.jdk /Library/Java/JavaVirtualMachines/openjdk.jdk
```

---

### Option B: Eclipse Temurin (Adoptium Cask)

If you prefer the official Adoptium / Eclipse Temurin build used in the GitHub Actions CI workflow:

```bash
brew install --cask temurin
```

*Note: Since this installs an official macOS installer package (`.pkg`) to `/Library/Java/JavaVirtualMachines/`, macOS will prompt for your administrator password.*

Configure your shell profile:
```bash
echo 'export JAVA_HOME=$(/usr/libexec/java_home -v 27)' >> ~/.zshrc
echo 'export PATH="$JAVA_HOME/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc
```

---

### Option C: Using SDKMAN

If you manage multiple SDK versions with [SDKMAN!](https://sdkman.io):

```bash
# Install SDKMAN (if not already installed)
curl -s "https://get.sdkman.io" | bash
source "$HOME/.sdkman/bin/sdkman-init.sh"

# Install JDK 27 (sdk list java shows the newest build)
sdk install java 27.0.1.1+4-tem
```

---

### Verify Java Installation

Check that your active Java runtime is version 27:

```bash
java -version
```

Expected output:
```text
openjdk version "27..." ...
OpenJDK Runtime Environment ...
OpenJDK 64-Bit Server VM ...
```

And verify `JAVA_HOME`:
```bash
echo $JAVA_HOME
```

---

## 3. Install Clojure CLI

The Clojure core team recommends using the official Clojure Homebrew tap:

```bash
# Tap the official Clojure tools repository
brew tap clojure/tools

# Install clojure CLI and rlwrap
brew install clojure/tools/clojure
```

> **Why `clojure/tools/clojure` instead of `brew install clojure`?**  
> The default `homebrew-core` `clojure` formula declares a hard dependency on Homebrew's default OpenJDK (which moves to each new Java release). Using `clojure/tools/clojure` installs the official CLI tools without overriding your configured JDK.

### Verify Clojure Installation

Verify both the `clojure` and `clj` commands:

```bash
clojure --version
clj --version
```

Expected output:
```text
Clojure CLI version 1.12.x...
```

You can test launching the Clojure REPL:
```bash
clj
```
Type `(exit)` or press `Ctrl+D` to exit.

---

## 4. Running the Project on macOS

### Platform Aliases

JavaFX requires platform-specific native libraries:
- **Apple Silicon (M1/M2/M3/M4):** use `:mac-arm`
- **Intel Mac (x86_64):** use `:mac`

### 1. Pre-fetch Dependencies

Before running for the first time, download dependencies:

```bash
# Apple Silicon
clj -P -M:dev:laser-show:mac-arm

# Intel Mac
clj -P -M:dev:laser-show:mac
```

### 2. Launch the Application

```bash
# Apple Silicon
clj -M:dev:laser-show:mac-arm

# Intel Mac
clj -M:dev:laser-show:mac
```

Alternatively, to run the standalone GUI without development reloaders:
```bash
# Apple Silicon
clj -M:mac-arm:laser-show

# Intel Mac
clj -M:mac:laser-show
```

### 3. Run Unit & Integration Tests

Run unit tests (excluding UI tests and timing tests):
```bash
# Apple Silicon
clj -M:mac-arm:test

# Intel Mac
clj -M:mac:test
```

Run a specific test namespace:
```bash
clj -M:mac-arm:test -n laser-show.events.grid-handlers-test
```

### 4. Build Standalone Uberjar

To build a standalone distributable JAR for macOS:

```bash
# Apple Silicon
clj -T:build uber :platform :mac-arm

# Intel Mac
clj -T:build uber :platform :mac
```

The resulting JAR is placed at:
```text
target/laser-show-<version>-standalone.jar
```

Run the built JAR:
```bash
java -jar target/laser-show-*-standalone.jar
```

---

## 5. VS Code + Calva Setup (macOS)

1. Install **VS Code** and the **Calva** extension (`betterthantomorrow.calva`).
2. Open the repository root folder in VS Code.
3. Open the Command Palette (`Cmd+Shift+P`).
4. Run: `Calva: Start a Project REPL and Connect (Jack-In)`.
5. Select `deps.edn` as project type.
6. When prompted for aliases:
   - On Apple Silicon, select `:dev`, `:laser-show`, and `:mac-arm`.
   - On Intel Macs, select `:dev`, `:laser-show`, and `:mac`.
7. Once connected, open `dev/user.clj` and run:
   ```clojure
   (start)
   ```

---

## 6. macOS Troubleshooting

### "clj: command not found" or "clojure: command not found"
Ensure `/opt/homebrew/bin` (Apple Silicon) or `/usr/local/bin` (Intel) is in your `PATH`:
```bash
echo 'export PATH="/opt/homebrew/bin:$PATH"' >> ~/.zshrc
source ~/.zshrc
```

### "Unsupported class file major version" / JavaFX initialization failure
This error indicates an incompatible JDK is being invoked: the app needs JDK 25 or newer. Check:
```bash
which java
java -version
```
Make sure `JAVA_HOME` points to JDK 27 (25 on an Intel Mac), and that it appears first in your `PATH`.

### MIDI Devices on macOS
macOS natively supports CoreMIDI via the Java Sound API (`javax.sound.midi`). Unlike Linux, you do not need `alsa-utils` or additional drivers. If MIDI devices do not appear, ensure:
1. The MIDI controller is connected via USB and recognized in macOS `Audio MIDI Setup` (Applications → Utilities → Audio MIDI Setup).
2. The laser show app is granted necessary input permissions if prompted.

### Gamepad Input on macOS
The project uses `Jamepad` (`libjamepad`), which includes pre-compiled `.dylib` natives for macOS arm64 and x86_64. If macOS displays a security prompt regarding `libjamepad`:
1. Open **System Settings** → **Privacy & Security**.
2. Scroll to the **Security** section and click **Allow Anyway** if a blocked library is noted.

### Local Network: Scan, address checks and Ableton Link
**Scan** (IDN-Hello broadcasts to every network), the address check on a laser's card, and Ableton Link through Carabiner all use your local network. The packaged app asks the first time one of them runs:
> *"Laser Show would like to find and connect to devices on your local network"*

Click **Allow**. If you clicked **Don't Allow**, Scan fails or finds nothing, and the Projectors tab says macOS is keeping Laser Show off the local network: turn Laser Show on in **System Settings** → **Privacy & Security** → **Local Network**, then Scan again. macOS may refuse while the prompt is still up, so the start-up scan can fail once; Scan again after answering. Run from source in Terminal (`clj -M…`), macOS doesn't ask: Terminal is allowed already.
