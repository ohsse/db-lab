#!/usr/bin/env bash
# concurrency/k6/cache.sh — 초기화 → 만료 상태로 준비 → k6 → DB 조회 수. 앱(18080)이 떠 있어야 한다.
# 예: READER=mutex ./k6/cache.sh
#     MODE=steady READER=early ./k6/cache.sh
set -euo pipefail
cd "$(dirname "$0")"
APP=http://localhost:18080
READER=${READER:-plain}
curl -sf -X POST "$APP/lab/reset?total=100" > /dev/null
curl -sf -X POST "$APP/cache/$READER/expire" > /dev/null
args=(-e "READER=$READER")
for name in MODE RATE TTL_MS COST_MS; do
  if [ -n "${!name:-}" ]; then args+=(-e "$name=${!name}"); fi
done
docker run --rm -i grafana/k6:2.4.0 run --quiet "${args[@]}" - < cache.js
printf '[lab] %s %s\n' "$(curl -sf "$APP/cache/loads")" "$(curl -sf "$APP/lab/result")"
