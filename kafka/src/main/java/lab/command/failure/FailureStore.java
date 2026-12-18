// kafka/src/main/java/lab/command/failure/FailureStore.java
package lab.command.failure;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class FailureStore {

    enum Outcome { APPLIED, DUPLICATE, STALE }

    private final JdbcClient jdbc;

    FailureStore(JdbcClient jdbc) { this.jdbc = jdbc; }

    /**
     * 멱등 처리(모듈 1)에 순번 확인을 더한다. 이력 INSERT와 상태 변경이 한 트랜잭션이다.
     *
     * @param orderGuard true면 지금 순번보다 큰 명령만 반영한다. 거절한 명령도 이력에 남아, 다시 오면 DUPLICATE다
     */
    @Transactional
    public Outcome apply(ControlCommand c, boolean orderGuard) {
        int inserted = jdbc.sql("INSERT INTO command_done (event_id) VALUES (:id) ON CONFLICT DO NOTHING")
                .param("id", c.eventId()).update();
        if (inserted == 0) return Outcome.DUPLICATE;
        // 순번 비교와 변경을 UPDATE 한 문장에 둔다. 읽고 나서 비교하면 그 사이에 다른 명령이 끼어들 수 있다
        String sql = orderGuard
                ? "UPDATE device_status SET setpoint = :v, last_seq = :seq WHERE device_id = :id AND last_seq < :seq"
                : "UPDATE device_status SET setpoint = :v, last_seq = :seq WHERE device_id = :id";
        int rows = jdbc.sql(sql).param("v", c.value()).param("seq", c.seq()).param("id", c.deviceId()).update();
        if (rows == 1) return Outcome.APPLIED;
        boolean exists = jdbc.sql("SELECT count(*) FROM device_status WHERE device_id = :id")
                .param("id", c.deviceId()).query(Integer.class).single() > 0;
        if (exists) return Outcome.STALE;
        throw new IllegalArgumentException("없는 설비: " + c.deviceId());
    }

    /** 관찰용. 시도 한 번에 한 행을 처리와 따로 커밋한다. 처리가 실패해 롤백돼도 남는다. */
    void log(String topic, long offset, ControlCommand c, String outcome, String note) {
        jdbc.sql("""
                INSERT INTO attempt (topic, koffset, event_id, seq, expires_at, outcome, note)
                VALUES (:t, :o, :e, :s, to_timestamp(CAST(:x AS bigint) / 1000.0), :r, :n)""")
                .param("t", topic).param("o", offset)
                .param("e", c == null ? null : c.eventId()).param("s", c == null ? null : c.seq())
                .param("x", c == null ? null : c.expiresAt())
                .param("r", outcome).param("n", note).update();
    }
}
