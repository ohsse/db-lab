#!/usr/bin/env bash
# kafka/scripts/outbox.sh — 모듈 4. 제어 요청 10건을 저장하고 발행하는 도중에 끊거나 브로커를 끈 뒤, 요청·토픽·설비를 대사한다.
# 사용: ./scripts/outbox.sh <crash|outage> <after-commit|in-tx|outbox>
# 예:   ./scripts/outbox.sh crash after-commit           10번 요청을 DB에 커밋한 직후 끊는다
#       ./scripts/outbox.sh crash in-tx                  10번 명령을 발행한 직후, DB 커밋 전에 끊는다
#       CRASH_AT=4 ./scripts/outbox.sh crash in-tx       4번에서 끊고, 다시 띄워 5~10번을 받는다
#       ./scripts/outbox.sh crash outbox                 커밋 직후 끊고, Relay도 4건째를 보낸 직후 끊는다
#       ./scripts/outbox.sh outage after-commit          4~7번 요청을 받는 동안 브로커가 꺼져 있다
#       ./scripts/outbox.sh outage outbox
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash가 컨테이너 안의 경로를 Windows 경로로 바꾸지 않게 한다

SCENARIO=${1:?시나리오를 적는다: crash, outage}
MODE=${2:?발행 방식을 적는다: after-commit, in-tx, outbox}
CRASH_AT=${CRASH_AT:-10}
case "$SCENARIO:$MODE" in
  crash:after-commit|crash:in-tx|crash:outbox|outage:after-commit|outage:outbox) ;;
  *) echo "모르는 조합: $SCENARIO $MODE"; exit 1 ;;
esac
RUN="$SCENARIO-$MODE-$(date +%H%M%S)"
JAR=build/libs/kafka-lab-0.0.1.jar
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
mkdir -p logs
[ -f "$JAR" ] || { echo "먼저 ./gradlew bootJar 를 실행한다"; exit 1; }

sql()   { docker exec -i kafka-lab-pg psql -U lab -d lab -qAt "$@"; }
kafka() { local cli=$1; shift; docker exec -i kafka-lab-broker "/opt/kafka/bin/$cli" --bootstrap-server localhost:9092 "$@"; }

pids=() stopped=
cleanup() {
  for p in "${pids[@]}"; do kill -9 "$p" 2>/dev/null || true; done
  rm -f logs/"$RUN".go*
  if [ -n "$stopped" ]; then docker start kafka-lab-broker > /dev/null; fi   # 중간에 끊어도 브로커를 꺼 둔 채 두지 않는다
}
trap cleanup EXIT

# 앱을 배경에서 띄운다. 예: app W request FROM=5
app() {
  local name=$1 profile=$2; shift 2
  env TOPIC="$RUN-idle" GROUP="$RUN-idle-$name" INSTANCE="$name" SPRING_PROFILES_ACTIVE="$profile" \
      OUTBOX_TOPIC="$RUN" PUBLISH="$MODE" GATE_FILE="logs/$RUN.go" "$@" \
      "$JAVA" -jar "$JAR" "${props[@]}" > "logs/$RUN-$name.log" 2>&1 &
  pids+=($!)
  disown   # 끊은 앱마다 bash가 "Killed"를 찍지 않게 한다
}
wait_for() {
  local limit=$1 what=$2 end=$((SECONDS + $1)); shift 2
  while ((SECONDS < end)); do "$@" && return 0; sleep 0.2; done
  echo "시간 초과($limit초): $what. logs/$RUN-*.log 를 본다" >&2; exit 1
}
in_log()    { grep -q "$2" "logs/$RUN-$1.log"; }
failures()  { [ "$(grep -c '발행 실패' "logs/$RUN-$1.log")" -ge "$2" ]; }
gone()      { ! kill -0 "$1" 2>/dev/null; }
pending()   { sql -c 'SELECT count(*) FROM outbox WHERE published_at IS NULL'; }
drained()   { [ "$(pending)" = 0 ]; }
healthy()   { [ "$(docker inspect -f '{{.State.Health.Status}}' kafka-lab-broker)" = healthy ]; }
records()   { kafka kafka-get-offsets.sh --topic "$RUN" | awk -F: '{ print $3 }'; }
consumed()  { [ "$(sql -c 'SELECT count(*) FROM attempt')" -ge "$1" ]; }

sql < src/main/resources/outbox-schema.sql 2>/dev/null
sql < src/main/resources/failure-schema.sql 2>/dev/null
if ! kafka kafka-topics.sh --list | grep -q __consumer_offsets; then
  kafka kafka-consumer-groups.sh --describe --group warmup > /dev/null 2>&1 || true
  sleep 5
fi
for t in "$RUN" "$RUN-dlt" "$RUN-idle"; do kafka kafka-topics.sh --create --topic "$t" --partitions 1 > /dev/null; done
echo "[결과] $RUN"

props=()
if [ "$SCENARIO" = crash ]; then
  app W1 request CRASH_AT="$CRASH_AT"
  wait_for 60 "W1이 끊기지 않았다" gone "${pids[0]}"
  if ((CRASH_AT < 10)); then
    app W2 request FROM=$((CRASH_AT + 1))
    wait_for 60 "W2가 요청을 끝내지 못했다" in_log W2 "요청 끝"
  fi
  if [ "$MODE" = outbox ]; then
    echo "[결과] 요청을 끊은 뒤 보내지 않은 행 $(pending)"
    app R1 relay RELAY_CRASH_AFTER=4
    wait_for 60 "R1이 끊기지 않았다" gone "${pids[-1]}"
    echo "[결과] Relay를 끊은 뒤 보내지 않은 행 $(pending), 토픽 $(records)건"
    app R2 relay
    wait_for 60 "보내지 않은 행이 남았다" drained
  fi
else
  # 결과가 빨리 나오게 발행 한도를 5초로 줄인다(기본값 2분)
  props=(--spring.kafka.producer.properties.delivery.timeout.ms=5000 --spring.kafka.producer.properties.request.timeout.ms=2000
         --spring.kafka.producer.properties.max.block.ms=5000)
  if [ "$MODE" = outbox ]; then app R relay; fi
  app W request GATES=4,8
  wait_for 60 "W가 3번까지 받지 못했다" in_log W "대기 4번 앞"
  if [ "$MODE" = outbox ]; then wait_for 30 "Relay가 3번까지 보내지 못했다" drained; fi
  stopped=1; docker stop kafka-lab-broker > /dev/null
  touch "logs/$RUN.go4"
  wait_for 60 "W가 7번까지 받지 못했다" in_log W "대기 8번 앞"
  if [ "$MODE" = outbox ]; then wait_for 60 "Relay가 실패를 만나지 않았다" failures R 1; fi
  echo "[결과] 브로커가 꺼진 동안: 저장한 요청 $(sql -c 'SELECT count(*) FROM control_request'), 보내지 않은 outbox 행 $(pending)"
  docker start kafka-lab-broker > /dev/null
  wait_for 90 "브로커가 돌아오지 않았다" healthy
  stopped=
  touch "logs/$RUN.go8"
  wait_for 60 "W가 요청을 끝내지 못했다" in_log W "요청 끝"
  if [ "$MODE" = outbox ]; then wait_for 60 "보내지 않은 행이 남았다" drained; fi
fi

# 받는 쪽은 모듈 2의 블로킹 리스너 그대로다. 이력(멱등)·순번·만료 확인을 모두 켠다
N=$(records)
props=()
app C blocking FAILURE_TOPIC="$RUN" FAILURE_GROUP="$RUN" ORDER_GUARD=true EXPIRY_GUARD=true
wait_for 60 "컨슈머가 $N건을 처리하지 못했다" consumed "$N"

echo "[결과] 발행 콜백(요청 쪽): 성공 $(cat logs/"$RUN"-W*.log | grep -c '발행 성공' || true), 실패 $(cat logs/"$RUN"-W*.log | grep -c '발행 실패' || true)"
sql -c "SELECT format('[대사] 요청 %s건, 토픽 $N건 | 유실 %s | 유령 %s',
          (SELECT count(*) FROM control_request),
          (SELECT count(*) || coalesce(' (' || string_agg(event_id, ' ' ORDER BY seq) || ')', '') FROM control_request q
            WHERE NOT EXISTS (SELECT 1 FROM attempt a WHERE a.event_id = q.event_id)),
          (SELECT count(DISTINCT event_id) || coalesce(' (' || string_agg(DISTINCT event_id, ' ') || ')', '') FROM attempt a
            WHERE NOT EXISTS (SELECT 1 FROM control_request q WHERE q.event_id = a.event_id)))"
sql -c "SELECT format('[대사] 반영 %s | 중복이라 건너뜀 %s | 낡아서 거절 %s | 만료 %s',
          count(*) FILTER (WHERE outcome = 'APPLIED'),
          count(*) FILTER (WHERE outcome = 'DUPLICATE') || coalesce(' (' || string_agg(event_id, ' ') FILTER (WHERE outcome = 'DUPLICATE') || ')', ''),
          count(*) FILTER (WHERE outcome = 'STALE') || coalesce(' (' || string_agg(event_id, ' ') FILTER (WHERE outcome = 'STALE') || ')', ''),
          count(*) FILTER (WHERE outcome = 'EXPIRED')) FROM attempt"
sql -c "SELECT format('[대사] 보내는 쪽 목표값 %s, 설비 설정값 %s', (SELECT target FROM device_target), (SELECT setpoint FROM device_status))"

if [ "$MODE" = outbox ]; then
  echo "[일생] e4"
  sql -c "SELECT format('  %s  %s', to_char(at, 'HH24:MI:SS.MS'), what) FROM (
            SELECT created_at AS at, 1 AS k, format('요청 저장 + outbox 저장 (순번 %s, 값 %s)', seq, value) AS what FROM control_request WHERE event_id = 'e4'
            UNION ALL SELECT published_at, 2, format('도착 확인 뒤 표시 (오프셋 %s)', koffset) FROM outbox WHERE event_id = 'e4'
            UNION ALL SELECT at, 3, format('컨슈머 %s (오프셋 %s)', outcome, koffset) FROM attempt WHERE event_id = 'e4') x ORDER BY at, k"
fi
