// kafka/src/main/java/lab/command/PollLog.java
package lab.command;

import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerInterceptor;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** poll 한 번에 몇 건을 받았고, 어떤 오프셋을 커밋했는지 남긴다. 스프링 빈이 아니라 Kafka 클라이언트가 만든다. */
public class PollLog implements ConsumerInterceptor<String, String> {

    private static final Logger log = LoggerFactory.getLogger(PollLog.class);

    @Override
    public ConsumerRecords<String, String> onConsume(ConsumerRecords<String, String> records) {
        log.info("poll이 {}건을 돌려줬다", records.count());
        return records;
    }

    @Override
    public void onCommit(Map<TopicPartition, OffsetAndMetadata> offsets) {
        offsets.forEach((tp, o) -> log.info("커밋 {} → {}", tp, o.offset()));
    }

    @Override public void close() {}
    @Override public void configure(Map<String, ?> configs) {}
}
