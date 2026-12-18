// kafka/src/main/java/lab/command/failure/BlockingRetry.java
package lab.command.failure;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/** 블로킹 재시도. 실패한 레코드를 그 자리에서 다시 시도하는 동안 뒤의 레코드는 기다린다. 다 쓰면 DLT로 보낸다. */
@Configuration
@Profile("blocking")
class BlockingRetry {

    private final CommandHandler handler;

    BlockingRetry(CommandHandler handler) { this.handler = handler; }

    // static이어야 한다. 이 클래스의 리스너가 이 팩토리를 쓰므로, 인스턴스 메서드면 서로를 기다린다
    @Bean
    static ConcurrentKafkaListenerContainerFactory<Object, Object> blockingFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer, ConsumerFactory<Object, Object> consumerFactory,
            KafkaOperations<?, ?> template,
            @Value("${RETRIES:3}") long retries, @Value("${BACKOFF_MS:1000}") long backoffMs,
            @Value("${NOT_RETRYABLE:false}") boolean notRetryable) {
        var factory = new ConcurrentKafkaListenerContainerFactory<Object, Object>();
        configurer.configure(factory, consumerFactory); // application.yml의 spring.kafka 설정을 그대로 받는다
        // DLT 이름은 원래 토픽 + "-dlt"로 고정한다. 같은 번호의 파티션으로 보낸다
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (ConsumerRecord<?, ?> r, Exception e) -> new TopicPartition(r.topic() + "-dlt", r.partition()));
        var errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(backoffMs, retries));
        // 읽을 수 없는 메시지는 몇 번을 다시 읽어도 읽을 수 없다
        if (notRetryable) errorHandler.addNotRetryableExceptions(JsonProcessingException.class);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }

    @KafkaListener(topics = "${FAILURE_TOPIC}", groupId = "${FAILURE_GROUP}", containerFactory = "blockingFactory")
    void on(ConsumerRecord<String, String> record) throws Exception {
        handler.handle(record);
    }
}
