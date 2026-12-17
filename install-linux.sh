#!/bin/sh
set -eu
cd "$(dirname "$0")"
binary=rust/target/release/nakamaru
if [ ! -x "$binary" ]; then ./build-rust.sh; fi
data=${XDG_DATA_HOME:-"$HOME/.local/share"}
config=${XDG_CONFIG_HOME:-"$HOME/.config"}
target="$data/nakamaru"
mkdir -p "$target" "$data/applications" "$config/autostart"
install -m 755 "$binary" "$target/nakamaru.new"
mv "$target/nakamaru.new" "$target/nakamaru"
entry() {
    cat <<DESKTOP
[Desktop Entry]
Type=Application
Name=nakamaru
Comment=日本語テキストエディタ
Exec=env GSK_RENDERER=cairo "$target/nakamaru" $1
Icon=accessories-text-editor
Terminal=false
Categories=Utility;TextEditor;
StartupNotify=false
$2
DESKTOP
}
# %F and MimeType put nakamaru in the file manager's "Open With" list.
entry "--show %F" "MimeType=text/plain;text/markdown;text/x-markdown;text/csv;text/x-log;application/x-shellscript;text/x-java;text/x-python;text/x-csrc;text/x-chdr;text/x-c++src;application/json;application/xml;text/html;text/css;application/javascript;application/x-yaml;" > "$data/applications/nakamaru.desktop"
entry --startup "" > "$config/autostart/nakamaru.desktop"
if command -v update-desktop-database >/dev/null; then update-desktop-database "$data/applications"; fi
