#!/usr/bin/env bash
# Chạy scripts/smoke.sh qua ingress của k3d.
exec "$(dirname "$0")/smoke-cluster.sh" k3d
