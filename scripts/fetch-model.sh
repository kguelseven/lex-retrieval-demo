#!/usr/bin/env bash
# Fetches the embedding model for a local run outside Docker.
# `docker compose up` does not need this: the Dockerfile bakes the same files
# into the image.
set -euo pipefail

REPO="https://huggingface.co/intfloat/multilingual-e5-base/resolve/main/onnx"
TARGET="$(cd "$(dirname "$0")/.." && pwd)/models"

mkdir -p "$TARGET"
for file in model.onnx tokenizer.json; do
    if [ -f "$TARGET/$file" ]; then
        echo "$file already present, skipped"
        continue
    fi
    echo "downloading $file ..."
    curl -fL --progress-bar -o "$TARGET/$file" "$REPO/$file"
done

echo "model is in $TARGET"
