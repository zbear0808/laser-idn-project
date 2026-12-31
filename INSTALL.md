# Installing Laser Show

This is an alpha: a test build for people who already run lasers. Read Laser safety first, then the steps for your system. To run from source instead, see [`QUICKSTART.md`](QUICKSTART.md).

## Laser safety

**Lasers can blind people and start fires.** This is alpha software. It is not a safety system and has no audience-scanning safety: it does not calculate exposure limits, detect a stopped or slow beam, or know where your scanners really point. Its safety zone clips only what it sends.

Use a projector with a hardware interlock, an emergency stop within reach, and scan-fail protection. Start at low power with a beam stop, and leave a margin around every zone. Stop streaming, E-STOP and BLACKOUT are software controls: if the app, the computer or the network stops, what the projector shows is up to the projector.

Never scan an audience unless you are qualified and it is legal where you are (in the US it needs an FDA variance). Provided without warranty (GPL-3.0 §15–16); you are responsible for how you use it.

## Download

Download the file for your system from the [releases page](https://github.com/zbear0808/laser-idn-project/releases). `<n>` is the installer's number (see [Which version you have](#which-version-you-have)) and `<version>` the app's.

| System | Installer (Java included) | JAR (needs JDK 25+) |
|---|---|---|
| Windows 10 or 11, 64-bit | `laser-show-windows-msi-LaserShow-<n>.msi` | `jar-windows-laser-show-<version>-standalone.jar` |
| macOS, Apple silicon | `laser-show-macos-arm64-dmg-LaserShow-<n>.dmg` | `jar-macos-arm64-laser-show-<version>-standalone.jar` |
| macOS, Intel | `laser-show-macos-intel-dmg-LaserShow-<n>.dmg` | `jar-macos-intel-laser-show-<version>-standalone.jar` |
| Linux (Debian, Ubuntu), x86-64 | `laser-show-linux-deb-lasershow_<n>_amd64.deb` | `jar-linux-laser-show-<version>-standalone.jar` |

Take the installer unless you have a reason not to. For IDN DACs and CDJs, use a wired network connection on the same network as the devices.

## Windows

1. Open the `.msi`. The builds aren't signed, so Windows shows "Windows protected your PC": click **More info**, then **Run anyway**. (A browser may first say the file "isn't commonly downloaded": choose **Keep**.)
2. Pick the folder, and allow the administrator prompt: the app installs for every user of the computer.
3. Start **Laser Show** from the Start menu (in the Laser Show folder) or the desktop shortcut.
4. The first time it uses the network, Windows Defender Firewall asks whether LaserShow may communicate. Tick **Private networks** and allow it, or the app won't see your DACs. If you missed it: Windows Security → Firewall & network protection → Allow an app through firewall → LaserShow.

The app puts itself above normal programs each time it starts, so that they don't hold up the lasers ([details](README.md#lasers-before-other-programs)). There is nothing to set up.

A newer `.msi` installs over the old one. To uninstall: Settings → Apps → Installed apps → LaserShow → Uninstall.

If the app won't start on Windows 10, install the latest [Microsoft Visual C++ Redistributable](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist?view=msvc-170).

## macOS

1. Open the `.dmg` (agree to the licence if it asks), and drag **LaserShow** to Applications.
2. Open it. The builds aren't signed, so macOS refuses the first time. Open System Settings → Privacy & Security, scroll to the message about LaserShow, click **Open Anyway**, and confirm with your password.
3. When it asks to find devices on your local network, click **Allow**: IDN DACs, CDJs and OSC controllers need it. If you clicked Don't Allow: System Settings → Privacy & Security → Local Network → LaserShow on.
4. It asks for the microphone only when you pick an audio input for LTC timecode. Allow it if you use LTC.

The app puts its lasers before other programs each time it starts ([details](README.md#lasers-before-other-programs)). There is nothing to set up, and macOS asks you nothing about it.

To upgrade, drag the newer LaserShow over the old one. To uninstall, drag LaserShow from Applications to the Trash.

## Linux

1. Install the `.deb`: `sudo apt install ./laser-show-linux-deb-lasershow_<n>_amd64.deb` (the `./` matters). Then restart the computer once, which lets the lasers go before other programs (below).
2. Start **Laser Show** from the menu (Sound & Video, or AudioVideo), or run `/opt/lasershow/bin/LaserShow`. A system with no desktop menu (a server, WSL) gets no menu entry: run it from there.
3. If a firewall runs, let in UDP from your laser network: port 7255 (IDN), 50000–50002 (Pro DJ Link, for CDJs) and the OSC port if you turn OSC on (9000 by default). With ufw: `sudo ufw allow 7255/udp`.

A newer `.deb` installs over the old one. To uninstall: `sudo apt remove lasershow`.

**Lasers before other programs.** So that another program's burst of work doesn't hold up the lasers, the app gives its show clock and laser threads real-time priority. The `.deb` allows that for one group:

- **What it grants:** `/etc/security/limits.d/lasershow.conf` lets members of the group `lasershow` use real-time priority up to 14 (of 99), for any program they run. Nothing else. The risk: a runaway program of a member can then take nearly all of the CPU, so the desktop almost freezes until it ends. Laser Show guards its own threads against that; other programs may not. On Pop!_OS, `/etc/system76-scheduler/process-scheduler/lasershow.kdl` also tells the system's scheduler to leave Laser Show alone.
- **To whom:** the user who installed it with `sudo` or `pkexec`. For anyone else, or after a graphical installer that doesn't say who you are: `sudo usermod -aG lasershow <user>`.
- **When:** after you restart the computer (logging out and in is enough on most systems).
- **To undo it:** `sudo gpasswd -d <user> lasershow`, then restart. An upgrade changes none of this: it adds nobody back and leaves both files as you made them, or gone. Uninstalling removes both files, and the group unless it was there before the app.

Without it the app asks RealtimeKit, which most desktops have, and which has room for about 17 lasers. If that refuses too, the app runs all the same. The log says which it got ([details](docs/PROCESS_PRIORITY.md#linux)).

## The JAR

Each JAR carries the JavaFX libraries for one system, so take the one for yours. Install JDK 25 or newer (see the [macOS Setup Guide](docs/MACOS_SETUP.md) or the [Linux Setup Guide](docs/LINUX_SETUP.md)), then run `java -jar <the file>.jar`. The Gatekeeper, SmartScreen and firewall steps above apply to Java instead of LaserShow. On Linux the JAR sets up no real-time priority: the app asks RealtimeKit, or you can [allow it yourself](docs/LINUX_SETUP.md#lasers-before-other-programs).

## Where your files are

Shows go where you save them. Everything else is this computer's, in the app folder. Uninstalling leaves both in place; delete the folders to remove them.

| | macOS | Windows | Linux |
|---|---|---|---|
| Shows (the choosers start here) | `~/Documents/LaserShow` | `%USERPROFILE%\Documents\LaserShow` | `~/Documents/LaserShow` |
| The app folder: the rig (rig.edn), the recent shows (recent.edn), this computer's settings (settings.edn), `addons/`, `debug-output/` | `~/Library/Application Support/LaserShow` | `%LOCALAPPDATA%\LaserShow` | `~/.config/lasershow` |
| Logs (laser-show.log) | `~/Library/Logs/LaserShow` | `%LOCALAPPDATA%\LaserShow\logs` | `~/.local/state/lasershow/logs` |

With no Documents folder, shows start in `~/LaserShow`. On Linux, `XDG_CONFIG_HOME` and `XDG_STATE_HOME` move the app folder and the logs. The JVM property `-Dlaser-show.app-dir=<path>` puts the app folder anywhere (a portable install), with the logs in its `logs` folder. **Help → Open Log Folder** opens the logs.

## Which version you have

**Help → About** shows the app's version (such as 0.1.0-alpha.1) and its commit. Report that one. The installer's number, which Installed apps or Get Info shows (such as 26.12.7: the year, the month and the build), only orders the installers so that each one upgrades the last. To report a problem, see [Reporting a Problem](README.md#reporting-a-problem).

## Known issues in this alpha

- The builds aren't signed: Windows and macOS warn before the first start (see the Windows and macOS steps in INSTALL.md).
- Edits go live: changing a cue that's playing changes what the lasers draw at once. Keep Stream off while you program.
- No point optimisation or corner dwell: corners and blanking aren't tuned for your scanners, so expect tails on fast galvos.
- A projector's scan rate goes up to 100 000 pts/s, with a warning above 40 000 pts/s. Set it to what your scanners are rated for.
- The cue grid is fixed at 8 × 4 (32 cues).
- Little content: a handful of shapes, waves and beams to build cues from.
- No audio playback: a timeline show follows timecode, a CDJ or Link, and plays no sound of its own.
- Built on JavaFX 28, an early-access release.
- Gamepads don't work: the gamepad library the app uses comes without its SDL part, so the app logs "Gamepad input unavailable" at start.
- When OSC is on, any computer on your network can send it messages.
- An add-on runs with full access to your computer and your lasers: install only ones you trust.
- Save pauses key, MIDI and vibe presses while the show file is written and checked (about 20–60 ms for a typical show; the lasers keep drawing). A recovery copy is kept while the show is unsaved and offered at the next start, so a crash doesn't lose the evening's work.
- No update check: watch the [releases page](https://github.com/zbear0808/laser-idn-project/releases).
