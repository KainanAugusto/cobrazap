#!/usr/bin/env bash
# Builda o backend localmente (deps ficam em ~/.m2 — muito mais rápido que dentro do container)
# e as imagens do Compose. Uso: ./scripts/build-images.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

echo "→ Backend: package (fast-jar)…"
(cd "$ROOT/backend" && ./mvnw -q package -DskipTests)

echo "→ Imagens Docker…"
docker compose -f "$ROOT/docker-compose.yml" build

echo "Pronto. Suba com: docker compose up -d"
