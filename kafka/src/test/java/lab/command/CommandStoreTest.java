// kafka/src/test/java/lab/command/CommandStoreTest.java
package lab.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import javax.sql.DataSource;

/** 멱등 처리만 본다. Kafka는 쓰지 않으므로 리스너를 띄우지 않는다. compose의 pg가 떠 있어야 한다. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class CommandStoreTest {

    @Autowired CommandStore store;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;

    @BeforeEach
    void reset() {
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(dataSource);
    }

    @Test
    void 방어가_없으면_두_번_받은_ADJUST가_두_번_반영된다() {
        store.apply(adjust("e1", "pump-1"));
        store.apply(adjust("e1", "pump-1"));
        assertThat(setpoint()).isEqualTo(2);
    }

    @Test
    void 멱등_처리는_두_번째를_건너뛴다() {
        assertThat(store.applyOnce(adjust("e1", "pump-1"))).isTrue();
        assertThat(store.applyOnce(adjust("e1", "pump-1"))).isFalse();
        assertThat(setpoint()).isEqualTo(1);
    }

    @Test
    void 동시에_받아도_한_번만_반영된다() throws Exception {
        int threads = 4; // 커넥션 풀 크기와 같다
        CyclicBarrier start = new CyclicBarrier(threads);
        Callable<Boolean> task = () -> {
            start.await();
            return store.applyOnce(adjust("e1", "pump-1"));
        };
        long applied = 0;
        try (var pool = Executors.newFixedThreadPool(threads)) {
            for (Future<Boolean> f : pool.invokeAll(List.of(task, task, task, task))) {
                if (f.get()) applied++;
            }
        }
        assertThat(applied).isEqualTo(1);
        assertThat(setpoint()).isEqualTo(1);
    }

    @Test
    void 반영에_실패하면_이력도_남지_않아_다시_시도할_수_있다() {
        assertThatThrownBy(() -> store.applyOnce(adjust("e1", "pump-2"))).hasMessageContaining("없는 설비");
        assertThat(history()).isZero();

        jdbc.sql("INSERT INTO device_state VALUES ('pump-2', 0)").update();
        assertThat(store.applyOnce(adjust("e1", "pump-2"))).isTrue();
        assertThat(history()).isEqualTo(1);
    }

    private static DeviceCommand adjust(String eventId, String deviceId) {
        return new DeviceCommand(eventId, deviceId, 1, DeviceCommand.Type.ADJUST, 1);
    }

    private int setpoint() {
        return jdbc.sql("SELECT setpoint FROM device_state WHERE device_id = 'pump-1'").query(Integer.class).single();
    }

    private int history() {
        return jdbc.sql("SELECT count(*) FROM processed_event").query(Integer.class).single();
    }
}
