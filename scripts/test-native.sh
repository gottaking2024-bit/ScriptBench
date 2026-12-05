#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
jdk="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
source="$root/runtime/src/main/cpp"
quick="$source/quickjs"
version="$(cat "$quick/VERSION")"

cc -shared -fPIC -O2 -D_GNU_SOURCE -D"CONFIG_VERSION=\"$version\"" -I "$jdk/include" -I "$jdk/include/linux" \
    "$source/bridge.c" "$quick/quickjs.c" "$quick/libregexp.c" "$quick/libunicode.c" "$quick/cutils.c" "$quick/dtoa.c" \
    -lm -o "$temp/libscriptbench.so"
"$jdk/bin/javac" -d "$temp" "$root/tests/dev/scriptbench/runtime/QuickEngine.java"
"$jdk/bin/java" -Djava.library.path="$temp" -classpath "$temp" dev.scriptbench.runtime.QuickEngine "$root"
