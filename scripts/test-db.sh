#!/usr/bin/env bash
# Sobe o PostgreSQL de teste do backend (usado quando o Testcontainers não tem acesso ao Docker).
# Uso: ./scripts/test-db.sh [up|down]
set -euo pipefail

NAME=cobrazap-test-pg

case "${1:-up}" in
  up)
    if docker ps -q -f name="$NAME" | grep -q .; then
      echo "$NAME já está rodando."
    else
      docker rm -f "$NAME" 2>/dev/null || true
      docker run -d --name "$NAME" \
        -e POSTGRES_USER=cobrazap -e POSTGRES_PASSWORD=cobrazap -e POSTGRES_DB=cobrazap_test \
        -p 55432:5432 postgres:16-alpine
      until docker exec "$NAME" pg_isready -U cobrazap -q; do sleep 1; done
      echo "$NAME pronto em localhost:55432."
    fi
    ;;
  down)
    docker rm -f "$NAME"
    ;;
  *)
    echo "uso: $0 [up|down]" >&2; exit 1
    ;;
esac
