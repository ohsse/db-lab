#!/usr/bin/env bash
# concurrency/k6/run.sh — 초기화 → k6 → 집계를 한 번에 한다. 앱(18080)이 떠 있어야 한다.
# 예: STRATEGY=naive ./k6/run.sh
#     MODE=rate RATE=200 TOTAL=1000 STRATEGY=redis-lua ./k6/run.sh
set -euo pipefail
cd "$(dirname "$0")"
APP=http://localhost:18080
curl -sf -X POST "$APP/lab/reset?total=${TOTAL:-100}&coupons=${COUPONS:-1}" > /dev/null
args=()
for name in MODE STRATEGY REQUESTS VUS RATE DURATION COUPONS HOLD_MS; do
  if [ -n "${!name:-}" ]; then args+=(-e "$name=${!name}"); fi
done
docker run --rm -i grafana/k6:2.4.0 run --quiet "${args[@]}" - < issue.js
printf '[lab] %s\n' "$(curl -sf "$APP/lab/result")"
