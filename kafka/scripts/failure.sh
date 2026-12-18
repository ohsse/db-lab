#!/usr/bin/env bash
# kafka/scripts/failure.sh — 모듈 2 시나리오 하나를 새 토픽·새 그룹·빈 테이블로 실행하고, 명령마다 시도와 행선지를 집계한다.
# 사용: ./scripts/failure.sh <transient|exhaust|poison|nonblocking|late>
# 예:   ./scripts/failure.sh transient                        e3의 설비 호출이 두 번 실패한 뒤 성공한다. 블로킹 재시도
#       ./scripts/failure.sh exhaust                          e3이 네 번 실패한다. 재시도 3회를 다 쓰고 DLT로 간다
#       REPLAY=true ./scripts/failure.sh exhaust              이어서 DLT의 e3을 원래 토픽에 다시 넣는다
#       REPLAY=true ORDER_GUARD=true ./scripts/failure.sh exhaust    순번 확인을 켜고 다시 넣는다
#       ./scripts/failure.sh poison                           e5가 읽을 수 없는 메시지다
#       NOT_RETRYABLE=true ./scripts/failure.sh poison        읽을 수 없는 메시지는 재시도하지 않는다
#       ./scripts/failure.sh nonblocking                      transient와 같은 장애를 재시도 토픽으로 넘긴다
#       ORDER_GUARD=true ./scripts/failure.sh nonblocking
#       ./scripts/failure.sh late                             e1~e5는 컨슈머가 뜨기 전에 만료된다
#       EXPIRY_GUARD=true ./scripts/failure.sh late
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1   # Git Bash가 컨테이너 안의 경로를 Windows 경로로 바꾸지 않게 한다

SCENARIO=${1:?시나리오를 적는다: transient, exhaust, poison, nonblocking, late}
RUN="$SCENARIO-$(date +%H%M%S)"
JAR=build/libs/kafka-lab-0.0.1.jar
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
mkdir -p logs
[ -f "$JAR" ] || { echo "먼저 ./gradlew bootJar 를 실행한다"; exit 1; }

MODE=blocking FAIL_TIMES=0
case "$SCENARIO" in
  transient)   FAIL_TIMES=2 ;;
  exhaust)     FAIL_TIMES=4 ;;
  poison|late) ;;
  nonblocking) MODE=nonblocking FAIL_TIMES=2 ;;
  *) echo "모르는 시나리오: $SCENARIO"; exit 1 ;;
esac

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
    sleep 0.5
  done
  echo "시간 초과($limit초): $what. logs/$RUN-A.log 를 본다" >&2; exit 1
}
committed() { kafka kafka-consumer-groups.sh --describe --group "$RUN" 2>/dev/null | awk -v t="$RUN" '$2 == t { print $4 }'; }
dlt_count() { kafka kafka-get-offsets.sh --topic "$RUN-dlt" 2>/dev/null | awk -F: '{ s += $3 } END { print s + 0 }'; }
finals()    { sql -c "SELECT count(*) FROM attempt WHERE outcome <> 'FAILED'"; }
# 명령마다 끝이 났다: 반영·거절로 끝났거나 DLT에 있다
settled()   { [ $(( $(finals) + $(dlt_count) )) -ge "$1" ] && [ "$(committed)" = "$2" ]; }
replayed()  { [ "$(sql -c "SELECT count(*) FROM attempt WHERE event_id = 'e3' AND outcome <> 'FAILED'")" -ge 1 ]; }

now_ms() { date +%s%3N; }
# 순번 n의 명령. 값은 순번 × 10이라 설정값만 보고도 어느 명령이 마지막에 반영됐는지 안다
command() { echo "pump-1|{\"eventId\":\"e$1\",\"deviceId\":\"pump-1\",\"seq\":$1,\"value\":$(($1 * 10)),\"expiresAt\":$(( $(now_ms) + $2 ))}"; }
produce() { kafka kafka-console-producer.sh --topic "$1" --property parse.key=true --property 'key.separator=|'; }

load() {
  case "$SCENARIO" in
    late)   # 컨슈머가 멈춰 있던 동안 쌓인 명령. 유효 시간 5초가 지난 뒤에 컨슈머가 뜬다
      for n in 1 2 3 4 5; do command $n 5000; done | produce "$RUN"
      sleep 8
      for n in 6 7 8 9 10; do command $n 60000; done | produce "$RUN" ;;
    poison)
      for n in $(seq 1 10); do
        if [ $n = 5 ]; then echo 'pump-1|{"eventId":"e5","deviceId":"pump-1","seq":5,'; else command $n 60000; fi
      done | produce "$RUN" ;;
    *)
      for n in $(seq 1 10); do command $n 60000; done | produce "$RUN" ;;
  esac
}

report() {
  echo "[결과] $RUN"
  sql -c "SELECT format('[결과] 시도 %s = 반영 %s + 중복 %s + 낡음 %s + 만료 %s + 실패 %s',
            count(*), count(*) FILTER (WHERE outcome = 'APPLIED'), count(*) FILTER (WHERE outcome = 'DUPLICATE'),
            count(*) FILTER (WHERE outcome = 'STALE'), count(*) FILTER (WHERE outcome = 'EXPIRED'),
            count(*) FILTER (WHERE outcome = 'FAILED')) FROM attempt"
  sql -c "SELECT format('[결과] 설정값 %s (마지막 반영 순번 %s)', setpoint, last_seq) FROM device_status"
  sql -c "SELECT '[결과] 반영 순서 ' || coalesce(string_agg(seq::text, ' ' ORDER BY id), '-') FROM attempt WHERE outcome = 'APPLIED'"
  case "$SCENARIO" in
    transient|exhaust|nonblocking)
      # 토픽 이름에서 실행 이름을 떼어 원래 토픽과 -retry를 구분한다
      sql -c "SELECT '[결과] e3: ' || string_agg(outcome || CASE WHEN topic = '$RUN' THEN '' ELSE '(' || replace(topic, '$RUN', '') || ')' END,
                ' → ' ORDER BY id) FROM attempt WHERE event_id = 'e3'"
      sql -c "SELECT format('[결과] e3 첫 시도부터 e4 반영까지 %s초', round(extract(epoch FROM
                (SELECT min(at) FROM attempt WHERE event_id = 'e4' AND outcome = 'APPLIED') -
                (SELECT min(at) FROM attempt WHERE event_id = 'e3'))::numeric, 1))" ;;
    poison)
      sql -c "SELECT '[결과] 읽을 수 없는 명령: ' || string_agg(outcome, ' → ' ORDER BY id) FROM attempt WHERE event_id IS NULL" ;;
    late)
      sql -c "SELECT format('[결과] 만료 뒤에 받은 명령 %s건, 그중 반영 %s건', count(*), count(*) FILTER (WHERE outcome = 'APPLIED'))
                FROM attempt WHERE at > expires_at" ;;
  esac
  echo "[결과] DLT $(dlt_count)건, 커밋된 오프셋 $(committed)"
}

sql < src/main/resources/failure-schema.sql 2>/dev/null
# 새 브로커는 첫 그룹 조회 때 오프셋 저장용 토픽을 만든다. 실험 로그에 그 재시도가 섞이지 않게 미리 만든다
if ! kafka kafka-topics.sh --list | grep -q __consumer_offsets; then
  kafka kafka-consumer-groups.sh --describe --group warmup > /dev/null 2>&1 || true
  sleep 5
fi
kafka kafka-topics.sh --create --topic "$RUN" --partitions 1 > /dev/null
# 모듈 1의 리스너는 같은 앱에 있다. 빈 토픽을 주어 쉬게 한다
kafka kafka-topics.sh --create --topic "$RUN-idle" --partitions 1 > /dev/null
# 블로킹 쪽 DLT는 직접 만든다(브로커의 토픽 자동 생성을 껐다). 논블로킹은 프레임워크가 -retry와 -dlt를 만든다
[ "$MODE" = blocking ] && kafka kafka-topics.sh --create --topic "$RUN-dlt" --partitions 1 > /dev/null

load
env TOPIC="$RUN-idle" GROUP="$RUN-idle" INSTANCE=A SPRING_PROFILES_ACTIVE="$MODE" \
    FAILURE_TOPIC="$RUN" FAILURE_GROUP="$RUN" FAIL_EVENT=e3 FAIL_TIMES="$FAIL_TIMES" \
    "$JAVA" -jar "$JAR" > "logs/$RUN-A.log" 2>&1 &
pids+=($!)
wait_for 120 "10건이 끝나지 않았다" settled 10 10

if [ "${REPLAY:-false}" = true ]; then
  # DLT의 레코드를 키와 함께 꺼내 원래 토픽에 다시 넣는다. 헤더(실패 사유)는 옮기지 않는다
  kafka kafka-console-consumer.sh --topic "$RUN-dlt" --from-beginning --max-messages 1 --timeout-ms 20000 \
        --property print.key=true --property 'key.separator=|' 2>/dev/null | produce "$RUN"
  wait_for 60 "다시 넣은 e3이 처리되지 않았다" replayed
  wait_for 30 "다시 넣은 e3이 커밋되지 않았다" eval '[ "$(committed)" = 11 ]'
fi
sleep 2
report
