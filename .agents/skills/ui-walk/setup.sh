#!/usr/bin/env bash
# Unpacks the virtual display and its input tools into ~/.cache/ui-walk, without root (Debian or Ubuntu).
set -euo pipefail
dest="${UI_WALK_TOOLS:-$HOME/.cache/ui-walk}"
[ -x "$dest/root/usr/bin/Xvfb" ] && { echo "$dest"; exit 0; }
mkdir -p "$dest/deb" && cd "$dest/deb"
apt-get download xvfb xserver-common xdotool libxdo3 openbox libobrender32v5 libobt2v5 libimlib2t64 libid3tag0 >&2
for d in *.deb; do dpkg -x "$d" ../root; done
echo "$dest"
