-- sql/06-lost-update.sql — lost update 재현과 해법 4가지. 세션 A = 이 psql, 세션 B = dblink 연결 'b'.
-- 시나리오: 잔액 100. A는 30을 빼고 B는 50을 더한다. 둘 다 반영되면 120이어야 한다.
-- 애플리케이션의 "읽고 → 계산하고 → 쓴다"를 \gset으로 흉내 낸다. 읽은 값을 psql 변수에 담아 다음 UPDATE에 넣는다.
\set VERBOSITY verbose
\pset footer off
SELECT pg_backend_pid() AS a_pid \gset
SELECT dblink_connect('b', 'dbname=lab user=lab') AS b_connect;
SELECT pid AS b_pid FROM dblink('b', 'SELECT pg_backend_pid()') AS t(pid int) \gset

\echo '=== L1. 재현: READ COMMITTED에서 읽고-계산하고-쓰기 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0);
BEGIN;
SELECT balance AS a_read FROM tx06.account WHERE id = 1 \gset
SELECT dblink_exec('b', 'BEGIN');
SELECT balance AS b_read FROM dblink('b', 'SELECT balance FROM tx06.account WHERE id = 1') AS t(balance int) \gset
SELECT dblink_exec('b', format('UPDATE tx06.account SET balance = %s WHERE id = 1', :b_read + 50));   -- B: 100 + 50
SELECT dblink_exec('b', 'COMMIT');
UPDATE tx06.account SET balance = :a_read - 30 WHERE id = 1;                                        -- A: 100 - 30, B의 커밋을 모른다
COMMIT;
SELECT :a_read AS a_read, :b_read AS b_read, balance AS final, 120 AS expected FROM tx06.account WHERE id = 1;

\echo '=== L2. 해결 1: 원자적 UPDATE (balance = balance + n). B는 A의 행 락을 기다렸다가 최신 값에 더한다 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0);
BEGIN;
UPDATE tx06.account SET balance = balance - 30 WHERE id = 1;
SELECT dblink_send_query('b', 'UPDATE tx06.account SET balance = balance + 50 WHERE id = 1') AS b_sent;
SELECT tx06.wait_until_blocked(:b_pid);
SELECT * FROM tx06.waits(:a_pid, :b_pid);
SELECT * FROM tx06.locks(:a_pid, :b_pid);
COMMIT;
SELECT * FROM dblink_get_result('b') AS t(b_result text);
SELECT * FROM dblink_get_result('b') AS t(b_result text);   -- 빈 결과를 한 번 더 받아야 연결을 다시 쓸 수 있다
SELECT balance AS final, 120 AS expected FROM tx06.account WHERE id = 1;

\echo '=== L3. 해결 2: 비관 락 (SELECT … FOR UPDATE). B의 읽기가 A의 커밋까지 막힌다 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0);
BEGIN;
SELECT balance AS a_read FROM tx06.account WHERE id = 1 FOR UPDATE \gset
SELECT dblink_exec('b', 'BEGIN');
SELECT dblink_send_query('b', 'SELECT balance FROM tx06.account WHERE id = 1 FOR UPDATE') AS b_sent;
SELECT tx06.wait_until_blocked(:b_pid);
SELECT * FROM tx06.waits(:a_pid, :b_pid);
SELECT * FROM tx06.locks(:a_pid, :b_pid);
UPDATE tx06.account SET balance = :a_read - 30 WHERE id = 1;
COMMIT;
SELECT * FROM dblink_get_result('b') AS t(balance int) \gset b_
SELECT * FROM dblink_get_result('b') AS t(balance int);
SELECT dblink_exec('b', format('UPDATE tx06.account SET balance = %s WHERE id = 1', :b_balance + 50));   -- B: 70 + 50
SELECT dblink_exec('b', 'COMMIT');
SELECT :a_read AS a_read, :b_balance AS b_read, balance AS final, 120 AS expected FROM tx06.account WHERE id = 1;

\echo '=== L4. 해결 3: 낙관 락 (WHERE version = 읽은 값). 늦은 쪽이 0행을 고치고 다시 시도한다 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0);
BEGIN;
SELECT balance AS a_read, version AS a_ver FROM tx06.account WHERE id = 1 \gset
SELECT * FROM dblink('b', 'SELECT balance, version FROM tx06.account WHERE id = 1') AS t(balance int, version int) \gset b_
SELECT dblink_exec('b', format('UPDATE tx06.account SET balance = %s, version = %s WHERE id = 1 AND version = %s',
                               :b_balance + 50, :b_version + 1, :b_version)) AS b_update;
UPDATE tx06.account SET balance = :a_read - 30, version = :a_ver + 1 WHERE id = 1 AND version = :a_ver;   -- UPDATE 0
COMMIT;
\echo '--- A 재시도: 다시 읽고 다시 계산한다'
BEGIN;
SELECT balance AS a_read, version AS a_ver FROM tx06.account WHERE id = 1 \gset
UPDATE tx06.account SET balance = :a_read - 30, version = :a_ver + 1 WHERE id = 1 AND version = :a_ver;   -- UPDATE 1
COMMIT;
SELECT balance AS final, version, 120 AS expected FROM tx06.account WHERE id = 1;

\echo '=== L5. 해결 4: REPEATABLE READ. 늦은 쪽이 40001로 실패하고 다시 시도한다 ==='
TRUNCATE tx06.account; INSERT INTO tx06.account VALUES (1, 100, 0);
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT balance AS a_read FROM tx06.account WHERE id = 1 \gset
SELECT dblink_exec('b', 'UPDATE tx06.account SET balance = balance + 50 WHERE id = 1') AS b_update;   -- B는 자동 커밋
UPDATE tx06.account SET balance = balance - 30 WHERE id = 1;   -- 원자적 UPDATE여도 실패한다
ROLLBACK;
\echo '--- A 재시도: 새 트랜잭션(새 스냅숏)에서'
BEGIN ISOLATION LEVEL REPEATABLE READ;
UPDATE tx06.account SET balance = balance - 30 WHERE id = 1;
COMMIT;
SELECT balance AS final, 120 AS expected FROM tx06.account WHERE id = 1;

SELECT dblink_disconnect('b') AS b_disconnect;
