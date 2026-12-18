// kafka/src/main/java/lab/command/failure/NonBlockingRetry.java
package lab.command.failure;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

/**
 * 논블로킹 재시도. 실패한 레코드를 재시도 토픽으로 넘기고 원래 파티션은 다음 레코드로 넘어간다.
 * 재시도 토픽(-retry)과 DLT(-dlt)는 프레임워크가 만든다.
 */
@Component
@Profile("nonblocking")
class NonBlockingRetry {

    private final CommandHandler handler;

    NonBlockingRetry(CommandHandler handler) { this.handler = handler; }

    // attempts는 첫 시도를 포함한 횟수다. 블로킹 쪽 재시도 3회와 맞추려고 4로 둔다
    @RetryableTopic(attempts = "${ATTEMPTS:4}", backoff = @Backoff(delayExpression = "${BACKOFF_MS:1000}"))
    @KafkaListener(topics = "${FAILURE_TOPIC}", groupId = "${FAILURE_GROUP}")
    void on(ConsumerRecord<String, String> record) throws Exception {
        handler.handle(record);
    }
}
