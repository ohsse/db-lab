-- sql/02-paging.sql — 깊은 OFFSET과 keyset(커서) 페이징. 같은 20건을 가져오는 데 읽는 양이 다르다.
SET max_parallel_workers_per_gather = 0;
SET jit = off;
VACUUM orders;   -- 단독으로 돌려도 Index Only Scan이 힙을 읽지 않게 한다(02-covering.sql 참고)
DROP INDEX IF EXISTS idx_orders_created_customer, idx_orders_customer_created,
    idx_orders_customer_created_cov, idx_orders_created_id;   -- 앞 스크립트가 남긴 실험 인덱스를 모두 지운다
CREATE INDEX idx_orders_created_id ON orders (created_at, id);

\echo '=== E1. OFFSET 500000 LIMIT 20 ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at FROM orders
ORDER BY created_at DESC, id DESC
OFFSET 500000 LIMIT 20;

\echo '=== E2. keyset: 직전 페이지 마지막 행 (created_at, id) 다음부터 20건 ==='
-- 실제 API에서는 직전 응답의 마지막 행 값을 커서로 받는다. 여기서는 E1 바로 앞 행을 직접 구한다.
SELECT created_at AS last_created_at, id AS last_id FROM orders
ORDER BY created_at DESC, id DESC OFFSET 499999 LIMIT 1 \gset
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF)
SELECT id, created_at FROM orders
WHERE (created_at, id) < (:'last_created_at', :last_id)
ORDER BY created_at DESC, id DESC
LIMIT 20;

\echo '=== E3. 두 방식의 결과가 같은가 (차집합 행 수, 0이어야 한다) ==='
SELECT count(*) AS diff_rows FROM (
  (SELECT id FROM orders ORDER BY created_at DESC, id DESC OFFSET 500000 LIMIT 20)
  EXCEPT
  (SELECT id FROM orders WHERE (created_at, id) < (:'last_created_at', :last_id)
   ORDER BY created_at DESC, id DESC LIMIT 20)
) d;
