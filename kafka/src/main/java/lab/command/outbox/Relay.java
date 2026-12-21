// kafka/src/main/java/lab/command/outbox/Relay.java
package lab.command.outbox;

import java.util.List;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * outbox의 보내지 않은 행을 id 순서로 읽어 Kafka에 보내고, 도착을 확인한 뒤 표시한다.
 * 한 프로세스만 띄운다. 둘이 돌면 같은 행을 함께 보내거나 순서가 섞인다.
 */
@Component
@Profile("relay")
@EnableScheduling
class Relay {

    private static final Logger log = LoggerFactory.getLogger(Relay.class);

    private record Row(long id, String eventId, String deviceId, String payload) {}

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;
    private final int crashAfter;
    private int sent;

    Relay(JdbcClient jdbc, KafkaTemplate<String, String> kafka, @Value("${OUTBOX_TOPIC}") String topic,
          @Value("${RELAY_CRASH_AFTER:0}") int crashAfter) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.topic = topic;
        this.crashAfter = crashAfter;
    }

    @Scheduled(fixedDelay = 200)
    void publishPending() throws InterruptedException {
        List<Row> rows = jdbc.sql("""
                SELECT id, event_id, device_id, payload FROM outbox
                WHERE published_at IS NULL ORDER BY id LIMIT 100""").query(Row.class).list();
        for (Row row : rows) {
            long offset;
            try {
                // 한 건씩 도착을 확인한다. 한꺼번에 보내면 앞이 실패하고 뒤가 성공했을 때 순서가 뒤집힌다
                offset = kafka.send(topic, row.deviceId(), row.payload()).get().getRecordMetadata().offset();
            } catch (ExecutionException | KafkaException e) {
                log.warn("발행 실패 {}. 표시하지 않고 다음 차례에 다시 보낸다", row.eventId());
                return; // 뒤의 행을 먼저 보내지 않는다
            }
            log.info("발행 성공 {} offset={}", row.eventId(), offset);
            if (++sent == crashAfter) {
                log.warn("강제 종료: {} 도착을 확인하고 표시하기 전", row.eventId());
                Runtime.getRuntime().halt(137); // 이 행은 다음 Relay가 한 번 더 보낸다
            }
            jdbc.sql("UPDATE outbox SET published_at = clock_timestamp(), koffset = :o WHERE id = :id")
                    .param("o", offset).param("id", row.id()).update();
        }
    }
}
