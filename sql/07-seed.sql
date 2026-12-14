-- sql/07-seed.sql — 07 캡스톤 데이터. 고객 1만 명, 주문 20만 건(PAID 90%). random() 대신 i로 계산해 매번 같다.
-- psql로 단독 실행해도 되고, jpa/의 CapstoneTest가 시작할 때 이 파일을 그대로 실행한다(세미콜론으로 나눠 한 문장씩).
-- autovacuum_enabled = false: visibility map이 저절로 바뀌지 않게 한다. parallel_workers = 0: 이 테이블만 병렬 스캔을 끈다.
DROP SCHEMA IF EXISTS cap07 CASCADE;
CREATE SCHEMA cap07;
CREATE TABLE cap07.customer (
    id   bigint PRIMARY KEY,
    name text   NOT NULL
);
CREATE TABLE cap07.orders (
    id          bigint      PRIMARY KEY,
    customer_id bigint      NOT NULL REFERENCES cap07.customer (id),
    status      text        NOT NULL,
    created_at  timestamptz NOT NULL,
    amount      int         NOT NULL
) WITH (autovacuum_enabled = false, parallel_workers = 0);
INSERT INTO cap07.customer (id, name)
SELECT i, 'customer-' || i FROM generate_series(1, 10000) AS s(i);
INSERT INTO cap07.orders (id, customer_id, status, created_at, amount)
SELECT i,
       (i * 7919) % 10000 + 1,                                   -- 연속한 주문 20건의 고객이 모두 다르다
       CASE WHEN i % 10 = 0 THEN 'CANCELLED' ELSE 'PAID' END,    -- 취소 10%
       timestamptz '2026-01-01 00:00:00+09' + i * interval '30 seconds',
       (i * 31) % 100000
FROM generate_series(1::bigint, 200000) AS s(i);
VACUUM ANALYZE cap07.customer;
VACUUM ANALYZE cap07.orders;
