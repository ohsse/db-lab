-- sql/02-seed.sql — 주문 100만 건. random() 대신 i로 계산해 매번 같은 데이터를 만든다.
-- autovacuum을 꺼서 visibility map이 저절로 채워지지 않게 한다(4단계 Heap Fetches 비교용).
DROP TABLE IF EXISTS orders;
CREATE TABLE orders (
    id          bigint      PRIMARY KEY,
    customer_id int         NOT NULL,
    status      text        NOT NULL,
    created_at  timestamptz NOT NULL,
    amount      int         NOT NULL
) WITH (autovacuum_enabled = false);

INSERT INTO orders (id, customer_id, status, created_at, amount)
SELECT i,
       (i * 7919) % 10000 + 1,                                   -- 고객 1만 명, 고객당 100건
       CASE WHEN i % 20 = 0 THEN 'CANCELLED' ELSE 'PAID' END,    -- 취소 5%
       timestamptz '2026-01-01 00:00:00+09' + i * interval '30 seconds',
       (i * 31) % 100000
FROM generate_series(1::bigint, 1000000) AS s(i);   -- bigint: i * 7919 가 int 범위를 넘는다

ANALYZE orders;   -- 통계만 만든다. ANALYZE는 visibility map을 채우지 않는다
SELECT count(*) AS rows, count(DISTINCT customer_id) AS customers FROM orders;
