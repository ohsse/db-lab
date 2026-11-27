-- sql/02-covering.sql — 커버링 인덱스(INCLUDE)와 visibility map. 문제 상황의 쿼리(id 포함)를 그대로 쓴다.
SET max_parallel_workers_per_gather = 0;
SET jit = off;
DROP INDEX IF EXISTS idx_orders_created_customer, idx_orders_customer_created,
    idx_orders_customer_created_cov, idx_orders_created_id;   -- 앞 스크립트가 남긴 실험 인덱스를 모두 지운다

-- 함정: PostgreSQL 보조 인덱스에는 PK가 들어 있지 않다. SELECT의 id가 인덱스에 없으면 Index Only Scan이 될 수 없다.
CREATE INDEX idx_orders_customer_created_cov ON orders (customer_id, created_at) INCLUDE (amount);

\echo '=== D0. INCLUDE (amount)만, id는 인덱스에 없음 ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;

DROP INDEX idx_orders_customer_created_cov;
CREATE INDEX idx_orders_customer_created_cov ON orders (customer_id, created_at) INCLUDE (amount, id);

\echo '=== D1. INCLUDE (amount, id), VACUUM 전 (visibility map 비어 있음) ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;

VACUUM orders;   -- 모든 페이지를 all-visible로 표시한다

\echo '=== D2. 같은 인덱스·같은 쿼리, VACUUM 후 ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;
