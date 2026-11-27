-- sql/02-covering.sql — 커버링 인덱스(INCLUDE)와 visibility map. 같은 인덱스인데 VACUUM 전후로 Heap Fetches가 달라진다.
SET max_parallel_workers_per_gather = 0;
SET jit = off;
DROP INDEX IF EXISTS idx_orders_created_customer, idx_orders_customer_created,
    idx_orders_customer_created_cov, idx_orders_created_id;   -- 앞 스크립트가 남긴 실험 인덱스를 모두 지운다
CREATE INDEX idx_orders_customer_created_cov ON orders (customer_id, created_at) INCLUDE (amount);

\echo '=== D1. 커버링 인덱스, VACUUM 전 (visibility map 비어 있음) ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;

VACUUM orders;   -- 모든 페이지를 all-visible로 표시한다

\echo '=== D2. 같은 쿼리, VACUUM 후 ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;
