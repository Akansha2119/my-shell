#!/usr/bin/env bash
# run.sh – compile and launch the shell
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
SRC="$ROOT/src/main/java"
OUT="$ROOT/out"

mkdir -p "$OUT"
javac -d "$OUT" "$SRC/shell/Main.java"
java -cp "$OUT" shell.Main "$@"
