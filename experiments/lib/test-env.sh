#!/usr/bin/env bash
# Test env.sh: context kube luôn theo TARGET; KUBE_CONTEXT sót trong shell không được kéo thí nghiệm sang cụm khác.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
fail=0
check() { if eval "$2"; then echo "OK   $1"; else echo "SAI  $1"; fail=1; fi; }
ctx() { env -u KUBE_CONTEXT "$@" bash -c "source '$DIR/env.sh' 2>/dev/null && echo \"\$KUBE_CONTEXT\""; }
check "TARGET=k3d ⇒ context k3d-cinema" '[ "$(ctx TARGET=k3d)" = k3d-cinema ]'
check "TARGET=gcp ⇒ context cinema-gcp" '[ "$(ctx TARGET=gcp DOMAIN=example.vn)" = cinema-gcp ]'
check "KUBE_CONTEXT khớp TARGET ⇒ chạy bình thường" '[ "$(ctx TARGET=k3d KUBE_CONTEXT=k3d-cinema)" = k3d-cinema ]'
check "TARGET=k3d mà KUBE_CONTEXT=cinema-gcp ⇒ dừng, không nhắm cụm GCP" '! ctx TARGET=k3d KUBE_CONTEXT=cinema-gcp >/dev/null'
check "TARGET=gcp mà KUBE_CONTEXT=k3d-cinema ⇒ dừng" '! ctx TARGET=gcp DOMAIN=example.vn KUBE_CONTEXT=k3d-cinema >/dev/null'
exit $fail
