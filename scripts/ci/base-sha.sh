#!/usr/bin/env bash
# base-sha.sh — SHA để so file đổi. PR: base của PR. Push: head_sha của lần CI thành công gần nhất trên nhánh,
# nên push dồn/bị huỷ/hỏng giữa chừng vẫn được tính lại. In rỗng nếu không có (⇒ build cả 4).
# env: EVENT, PR_BASE, GITHUB_REPOSITORY, BRANCH; cần gh + GH_TOKEN (quyền actions: read).
set -uo pipefail
if [ "${EVENT:-}" = pull_request ]; then echo "${PR_BASE:-}"; exit 0; fi
gh api "repos/$GITHUB_REPOSITORY/actions/workflows/ci.yml/runs?branch=$BRANCH&event=push&status=success&per_page=1" \
  --jq '.workflow_runs[0].head_sha // ""' 2>/dev/null || true
