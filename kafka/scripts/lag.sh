#!/usr/bin/env bash
# kafka/scripts/lag.sh — 모듈 3. 파티션 4개에 명령 400건을 쌓고, 컨슈머 수(concurrency)와 키 분포에 따라 lag이 어떻게 줄어드는지 본다.
# 사용: [CONCURRENCY=N] ./scripts/lag.sh <uniform|skew>
# 예:   ./scripts/lag.sh uniform                  설비 40대 × 10건, 컨슈머 1개
#       CONCURRENCY=4 ./scripts/lag.sh uniform    컨슈머 = 파티션 수
#       CONCURRENCY=8 ./scripts/lag.sh uniform    컨슈머 > 파티션 수
#       CONCURRENCY=4 ./scripts/lag.sh skew       설비 하나가 200건(절반)
#       CONCURRENCY=8 ./scripts/lag.sh skew
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash가 컨테이너 안의 경로를 Windows 경로로 바꾸지 않게 한다

SCENARIO=${1:?시나리오를 적는다: uniform, skew}
CONCURRENCY=${CONCURRENCY:-1}
PARTITIONS=4 TOTAL=400
RUN="$SCENARIO-c$CONCURRENCY-$(date +%H%M%S)"
JAR=build/libs/kafka-lab-0.0.1.jar
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
mkdir -p logs
[ -f "$JAR" ] || { echo "먼저 ./gradlew bootJar 를 실행한다"; exit 1; }

sql()   { docker exec -i kafka-lab-pg psql -U lab -d lab -qAt "$@"; }
kafka() { local cli=$1; shift; docker exec -i kafka-lab-broker "/opt/kafka/bin/$cli" --bootstrap-server localhost:9092 "$@"; }

pids=()
cleanup() { for p in "${pids[@]}"; do kill -9 "$p" 2>/dev/null || true; done; }
trap cleanup EXIT

wait_for() {
  local limit=$1 what=$2 end=$((SECONDS + $1)); shift 2
  while ((SECONDS < end)); do
    "$@" && return 0
    kill -0 "${pids[0]:-$$}" 2>/dev/null || { echo "앱이 끝났다: $what. logs/$RUN-A.log 를 본다" >&2; exit 1; }
    sleep 0.2
  done
  echo "시간 초과($limit초): $what. logs/$RUN-A.log 를 본다" >&2; exit 1
}
processed() { [ "$(sql -c 'SELECT count(*) FROM lag_record')" -ge "$1" ]; }
# 파티션별 커밋된 오프셋·끝 오프셋·lag·컨슈머. 컨슈머가 없으면 '-'
describe() {
  kafka kafka-consumer-groups.sh --describe --group "$RUN" 2>/dev/null |
    awk -v t="$RUN" '$2 == t { printf "  파티션 %s  커밋 %4s  끝 %4s  lag %4s  컨슈머 %s\n", $3, $4, $5, $6, $9 }' | sort
}

# 키 = 설비. 같은 설비의 명령은 같은 파티션으로 간다(기본 파티셔너: 키 해시 % 파티션 수)
load() {
  if [ "$SCENARIO" = skew ]; then
    # pump-1이 200건, pump-2~pump-21이 10건씩
    { for i in $(seq 1 200); do echo "pump-1|c$i"; done
      for d in $(seq 2 21); do for i in $(seq 1 10); do echo "pump-$d|c$i"; done; done; }
  else
    for d in $(seq 1 40); do for i in $(seq 1 10); do echo "pump-$d|c$i"; done; done
  fi | kafka kafka-console-producer.sh --topic "$RUN" --property parse.key=true --property 'key.separator=|'
}

sql < src/main/resources/lag-schema.sql 2>/dev/null
if ! kafka kafka-topics.sh --list | grep -q __consumer_offsets; then
  kafka kafka-consumer-groups.sh --describe --group warmup > /dev/null 2>&1 || true
  sleep 5
fi
kafka kafka-topics.sh --create --topic "$RUN" --partitions $PARTITIONS > /dev/null
kafka kafka-topics.sh --create --topic "$RUN-idle" --partitions 1 > /dev/null   # 모듈 1 리스너를 쉬게 한다
load
echo "[결과] $RUN"
echo "[결과] 파티션별 레코드 수 $(kafka kafka-get-offsets.sh --topic "$RUN" | sort | awk -F: '{ printf "%s:%s ", $2, $3 }')"

# 컨슈머가 하나도 없을 때의 lag. 그룹의 커밋 위치를 맨 앞으로 만들어 두면 describe가 보여 준다
kafka kafka-consumer-groups.sh --group "$RUN" --topic "$RUN" --reset-offsets --to-earliest --execute > /dev/null
echo "[lag] 컨슈머를 띄우기 전"; describe

# 한 번에 받는 건수를 10으로 줄인다. 커밋이 묶음마다 일어나므로, 크면 lag이 묶음 단위로 한꺼번에 줄어 보인다
env TOPIC="$RUN-idle" GROUP="$RUN-idle" INSTANCE=A SPRING_PROFILES_ACTIVE=lag MAX_POLL_RECORDS=10 \
    LAG_TOPIC="$RUN" LAG_GROUP="$RUN" LAG_CONCURRENCY="$CONCURRENCY" \
    "$JAVA" -jar "$JAR" > "logs/$RUN-A.log" 2>&1 &
pids+=($!)
wait_for 120 "절반을 처리하지 못했다" processed $((TOTAL / 2))
echo "[lag] 절반($((TOTAL / 2))건)을 처리한 때"; describe
wait_for 300 "모두 처리하지 못했다" processed $TOTAL
sleep 3   # 마지막 커밋을 기다린다
# --describe는 파티션을 가진 컨슈머만 보인다. 노는 컨슈머까지 보려면 --members다
echo "[할당] 멤버별 파티션 수"
kafka kafka-consumer-groups.sh --describe --group "$RUN" --members 2>/dev/null |
  awk -v g="$RUN" '$1 == g { printf "  %s  파티션 %s개\n", $4, $5 }' | sort -V

echo "[결과] 컨슈머별 처리 건수(파티션)"
sql -c "SELECT format('[결과]   c%s: %s건 (%s)', regexp_replace(consumer, '.*-(\d+)-C-\d+$', '\1'), count(*),
          string_agg(DISTINCT 'p' || kpartition, ' ')) FROM lag_record GROUP BY consumer ORDER BY 1"
sql -c "SELECT format('[결과] 일한 컨슈머 %s / %s, 노는 컨슈머 %s, 가장 바쁜 컨슈머 %s건, 같은 레코드를 두 번 처리 %s건',
          count(DISTINCT consumer), $CONCURRENCY, $CONCURRENCY - count(DISTINCT consumer),
          (SELECT max(n) FROM (SELECT count(*) n FROM lag_record GROUP BY consumer) x),
          count(*) - count(DISTINCT (kpartition, koffset))) FROM lag_record"
sql -c "SELECT format('[결과] 첫 건부터 마지막 건까지 %s초', round(extract(epoch FROM max(at) - min(at))::numeric, 1)) FROM lag_record"
echo "[lag] 끝난 뒤"; describe
