-- kafka/src/main/resources/lag-schema.sql
-- 모듈 3용. scripts/lag.sh가 실행마다 지우고 다시 만든다
DROP TABLE IF EXISTS lag_record;

-- 처리한 레코드 한 건에 한 행. 누가(consumer) 어느 파티션의 몇 번(koffset)을 언제(at) 끝냈나
CREATE TABLE lag_record (
    id         bigserial PRIMARY KEY,
    consumer   text   NOT NULL,
    kpartition int    NOT NULL,
    koffset    bigint NOT NULL,
    device     text   NOT NULL,
    at         timestamptz NOT NULL DEFAULT clock_timestamp()
);
