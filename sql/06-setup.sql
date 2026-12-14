-- sql/06-setup.sql — 모듈 3 실습 준비. 세션 A는 이 psql, 세션 B는 dblink로 연 두 번째 연결이다.
-- 두 세션의 순서를 sleep이 아니라 "B가 막힐 때까지 기다린다"로 맞춰서, 실행할 때마다 같은 출력이 나오게 한다.
CREATE EXTENSION IF NOT EXISTS dblink;
DROP SCHEMA IF EXISTS tx06 CASCADE;
CREATE SCHEMA tx06;

-- 계좌: lost update·데드락용. version은 낙관 락용이다.
CREATE TABLE tx06.account (
    id      int PRIMARY KEY,
    balance int NOT NULL,
    version int NOT NULL DEFAULT 0
);

-- 당직: write skew용. 규칙은 "당직자가 적어도 한 명"이다.
CREATE TABLE tx06.oncall (
    doctor  text    PRIMARY KEY,
    on_call boolean NOT NULL
);

-- B(pid p)가 다른 세션 때문에 막힐 때까지 기다린다. 최대 5초.
CREATE FUNCTION tx06.wait_until_blocked(p int) RETURNS text LANGUAGE plpgsql AS $$
BEGIN
    FOR i IN 1..100 LOOP
        IF cardinality(pg_blocking_pids(p)) > 0 THEN
            RETURN 'B가 막혔다';
        END IF;
        PERFORM pg_sleep(0.05);
    END LOOP;
    RETURN 'B가 막히지 않았다(5초)';
END $$;

-- 두 세션의 락을 pid 대신 A·B 이름으로 보여 준다(pid·xid는 실행마다 바뀐다).
-- 행 락은 pg_locks에 행마다 남지 않는다. 기다리는 쪽이 상대의 transactionid에 ShareLock을 요청하는 모습으로 보인다.
CREATE FUNCTION tx06.locks(a int, b int)
RETURNS TABLE (who text, locktype text, target text, mode text, granted boolean)
LANGUAGE sql AS $$
    SELECT pg_stat_clear_snapshot();   -- 트랜잭션 안에서 pg_stat_activity가 처음 본 값에 고정되지 않게 한다
    SELECT CASE l.pid WHEN a THEN 'A' ELSE 'B' END,
           l.locktype,
           CASE WHEN l.locktype = 'transactionid' THEN
                CASE l.transactionid
                    WHEN (SELECT backend_xid FROM pg_stat_activity WHERE pid = a) THEN 'A의 xid'
                    WHEN (SELECT backend_xid FROM pg_stat_activity WHERE pid = b) THEN 'B의 xid'
                END
                ELSE c.relname || coalesce(' (page ' || l.page || ', tuple ' || l.tuple || ')', '')
           END,
           l.mode,
           l.granted
    FROM pg_locks l
    LEFT JOIN pg_class c ON c.oid = l.relation
    WHERE l.pid IN (a, b)
      AND (l.locktype = 'transactionid' OR c.relnamespace = 'tx06'::regnamespace)
    ORDER BY 1, 2, 3, 4
$$;

-- 누가 무엇을 기다리고 누구에게 막혔나.
CREATE FUNCTION tx06.waits(a int, b int)
RETURNS TABLE (who text, wait_event_type text, wait_event text, blocked_by text)
LANGUAGE sql AS $$
    SELECT pg_stat_clear_snapshot();
    SELECT CASE s.pid WHEN a THEN 'A' ELSE 'B' END,
           s.wait_event_type,
           s.wait_event,
           (SELECT string_agg(CASE x WHEN a THEN 'A' WHEN b THEN 'B' ELSE 'other' END, ',')
              FROM unnest(pg_blocking_pids(s.pid)) AS x)
    FROM pg_stat_activity s
    WHERE s.pid = b
$$;
