-- sql/02-compare.sql — 같은 쿼리에 인덱스 3안(없음 / 순서 틀림 / 순서 맞음)을 차례로 걸고 실행계획을 비교한다.
-- 비교 지표는 결정적인 값(스캔 노드, Rows Removed, Buffers)이다. Execution Time은 보조로만 본다.
SET max_parallel_workers_per_gather = 0;   -- 병렬 워커 수에 따라 계획 모양이 바뀌지 않게 한다
SET jit = off;
DROP INDEX IF EXISTS idx_orders_created_customer, idx_orders_customer_created,
    idx_orders_customer_created_cov, idx_orders_created_id;   -- 앞 스크립트가 남긴 실험 인덱스를 모두 지운다

\echo '=== A. 보조 인덱스 없음 ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;

\echo '=== B. (created_at, customer_id) — 범위 컬럼이 앞 ==='
CREATE INDEX idx_orders_created_customer ON orders (created_at, customer_id);
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;
DROP INDEX idx_orders_created_customer;

\echo '=== C. (customer_id, created_at) — 등치 컬럼이 앞 ==='
CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at);
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at, amount FROM orders
WHERE customer_id = 42 AND created_at >= '2026-06-01'
ORDER BY created_at DESC LIMIT 20;
DROP INDEX idx_orders_customer_created;
