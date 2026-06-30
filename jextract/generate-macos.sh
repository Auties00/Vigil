#!/usr/bin/env bash
#
# Regenerates the macOS FFM bindings for Vigil via jextract. Output lands in
# src/main/java/com/github/auties00/vigil/internal/bindings/macos/.
#
# These bind to the SystemConfiguration and CoreFoundation frameworks, so nothing
# is downloaded or vendored: MacosConnectivityMonitor loads the framework binaries
# with System.load and the generated SymbolLookup.loaderLookup() resolves the symbols.
#
# MUST be run on macOS: jextract reads the local SDK framework headers and the
# emitted layouts are platform specific. The monitor registers a reachability
# callback on a CoreFoundation run loop (via an FFM upcall stub), so it needs the
# SCNetworkReachability callback/run-loop functions below plus the
# kCFRunLoopDefaultMode constant.
#
# Prerequisites: jextract 22+ on PATH (or JEXTRACT_HOME set) and the Xcode command
# line tools (for the macOS SDK frameworks).
#
# Re-run this whenever vigil_macos.h changes.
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

SDK="$(xcrun --show-sdk-path)"
OUT="$ROOT/src/main/java"
PKG="com.github.auties00.vigil.internal.bindings.macos"

"$JEXTRACT" \
  -t "$PKG" \
  --header-class-name SCReachability \
  --output "$OUT" \
  -F "$SDK/System/Library/Frameworks" \
  -I "$SDK/usr/include" \
  --include-function SCNetworkReachabilityCreateWithAddress \
  --include-function SCNetworkReachabilityGetFlags \
  --include-function SCNetworkReachabilitySetCallback \
  --include-function SCNetworkReachabilityScheduleWithRunLoop \
  --include-function SCNetworkReachabilityUnscheduleFromRunLoop \
  --include-function CFRunLoopGetCurrent \
  --include-function CFRunLoopRun \
  --include-function CFRunLoopStop \
  --include-function CFRelease \
  --include-var kCFRunLoopDefaultMode \
  "$DIR/vigil_macos.h"

echo "wrote $OUT/${PKG//.//}/SCReachability.java"
