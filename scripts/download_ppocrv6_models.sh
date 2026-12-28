#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ASSET_DIR="$ROOT_DIR/app/src/main/assets/models"
mkdir -p "$ASSET_DIR/det" "$ASSET_DIR/rec"

DET_URL="https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/28fe5895c24fd108c19eb3e8479f4ab385fbfc62/inference.onnx"
REC_URL="https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.onnx"
REC_CONFIG_URL="https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.yml"

curl --fail --location --retry 3 --retry-delay 2 "$DET_URL" -o "$ASSET_DIR/det/inference.onnx"
curl --fail --location --retry 3 --retry-delay 2 "$REC_URL" -o "$ASSET_DIR/rec/inference.onnx"
curl --fail --location --retry 3 --retry-delay 2 "$REC_CONFIG_URL" -o "$ASSET_DIR/rec/inference.yml"

cd "$ROOT_DIR"
echo "d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e  app/src/main/assets/models/det/inference.onnx" | sha256sum --check
echo "5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634  app/src/main/assets/models/rec/inference.onnx" | sha256sum --check
echo "ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1  app/src/main/assets/models/rec/inference.yml" | sha256sum --check
echo "PP-OCRv6 small models downloaded and verified."
