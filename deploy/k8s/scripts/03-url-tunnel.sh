#!/usr/bin/env bash
set -euo pipefail

URL=$(kubectl -n sirh logs deployment/cloudflared 2>/dev/null | grep -oE 'https://[a-zA-Z0-9-]+\.trycloudflare\.com' | tail -n 1 || true)
if [ -z "$URL" ]; then
  echo "URL Cloudflare non encore prête. Vérifiez : kubectl -n sirh logs deployment/cloudflared"
  exit 1
fi

echo "Plateforme RH (Web + API) : $URL"
echo "Téléchargement APK        : $URL/apk/RH-Connect-latest.apk"
