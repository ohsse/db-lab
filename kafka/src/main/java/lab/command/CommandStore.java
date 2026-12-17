// kafka/src/main/java/lab/command/CommandStore.java
package lab.command;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class CommandStore {

    private final JdbcClient jdbc;

    CommandStore(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** 방어 없음. 받은 만큼 반영한다. */
    @Transactional
    public void apply(DeviceCommand c) {
        change(c);
    }

    /**
     * 멱등 처리. 이력 INSERT와 상태 변경이 한 트랜잭션이다. 둘은 함께 남거나 함께 사라진다.
     *
     * @return 이번에 반영했으면 true, 이미 반영된 명령이면 false
     */
    @Transactional
    public boolean applyOnce(DeviceCommand c) {
        // 먼저 조회하고 없으면 넣는 방식은 두 컨슈머가 동시에 "없다"를 볼 수 있다. 판정을 PRIMARY KEY에 맡긴다
        int inserted = jdbc.sql("INSERT INTO processed_event (event_id) VALUES (:id) ON CONFLICT DO NOTHING")
                .param("id", c.eventId()).update();
        if (inserted == 0) return false;
        change(c);
        return true;
    }

    private void change(DeviceCommand c) {
        String sql = switch (c.type()) {
            case SET -> "UPDATE device_state SET setpoint = :v WHERE device_id = :id";
            case ADJUST -> "UPDATE device_state SET setpoint = setpoint + :v WHERE device_id = :id";
        };
        int rows = jdbc.sql(sql).param("v", c.value()).param("id", c.deviceId()).update();
        if (rows == 0) throw new IllegalArgumentException("없는 설비: " + c.deviceId());
    }

    /** 관찰용. 처리와 따로 커밋한다. */
    long received(String instance, int partition, long offset, String eventId) {
        return jdbc.sql("""
                INSERT INTO delivery (instance, kpartition, koffset, event_id)
                VALUES (:i, :p, :o, :e) RETURNING id""")
                .param("i", instance).param("p", partition).param("o", offset).param("e", eventId)
                .query(Long.class).single();
    }

    void finished(long deliveryId, boolean applied) {
        jdbc.sql("UPDATE delivery SET outcome = :r WHERE id = :id")
                .param("r", applied ? "APPLIED" : "SKIPPED").param("id", deliveryId).update();
    }
}
