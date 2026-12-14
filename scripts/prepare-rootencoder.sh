#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/third_party/RootEncoder"
if [ ! -d "$DEST/.git" ]; then
  mkdir -p "$(dirname "$DEST")"
  git clone --filter=blob:none --depth 1 --branch 2.8.1 https://github.com/pedroSG94/RootEncoder.git "$DEST"
fi
python3 "$ROOT/scripts/patch-rootencoder.py" "$DEST"
