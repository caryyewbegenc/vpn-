#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GO_CORE_DIR="$ROOT_DIR/go-core"
OUTPUT_DIR="$ROOT_DIR/app/libs"
OUTPUT_AAR="$OUTPUT_DIR/vpncore.aar"

if ! command -v go >/dev/null 2>&1; then
  echo "Error: Go 1.22+ is required." >&2
  exit 1
fi

if ! command -v gomobile >/dev/null 2>&1; then
  echo "Installing gomobile..."
  go install golang.org/x/mobile/cmd/gomobile@latest
  gomobile init
fi

mkdir -p "$OUTPUT_DIR"
cd "$GO_CORE_DIR"
go get golang.org/x/mobile/bind@latest
gomobile bind -v -target=android -androidapi 24 -o "$OUTPUT_AAR" .
echo "Built: $OUTPUT_AAR"
