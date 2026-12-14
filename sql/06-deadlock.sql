-- sql/06-deadlock.sql — 데드락 재현과 해소. A는 1→2로, B는 2→1로 10을 옮긴다(락 순서가 반대).
-- 누가 희생되는지를 고정하려고 deadlock_timeout을 A는 100ms, B는 10s로 둔다. 먼저 검사하는 A가 데드락을 발견하고 자기를 취소한다.
-- (deadlock_timeout은 슈퍼유저만 바꿀 수 있다. 실습 계정 lab은 이미지가 만든 슈퍼유저다.)
\set VERBOSITY verbose
\pset footer off
SELECT pg_backend_pid() AS a_pid \gset
SELECT dblink_connect('b', 'dbname=lab user=lab') AS b_connect;
SELECT pid AS b_pid FROM dblink('b', 'SELECT pg_backend_pid()') AS t(pid int) \gset
SET deadlock_timeout = '100ms';
SELECT dblink_exec('b', 'SET deadlock_timeout = ''10s''') AS b_set;

\echo '=== D1. 재현: 반대 순서로 두 행을 잠근다 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0), (2, 100, 0);
BEGIN;
UPDATE tx06.account SET balance = balance - 10 WHERE id = 1;                      -- A: 1번 잠금
SELECT dblink_exec('b', 'BEGIN');
SELECT dblink_exec('b', 'UPDATE tx06.account SET balance = balance - 10 WHERE id = 2');   -- B: 2번 잠금
SELECT dblink_send_query('b', 'UPDATE tx06.account SET balance = balance + 10 WHERE id = 1') AS b_sent;   -- B: 1번 대기
SELECT tx06.wait_until_blocked(:b_pid);
SELECT * FROM tx06.waits(:a_pid, :b_pid);
SELECT * FROM tx06.locks(:a_pid, :b_pid);
UPDATE tx06.account SET balance = balance + 10 WHERE id = 2;                      -- A: 2번 대기 → 순환 → 40P01
ROLLBACK;
SELECT * FROM dblink_get_result('b') AS t(b_result text);
SELECT * FROM dblink_get_result('b') AS t(b_result text);
SELECT dblink_exec('b', 'COMMIT');
SELECT id, balance FROM tx06.account ORDER BY id;   -- B의 이체만 남는다

\echo '=== D2. 해소: 두 세션 모두 id가 작은 행부터 잠근다 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0), (2, 100, 0);
BEGIN;
UPDATE tx06.account SET balance = balance - 10 WHERE id = 1;                      -- A: 1번 잠금
SELECT dblink_exec('b', 'BEGIN');
SELECT dblink_send_query('b', 'UPDATE tx06.account SET balance = balance + 10 WHERE id = 1') AS b_sent;   -- B도 1번부터: 대기
SELECT tx06.wait_until_blocked(:b_pid);
SELECT * FROM tx06.waits(:a_pid, :b_pid);
UPDATE tx06.account SET balance = balance + 10 WHERE id = 2;                      -- A: 2번은 아무도 쥐지 않았다
COMMIT;
SELECT * FROM dblink_get_result('b') AS t(b_result text);
SELECT * FROM dblink_get_result('b') AS t(b_result text);
SELECT dblink_exec('b', 'UPDATE tx06.account SET balance = balance - 10 WHERE id = 2');
SELECT dblink_exec('b', 'COMMIT');
SELECT id, balance FROM tx06.account ORDER BY id;   -- 두 이체 모두 반영

SELECT dblink_disconnect('b') AS b_disconnect;
