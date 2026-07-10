#!/usr/bin/env bash
# Gera o par de chaves RSA (PKCS#8) usado pelo backend para assinar JWTs no Docker Compose.
# As chaves ficam em docker/secrets/jwt (fora do git). Em produção real, gere um par exclusivo.
set -euo pipefail

DIR="$(cd "$(dirname "$0")/.." && pwd)/docker/secrets/jwt"

if [[ -f "$DIR/privateKey.pem" ]]; then
  echo "Chaves já existem em $DIR — nada a fazer."
  exit 0
fi

mkdir -p "$DIR"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$DIR/privateKey.pem" 2>/dev/null
openssl rsa -in "$DIR/privateKey.pem" -pubout -out "$DIR/publicKey.pem" 2>/dev/null
chmod 600 "$DIR/privateKey.pem"
echo "Chaves geradas em $DIR."
