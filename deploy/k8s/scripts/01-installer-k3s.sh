#!/usr/bin/env bash
set -euo pipefail

# Installation légère de k3s sur Ubuntu/Debian (VM Azure unique).
# Désactive traefik pour économiser de la RAM (web nginx + cloudflared gèrent l'entrée).
if command -v k3s >/dev/null 2>&1; then
  echo "k3s est déjà installé."
else
  curl -sfL https://get.k3s.io | INSTALL_K3S_EXEC="--disable=traefik --write-kubeconfig-mode=644" sh -
fi

mkdir -p "$HOME/.kube"
sudo cp /etc/rancher/k3s/k3s.yaml "$HOME/.kube/config"
sudo chown "$(id -u):$(id -g)" "$HOME/.kube/config"
chmod 600 "$HOME/.kube/config"

echo "Noeuds k3s :"
kubectl get nodes
