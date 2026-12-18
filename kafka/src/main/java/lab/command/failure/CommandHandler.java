// kafka/src/main/java/lab/command/failure/CommandHandler.java
package lab.command.failure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 블로킹·논블로킹 리스너가 함께 쓰는 처리. 예외를 던지면 재시도할지, 어디로 보낼지는 리스너 쪽 설정이 정한다. */
@Component
@Profile({"blocking", "nonblocking"})
class CommandHandler {

    private static final Logger log = LoggerFactory.getLogger(CommandHandler.class);

    private final FailureStore store;
    private final DeviceFault device;
    private final ObjectMapper json;
    private final boolean orderGuard;
    private final boolean expiryGuard;

    CommandHandler(FailureStore store, DeviceFault device, ObjectMapper json,
                   @Value("${ORDER_GUARD:false}") boolean orderGuard, @Value("${EXPIRY_GUARD:false}") boolean expiryGuard) {
        this.store = store;
        this.device = device;
        this.json = json;
        this.orderGuard = orderGuard;
        this.expiryGuard = expiryGuard;
    }

    void handle(ConsumerRecord<String, String> r) throws Exception {
        ControlCommand c;
        try {
            c = json.readValue(r.value(), ControlCommand.class);
        } catch (JsonProcessingException e) {
            store.log(r.topic(), r.offset(), null, "FAILED", "읽을 수 없는 명령");
            log.warn("실패 {} offset={} 읽을 수 없는 명령", r.topic(), r.offset());
            throw e;
        }
        // 만료는 설비에 보내기 전에 본다. 다시 시도해도 결과가 같으므로 예외가 아니라 거절로 끝낸다
        if (expiryGuard && System.currentTimeMillis() > c.expiresAt()) {
            finish(r, c, "EXPIRED");
            return;
        }
        try {
            device.call(c);
        } catch (DeviceFault.Busy e) {
            store.log(r.topic(), r.offset(), c, "FAILED", e.getMessage());
            log.warn("실패 {} offset={} {}", r.topic(), r.offset(), e.getMessage());
            throw e;
        }
        finish(r, c, store.apply(c, orderGuard).name());
    }

    private void finish(ConsumerRecord<String, String> r, ControlCommand c, String outcome) {
        store.log(r.topic(), r.offset(), c, outcome, null);
        log.info("{} {} offset={} {} seq={} 값={}", outcome, r.topic(), r.offset(), c.eventId(), c.seq(), c.value());
    }
}
