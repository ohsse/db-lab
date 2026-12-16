#!/usr/bin/env bash
# concurrency/k6/flush-drill.sh — 발급이 한창일 때 Redis를 비우고, 3초 뒤 대사로 되돌린다. 앱(18080)이 떠 있어야 한다.
set -euo pipefail
cd "$(dirname "$0")"
APP=http://localhost:18080
redis() { docker exec coupon-lab-redis redis-cli "$@"; }

curl -sf -X POST "$APP/lab/reset?total=1000" > /dev/null        # 앞 실험의 명단이 남아 있으면 바로 비우게 된다
MODE=rate RATE=200 DURATION=15 VUS=300 TOTAL=1000 STRATEGY=redis-lua ./run.sh &
load=$!
trap 'kill $load 2>/dev/null || true' EXIT
until [ "$(redis SCARD 'coupon:{1}:users')" -ge 300 ]; do sleep 0.1; done
redis FLUSHDB > /dev/null
sleep 3
printf '[drill] FLUSHDB 3초 뒤  %s\n' "$(curl -sf "$APP/lab/diff")"
printf '[drill] 대사가 찾은 차이 %s\n' "$(curl -sf -X POST "$APP/lab/reconcile")"
wait $load
printf '[drill] 부하가 끝난 뒤  %s\n' "$(curl -sf "$APP/lab/diff")"
