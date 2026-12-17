#!/usr/bin/env bash
# kafka/scripts/run.sh — 시나리오 하나를 새 토픽·새 그룹·빈 테이블로 실행하고 건수를 집계한다.
# 사용: ./scripts/run.sh <slow|loop|crash|stop|assignor>
# 예:   ./scripts/run.sh slow                       처리가 느려 그룹에서 빠지는 A, 이어받는 B
#       IDEMPOTENT=true ./scripts/run.sh slow       같은 상황에 멱등 처리
#       MAX_POLL_RECORDS=1 ./scripts/run.sh slow    한 번에 한 건만 받기
#       ./scripts/run.sh loop                       이어받을 B가 없을 때. 첫 건부터 75초 동안 본다
#       ./scripts/run.sh crash                      4건째 반영 직후 강제 종료, 다시 기동
#       ACK_MODE=record ./scripts/run.sh crash      건마다 커밋할 때의 강제 종료
#       ./scripts/run.sh stop                       4건째 반영 직후 정상 종료, 다시 기동
#       DELAY_MS=6000 ./scripts/run.sh stop         남은 처리(36초)가 스프링의 종료 제한(30초)보다 길 때
#       ASSIGNOR=org.apache.kafka.clients.consumer.CooperativeStickyAssignor ./scripts/run.sh assignor
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash가 컨테이너 안의 경로를 Windows 경로로 바꾸지 않게 한다

SCENARIO=${1:?시나리오를 적는다: slow, loop, crash, stop, assignor}
COMMAND=${COMMAND:-ADJUST}  # ADJUST면 +1을 10번, SET이면 25로 맞추기를 10번
RUN="$SCENARIO-$(date +%H%M%S)"
JAR=build/libs/kafka-lab-0.0.1.jar
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
mkdir -p logs
[ -f "$JAR" ] || { echo "먼저 ./gradlew bootJar 를 실행한다"; exit 1; }

sql()   { docker exec -i kafka-lab-pg psql -U lab -d lab -qAt "$@"; }
kafka() { local cli=$1; shift; docker exec -i kafka-lab-broker "/opt/kafka/bin/$cli" --bootstrap-server localhost:9092 "$@"; }

pids=()
cleanup() { for p in "${pids[@]}"; do kill -9 "$p" 2>/dev/null || true; done; }
trap cleanup EXIT

# 앱을 배경에서 띄운다. 예: app A CRASH_AFTER=4
app() {
  local name=$1; shift
  env TOPIC="$RUN" GROUP="$RUN" INSTANCE="$name" "$@" "$JAVA" -jar "$JAR" > "logs/$RUN-$name.log" 2>&1 &
  pids+=($!)
}
# 조건이 참이 될 때까지 기다린다. 예: wait_for 60 "설명" 명령...
wait_for() {
  local limit=$1 what=$2 end=$((SECONDS + $1)); shift 2
  while ((SECONDS < end)); do "$@" && return 0; sleep 0.5; done
  echo "시간 초과($limit초): $what. logs/$RUN-*.log 를 본다" >&2; exit 1
}
received()  { [ "$(sql -c "SELECT count(*) FROM delivery WHERE instance = '$1'")" -ge "$2" ]; }
in_log()    { grep -q "$2" "logs/$RUN-$1.log"; }
gone()      { ! kill -0 "$1" 2>/dev/null; }
committed() { kafka kafka-consumer-groups.sh --describe --group "$RUN" 2>/dev/null | awk -v t="$RUN" '$2 == t { print $4 }'; }
all_committed() { [ "$(committed)" = 10 ]; }

# 명령 10건을 컨슈머보다 먼저 쌓는다. 그래야 첫 poll이 10건을 한꺼번에 받는다
load() {
  local value=1; [ "$COMMAND" = SET ] && value=25
  for n in $(seq 1 10); do
    echo "pump-1|{\"eventId\":\"e$n\",\"deviceId\":\"pump-1\",\"seq\":$n,\"type\":\"$COMMAND\",\"value\":$value}"
  done | kafka kafka-console-producer.sh --topic "$RUN" --property parse.key=true --property 'key.separator=|'
}

report() {
  echo "[결과] $RUN"
  sql -c "SELECT format('[결과] 시도 %s = 반영 %s + 건너뜀 %s + 미완 %s | 설정값 %s | 이력 %s행',
            count(*), count(*) FILTER (WHERE outcome = 'APPLIED'), count(*) FILTER (WHERE outcome = 'SKIPPED'),
            count(*) FILTER (WHERE outcome IS NULL), (SELECT setpoint FROM device_state),
            (SELECT count(*) FROM processed_event)) FROM delivery"
  sql -c "SELECT format('[결과] %s: 오프셋 %s', instance, string_agg(koffset || CASE outcome WHEN 'SKIPPED' THEN '(건너뜀)' ELSE '' END, ' ' ORDER BY id))
            FROM delivery GROUP BY instance ORDER BY min(id)"
  echo "[결과] 커밋된 오프셋 $(committed)"
}

sql < src/main/resources/schema.sql 2>/dev/null
# 새 브로커는 첫 그룹 조회 때 오프셋 저장용 토픽을 만든다. 실험 로그에 그 재시도가 섞이지 않게 미리 만든다
if ! kafka kafka-topics.sh --list | grep -q __consumer_offsets; then
  kafka kafka-consumer-groups.sh --describe --group warmup > /dev/null 2>&1 || true
  sleep 5
fi
PARTITIONS=1; [ "$SCENARIO" = assignor ] && PARTITIONS=3
kafka kafka-topics.sh --create --topic "$RUN" --partitions "$PARTITIONS" > /dev/null

case "$SCENARIO" in
  slow)   # A는 한 건에 2초. 10건이면 20초라 max.poll.interval.ms(10초)를 넘긴다
    load
    export MAX_POLL_INTERVAL_MS=10000
    app A DELAY_MS=2000
    wait_for 60 "A가 첫 건을 받지 못했다" received A 1
    app B DELAY_MS=0
    wait_for 120 "10건이 모두 커밋되지 않았다" all_committed
    sleep 15   # A가 늦게 처리하는 건까지 본다
    ;;
  loop)   # 이어받을 컨슈머가 없으면 A가 쫓겨났다가 다시 들어와 같은 레코드를 또 받는다
    load
    app A DELAY_MS=2000 MAX_POLL_INTERVAL_MS=10000
    wait_for 60 "A가 첫 건을 받지 못했다" received A 1
    sleep 75
    echo "[결과] A가 그룹에서 빠진 횟수 $(grep -c 'sending LeaveGroup request' "logs/$RUN-A.log")"
    ;;
  crash|stop)
    load
    if [ "$SCENARIO" = crash ]; then app A CRASH_AFTER=4; else app A DELAY_MS="${DELAY_MS:-200}" STOP_AFTER=4; fi
    wait_for 120 "A가 끝나지 않았다" gone "${pids[0]}"
    echo "[결과] A가 끝난 뒤 커밋된 오프셋 $(committed)"
    app B DELAY_MS=0
    wait_for 60 "B가 뜨지 않았다" in_log B "Started KafkaLabApplication"
    wait_for 120 "B가 파티션을 받지 못했다" in_log B "partitions assigned"
    wait_for 30 "10건이 모두 커밋되지 않았다" all_committed
    sleep 3
    ;;
  assignor)   # 파티션 3개, 컨슈머 2개로 안정된 뒤 C를 더한다
    app A; app B
    wait_for 60 "A가 파티션을 받지 못했다" in_log A "partitions assigned"
    wait_for 60 "B가 파티션을 받지 못했다" in_log B "partitions assigned"
    sleep 8
    echo "[결과] C가 들어오기 전 $(date +%T)"
    app C
    wait_for 60 "C가 파티션을 받지 못했다" in_log C "partitions assigned: \[$RUN"
    sleep 8
    grep -hE "partitions (assigned|revoked|lost)" logs/"$RUN"-*.log | sort
    exit 0
    ;;
  *) echo "모르는 시나리오: $SCENARIO"; exit 1 ;;
esac
report
