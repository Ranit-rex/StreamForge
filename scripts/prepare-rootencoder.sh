#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/third_party/RootEncoder"
PIN="cca548ab7942ab50d34dede272d5da90d46c6b67"
if [ ! -d "$DEST/.git" ]; then
  mkdir -p "$(dirname "$DEST")"
  git init "$DEST"
fi
if ! git -C "$DEST" remote get-url origin >/dev/null 2>&1; then
  git -C "$DEST" remote add origin https://github.com/pedroSG94/RootEncoder.git
fi
git -C "$DEST" fetch --depth 1 origin "$PIN"
git -C "$DEST" checkout --detach --force FETCH_HEAD
test "$(git -C "$DEST" rev-parse HEAD)" = "$PIN"
python3 "$ROOT/scripts/patch-rootencoder.py" "$DEST"
