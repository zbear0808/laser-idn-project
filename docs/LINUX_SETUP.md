# Linux and WSL setup, to run from source

For Debian and Ubuntu.

```bash
# Libraries for JavaFX and MIDI; SDKMAN needs zip and unzip, and clj needs rlwrap
sudo apt update
sudo apt install -y curl git zip unzip rlwrap libgtk-3-0 libgl1 libglu1-mesa libgl1-mesa-dri libasound2-dev \
    libavcodec-extra libavformat-dev libpango-1.0-0 libpangocairo-1.0-0 libxtst6 libxxf86vm1 xdg-utils

# JDK 27, as CI and the installers use (25 or newer works). sdk list java shows the newest build
curl -s "https://get.sdkman.io" | bash
source "$HOME/.sdkman/bin/sdkman-init.sh"
sdk install java 27.0.1.1+4-tem

# The Clojure CLI
curl -L -O https://github.com/clojure/brew-install/releases/latest/download/linux-install.sh
chmod +x linux-install.sh && sudo ./linux-install.sh

# The app
git clone https://github.com/zbear0808/laser-idn-project.git
cd laser-idn-project
clj -M:linux:laser-show
```

The first run downloads the dependencies. For a REPL, the tests and building a JAR, see [`QUICKSTART.md`](../QUICKSTART.md).

**On WSL**, the app's windows show with no display setup on WSL 2 with Windows 11, or Windows 10 build 19044 and later. If they don't, run `wsl --update`, then `wsl --shutdown`, in PowerShell ([Microsoft's guide](https://learn.microsoft.com/en-us/windows/wsl/tutorials/gui-apps)).
