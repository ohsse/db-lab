-- sql/02-fail.sql — 일부러 깨뜨리기: 인덱스 컬럼을 가공하면 인덱스가 있어도 못 탄다.
SET max_parallel_workers_per_gather = 0;
SET jit = off;
DROP INDEX IF EXISTS idx_orders_created_customer, idx_orders_customer_created,
    idx_orders_customer_created_cov, idx_orders_created_id;   -- 앞 스크립트가 남긴 실험 인덱스를 모두 지운다
CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at);

\echo '=== F. customer_id를 text로 바꿔 비교 (컬럼 가공) ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id::text = '42' AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;

\echo '=== F2. 고침: 리터럴 쪽을 컬럼 형에 맞춘다 ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = '42'::int AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;
DROP INDEX idx_orders_customer_created;
