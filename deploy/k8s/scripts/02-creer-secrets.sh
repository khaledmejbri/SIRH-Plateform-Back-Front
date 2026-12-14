#!/usr/bin/env bash
set -euo pipefail

# Crée le namespace sirh, le secret applicatif sirh-secrets (aléatoire) et ghcr-secret.
# Variables optionnelles à passer avant l'exécution pour ghcr-secret :
#   GHCR_USER=khaledmejbri GHCR_TOKEN=<PAT_READ_PACKAGES> bash 02-creer-secrets.sh

kubectl apply -f "$(dirname "$0")/../00-namespace.yaml"

if kubectl -n sirh get secret sirh-secrets >/dev/null 2>&1; then
  echo "Secret sirh-secrets déjà présent (conservé)."
else
  kubectl -n sirh create secret generic sirh-secrets \
    --from-literal=POSTGRES_USER="sirh" \
    --from-literal=POSTGRES_PASSWORD="$(openssl rand -hex 24)" \
    --from-literal=INTERNAL_API_TOKEN="$(openssl rand -hex 32)" \
    --from-literal=PRESENCE_QR_HMAC_SECRET="$(openssl rand -hex 32)" \
    --from-literal=MINIO_ROOT_USER="sirh-minio" \
    --from-literal=MINIO_ROOT_PASSWORD="$(openssl rand -hex 24)"
  echo "Secret sirh-secrets créé."
fi

if [ -n "${GHCR_USER:-}" ] && [ -n "${GHCR_TOKEN:-}" ]; then
  kubectl -n sirh create secret docker-registry ghcr-secret \
    --docker-server=ghcr.io \
    --docker-username="$GHCR_USER" \
    --docker-password="$GHCR_TOKEN" \
    --dry-run=client -o yaml | kubectl apply -f -
  echo "Secret ghcr-secret mis à jour."
else
  echo "AVERTISSEMENT : GHCR_USER / GHCR_TOKEN non fournis ; crée ghcr-secret si les images ghcr.io sont privées."
fi
