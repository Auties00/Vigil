#!/usr/bin/env bash
#
# Regenerates the BSD FFM bindings for Vigil via jextract. Output lands in
# src/main/java/com/github/auties00/vigil/internal/bindings/bsd/.
#
# These bind to libc, so nothing is downloaded or vendored: the monitor resolves
# the symbols through Linker.nativeLinker().defaultLookup().
#
# MUST be run on a BSD (FreeBSD, OpenBSD, NetBSD, DragonFly): jextract reads the
# local system headers and the emitted struct layouts (ifaddrs, sockaddr,
# rt_msghdr) are platform specific.
#
# Prerequisites: jextract 22+ on PATH (or JEXTRACT_HOME set) and the base system
# headers (shipped with the base system on the BSDs).
#
# Re-run this whenever vigil_bsd.h changes.
#

set -euo pipefail

DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$DIR/.." && pwd)"
if [ -n "${JEXTRACT_HOME:-}" ]; then
  JEXTRACT="$JEXTRACT_HOME/bin/jextract"
else
  JEXTRACT="$(command -v jextract || true)"
fi
[ -n "$JEXTRACT" ] && [ -f "$JEXTRACT" ] || { echo "jextract not found; set JEXTRACT_HOME or add to PATH" >&2; exit 1; }

OUT="$ROOT/src/main/java"
PKG="com.github.auties00.vigil.internal.bindings.bsd"

"$JEXTRACT" \
  -t "$PKG" \
  --header-class-name RouteSocket \
  --output "$OUT" \
  --include-function socket \
  --include-function read \
  --include-function close \
  --include-function getifaddrs \
  --include-function freeifaddrs \
  --include-struct ifaddrs \
  --include-struct sockaddr \
  --include-struct rt_msghdr \
  "$DIR/vigil_bsd.h"

echo "wrote $OUT/${PKG//.//}/RouteSocket.java"
