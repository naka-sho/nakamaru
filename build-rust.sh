#!/bin/sh
set -eu
cd "$(dirname "$0")"
export PATH="$HOME/.cargo/bin:$PATH"
if ! command -v pkg-config >/dev/null || ! pkg-config --exists 'gtk4 >= 4.12' gtksourceview-5; then
    # Ubuntu 24.04 ships the runtime libraries without unversioned linker names.
    . /etc/os-release
    if [ "$ID" != ubuntu ] || [ "$VERSION_ID" != 24.04 ] || [ "$(uname -m)" != x86_64 ]; then
        echo 'Install pkg-config, GTK 4.12+ and GtkSourceView 5 development files' >&2
        exit 1
    fi
    export LIBRARY_PATH="$PWD/build/rust/lib"
    mkdir -p "$LIBRARY_PATH"
    link_lib() {
        lib=$1
        key=$2
        file=/usr/lib/x86_64-linux-gnu/lib$lib.so.$3
        if [ ! -f "$file" ]; then echo "Missing $file" >&2; exit 1; fi
        ln -sf "$file" "$LIBRARY_PATH/lib$lib.so"
        export "SYSTEM_DEPS_${key}_NO_PKG_CONFIG=1" "SYSTEM_DEPS_${key}_LIB=$lib"
    }
    link_lib glib-2.0 GLIB_2_0 0
    link_lib gobject-2.0 GOBJECT_2_0 0
    link_lib gio-2.0 GIO_2_0 0
    link_lib pango-1.0 PANGO 0
    link_lib cairo CAIRO 2
    link_lib cairo-gobject CAIRO_GOBJECT 2
    link_lib gdk_pixbuf-2.0 GDK_PIXBUF_2_0 0
    link_lib graphene-1.0 GRAPHENE_GOBJECT_1_0 0
    link_lib gtk-4 GTK4 1
    link_lib gtksourceview-5 GTKSOURCEVIEW_5 0
fi
cd rust
if [ "${1:-}" = test ]; then
    cargo test --release --locked
    cargo test --release --locked -- --ignored --test-threads=1
else
    cargo build --release --locked
fi
