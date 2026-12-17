// kafka/src/main/java/lab/command/CommandListener.java
package lab.command;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class CommandListener {

    private static final Logger log = LoggerFactory.getLogger(CommandListener.class);

    private final CommandStore store;
    private final Fault fault;
    private final ObjectMapper json;
    private final String instance;
    private final boolean idempotent;

    CommandListener(CommandStore store, Fault fault, ObjectMapper json,
                    @Value("${lab.instance}") String instance, @Value("${lab.idempotent}") boolean idempotent) {
        this.store = store;
        this.fault = fault;
        this.json = json;
        this.instance = instance;
        this.idempotent = idempotent;
    }

    @KafkaListener(topics = "${lab.topic}")
    void on(ConsumerRecord<String, String> record) throws Exception {
        DeviceCommand command = json.readValue(record.value(), DeviceCommand.class);
        long delivery = store.received(instance, record.partition(), record.offset(), command.eventId());
        fault.slowCall();
        boolean applied = true;
        if (idempotent) applied = store.applyOnce(command);
        else store.apply(command);
        store.finished(delivery, applied);
        log.info("{} offset={} {} {} {}", applied ? "반영" : "건너뜀",
                record.offset(), command.eventId(), command.type(), command.value());
        fault.afterApplied();
        // 여기서 메서드가 끝나도 오프셋은 아직 커밋되지 않았다. 컨테이너가 AckMode에 따라 나중에 커밋한다
    }
}
