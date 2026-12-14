-- sql/06-write-skew.sql — write skew: 서로 다른 행을 고쳐서 행 락으로는 막히지 않는 이상현상.
-- 규칙: 당직자가 적어도 한 명. alice·bob이 동시에 "한 명 더 있으니 나는 빠진다"를 실행한다.
\set VERBOSITY verbose
\pset footer off
SELECT dblink_connect('b', 'dbname=lab user=lab') AS b_connect;

\echo '=== W1. 재현: REPEATABLE READ — 둘 다 커밋되고 당직자가 0명이 된다 ==='
TRUNCATE tx06.oncall; INSERT INTO tx06.oncall VALUES ('alice', true), ('bob', true);
BEGIN ISOLATION LEVEL REPEATABLE READ;
SELECT count(*) AS a_sees FROM tx06.oncall WHERE on_call;
SELECT dblink_exec('b', 'BEGIN ISOLATION LEVEL REPEATABLE READ');
SELECT * FROM dblink('b', 'SELECT count(*) FROM tx06.oncall WHERE on_call') AS t(b_sees bigint);
SELECT dblink_exec('b', 'UPDATE tx06.oncall SET on_call = false WHERE doctor = ''bob''');
SELECT dblink_exec('b', 'COMMIT');
UPDATE tx06.oncall SET on_call = false WHERE doctor = 'alice';   -- 다른 행이라 막히지도, 40001도 나지 않는다
COMMIT;
SELECT count(*) AS on_call_now, 1 AS required_min FROM tx06.oncall WHERE on_call;

\echo '=== W2. 해결: SERIALIZABLE — 늦은 쪽이 40001로 실패한다 ==='
TRUNCATE tx06.oncall; INSERT INTO tx06.oncall VALUES ('alice', true), ('bob', true);
BEGIN ISOLATION LEVEL SERIALIZABLE;
SELECT count(*) AS a_sees FROM tx06.oncall WHERE on_call;
SELECT dblink_exec('b', 'BEGIN ISOLATION LEVEL SERIALIZABLE');
SELECT * FROM dblink('b', 'SELECT count(*) FROM tx06.oncall WHERE on_call') AS t(b_sees bigint);
SELECT dblink_exec('b', 'UPDATE tx06.oncall SET on_call = false WHERE doctor = ''bob''');
SELECT dblink_exec('b', 'COMMIT');
UPDATE tx06.oncall SET on_call = false WHERE doctor = 'alice';
COMMIT;   -- 앞 줄에서 실패했으면 ROLLBACK으로 끝난다
SELECT count(*) AS on_call_now, 1 AS required_min FROM tx06.oncall WHERE on_call;
\echo '--- A 재시도: 새 트랜잭션에서 다시 읽으면 당직자가 1명이라 빠지지 않는다'
BEGIN ISOLATION LEVEL SERIALIZABLE;
SELECT count(*) AS a_sees FROM tx06.oncall WHERE on_call;
COMMIT;

SELECT dblink_disconnect('b') AS b_disconnect;
