// kafka/src/main/java/lab/command/lag/LagListener.java
package lab.command.lag;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 모듈 3. 명령 한 건을 DELAY_MS 동안 처리하고, 어느 컨슈머가 어느 파티션의 몇 번을 처리했는지 남긴다.
 * concurrency가 N이면 컨테이너가 컨슈머(스레드) N개를 같은 그룹으로 띄운다.
 */
@Component
@Profile("lag")
class LagListener {

    private final JdbcClient jdbc;
    private final long delayMs;

    LagListener(JdbcClient jdbc, @Value("${DELAY_MS:50}") long delayMs) {
        this.jdbc = jdbc;
        this.delayMs = delayMs;
    }

    @KafkaListener(topics = "${LAG_TOPIC}", groupId = "${LAG_GROUP}", concurrency = "${LAG_CONCURRENCY:1}")
    void on(ConsumerRecord<String, String> r) throws InterruptedException {
        Thread.sleep(delayMs); // 느린 설비 호출. 파티션 하나는 한 스레드가 차례로 처리하므로 이 시간이 쌓인다
        // 스레드 이름 끝의 "-<번호>-C-1"이 몇 번째 컨슈머인지 알려 준다
        jdbc.sql("INSERT INTO lag_record (consumer, kpartition, koffset, device) VALUES (:c, :p, :o, :d)")
                .param("c", Thread.currentThread().getName()).param("p", r.partition())
                .param("o", r.offset()).param("d", r.key()).update();
    }
}
