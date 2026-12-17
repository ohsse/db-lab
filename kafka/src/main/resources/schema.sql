-- kafka/src/main/resources/schema.sql
-- 실험마다 새로 시작하려고 지우고 다시 만든다. 앱은 이 파일을 실행하지 않는다(scripts/run.sh와 테스트가 실행한다)
DROP TABLE IF EXISTS device_state, processed_event, delivery;

-- 설비의 현재 설정값. 실습에서는 이 값이 "설비에 실제로 일어난 일"이다
CREATE TABLE device_state (
    device_id text PRIMARY KEY,
    setpoint  int  NOT NULL
);
INSERT INTO device_state VALUES ('pump-1', 0);

-- 처리 이력. 같은 명령을 두 번 반영하지 않게 하는 것은 이 PRIMARY KEY다
CREATE TABLE processed_event (
    event_id     text PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- 관찰용. 컨슈머가 레코드를 받을 때마다 한 행을 쓴다. 명령 처리와 다른 트랜잭션이라, 처리가 중복되면 행도 그만큼 남는다
CREATE TABLE delivery (
    id          bigserial PRIMARY KEY,
    instance    text   NOT NULL,
    kpartition  int    NOT NULL,
    koffset     bigint NOT NULL,
    event_id    text   NOT NULL,
    outcome     text,              -- APPLIED · SKIPPED. NULL이면 처리를 끝내지 못했다
    received_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
