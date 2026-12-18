-- kafka/src/main/resources/failure-schema.sql
-- 모듈 2용. 모듈 1의 schema.sql과 테이블 이름이 겹치지 않는다. scripts/failure.sh와 테스트가 실행한다
DROP TABLE IF EXISTS device_status, command_done, attempt;

-- 설비의 현재 설정값과 마지막으로 반영한 순번
CREATE TABLE device_status (
    device_id text   PRIMARY KEY,
    setpoint  int    NOT NULL,
    last_seq  bigint NOT NULL
);
INSERT INTO device_status VALUES ('pump-1', 0, 0);

-- 처리 이력. 반영한 명령과 순번이 낡아 거절한 명령이 남는다
CREATE TABLE command_done (
    event_id text PRIMARY KEY,
    done_at  timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- 관찰용. 시도 한 번에 한 행. 처리와 다른 트랜잭션이라 실패한 시도도 남는다
CREATE TABLE attempt (
    id       bigserial PRIMARY KEY,
    topic    text   NOT NULL,
    koffset  bigint NOT NULL,
    event_id text,             -- 읽을 수 없는 명령이면 NULL
    seq      bigint,
    expires_at timestamptz,    -- 명령의 유효 시각. at이 이보다 늦으면 만료된 명령을 받은 것이다
    outcome  text   NOT NULL,  -- APPLIED · DUPLICATE · STALE · EXPIRED · FAILED
    note     text,
    at       timestamptz NOT NULL DEFAULT clock_timestamp()
);
