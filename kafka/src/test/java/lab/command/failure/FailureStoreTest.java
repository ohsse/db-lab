// kafka/src/test/java/lab/command/failure/FailureStoreTest.java
package lab.command.failure;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import lab.command.failure.FailureStore.Outcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** 순번 확인만 본다. 리스너는 띄우지 않는다. compose의 pg가 떠 있어야 한다. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class FailureStoreTest {

    @Autowired FailureStore store;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;

    @BeforeEach
    void reset() {
        new ResourceDatabasePopulator(new ClassPathResource("failure-schema.sql")).execute(dataSource);
    }

    @Test
    void 순번_확인이_없으면_늦게_온_명령이_값을_되돌린다() {
        store.apply(set("e2", 2), false);
        assertThat(store.apply(set("e1", 1), false)).isEqualTo(Outcome.APPLIED);
        assertThat(setpoint()).isEqualTo(10);
    }

    @Test
    void 순번_확인은_늦게_온_명령을_거절한다() {
        store.apply(set("e2", 2), true);
        assertThat(store.apply(set("e1", 1), true)).isEqualTo(Outcome.STALE);
        assertThat(setpoint()).isEqualTo(20);
    }

    @Test
    void 거절한_명령은_다시_와도_중복이다() {
        store.apply(set("e2", 2), true);
        store.apply(set("e1", 1), true);
        assertThat(store.apply(set("e1", 1), true)).isEqualTo(Outcome.DUPLICATE);
    }

    @Test
    void 순번이_건너뛰어도_큰_순번이면_반영한다() {
        store.apply(set("e1", 1), true);
        assertThat(store.apply(set("e3", 3), true)).isEqualTo(Outcome.APPLIED);
        assertThat(setpoint()).isEqualTo(30);
    }

    /** 순번 n의 명령. 값은 n × 10이다. */
    private static ControlCommand set(String eventId, long seq) {
        return new ControlCommand(eventId, "pump-1", seq, (int) seq * 10, Long.MAX_VALUE);
    }

    private int setpoint() {
        return jdbc.sql("SELECT setpoint FROM device_status WHERE device_id = 'pump-1'").query(Integer.class).single();
    }
}
