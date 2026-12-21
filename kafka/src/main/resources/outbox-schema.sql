-- kafka/src/main/resources/outbox-schema.sql
-- 모듈 4용. 보내는 쪽의 테이블이다. scripts/outbox.sh와 테스트가 실행한다
DROP TABLE IF EXISTS device_target, control_request, outbox;

-- 보내는 쪽이 믿는 설비의 목표값. seq는 설비별 순번이고 명령마다 1씩 오른다
CREATE TABLE device_target (
    device_id text   PRIMARY KEY,
    target    int    NOT NULL,
    seq       bigint NOT NULL
);
INSERT INTO device_target VALUES ('pump-1', 0, 0);

-- 사용자가 낸 제어 요청. 여기 있으면 "접수했다"고 답한 것이다
CREATE TABLE control_request (
    event_id   text PRIMARY KEY,
    seq        bigint NOT NULL,
    value      int    NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

-- 보낼 메시지. 요청과 같은 트랜잭션으로 넣는다. published_at이 비어 있으면 아직 보내지 않은 것이다
CREATE TABLE outbox (
    id           bigserial PRIMARY KEY,
    event_id     text NOT NULL UNIQUE,
    device_id    text NOT NULL,        -- 메시지 키
    payload      text NOT NULL,
    published_at timestamptz,
    koffset      bigint                -- 관찰용. 마지막으로 보낸 자리
);
-- 보내지 않은 행만 담는 부분 인덱스. 보낸 행이 쌓여도 폴링 비용이 늘지 않는다
CREATE INDEX outbox_pending ON outbox (id) WHERE published_at IS NULL;
