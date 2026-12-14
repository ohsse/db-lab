-- sql/06-fail.sql — 일부러 깨뜨리기: 비관 락은 "모든 쓰는 쪽"이 FOR UPDATE로 읽을 때만 막아 준다.
-- L3에서 B의 FOR UPDATE만 뺀다. B의 평범한 SELECT는 A의 행 락에 막히지 않고 옛 값(100)을 읽는다.
\set VERBOSITY verbose
\pset footer off
SELECT dblink_connect('b', 'dbname=lab user=lab') AS b_connect;

\echo '=== F1. A만 FOR UPDATE, B는 평범한 SELECT ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0);
BEGIN;
SELECT balance AS a_read FROM tx06.account WHERE id = 1 FOR UPDATE \gset
SELECT dblink_exec('b', 'BEGIN');
SELECT balance AS b_read FROM dblink('b', 'SELECT balance FROM tx06.account WHERE id = 1') AS t(balance int) \gset
UPDATE tx06.account SET balance = :a_read - 30 WHERE id = 1;
COMMIT;
SELECT dblink_exec('b', format('UPDATE tx06.account SET balance = %s WHERE id = 1', :b_read + 50));   -- B: 100 + 50
SELECT dblink_exec('b', 'COMMIT');
SELECT :a_read AS a_read, :b_read AS b_read, balance AS final, 120 AS expected FROM tx06.account WHERE id = 1;

SELECT dblink_disconnect('b') AS b_disconnect;
