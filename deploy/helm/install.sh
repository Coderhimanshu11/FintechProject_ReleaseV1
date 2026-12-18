#!/usr/bin/env bash
# Installs every platform service from the one shared chart.
#
#   ./install.sh <image-tag>       # tag is the git SHA produced by CI
set -euo pipefail

TAG="${1:?usage: install.sh <image-tag>}"
NAMESPACE="${NAMESPACE:-fintech}"
CHART="$(dirname "$0")/fintech-service"

kubectl apply -f "$(dirname "$0")/../k8s/00-namespace.yaml"
kubectl apply -f "$(dirname "$0")/../k8s/01-config.yaml"

for service in ledger-service payment-service identity-service customer-service intelligence-service; do
  echo "==> $service"
  helm upgrade --install "$service" "$CHART" \
    --namespace "$NAMESPACE" \
    --values "$(dirname "$0")/values/${service}.yaml" \
    --set "image.tag=${TAG}" \
    --wait --timeout 5m
done

echo "Platform deployed at tag ${TAG}"
kubectl -n "$NAMESPACE" get deploy,hpa,pdb
