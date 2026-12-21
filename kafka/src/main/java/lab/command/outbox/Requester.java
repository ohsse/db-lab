// kafka/src/main/java/lab/command/outbox/Requester.java
package lab.command.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 모듈 4의 보내는 쪽. FROM번부터 TO번까지 제어 요청을 받아 DB에 저장하고 명령을 발행한다. n번 요청의 값은 n × 10이다. */
@Component
@Profile("request")
class Requester implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(Requester.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final String topic;
    private final String mode;
    private final int from;
    private final int to;
    private final int crashAt;
    private final List<Integer> gates;
    private final String gateFile;

    Requester(JdbcClient jdbc, TransactionTemplate tx, KafkaTemplate<String, String> kafka, ObjectMapper json,
              @Value("${OUTBOX_TOPIC}") String topic, @Value("${PUBLISH}") String mode,
              @Value("${FROM:1}") int from, @Value("${TO:10}") int to, @Value("${CRASH_AT:0}") int crashAt,
              @Value("${GATES:}") List<Integer> gates, @Value("${GATE_FILE:}") String gateFile) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.kafka = kafka;
        this.json = json;
        this.topic = topic;
        this.mode = mode;
        this.from = from;
        this.to = to;
        this.crashAt = crashAt;
        this.gates = gates;
        this.gateFile = gateFile;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        for (int n = from; n <= to; n++) {
            waitAtGate(n);
            place(n);
        }
        kafka.flush(); // 버퍼에 남은 발행의 결과(성공·실패)가 모두 나올 때까지 기다린다
        log.info("요청 끝");
    }

    void place(int n) {
        switch (mode) {
            // DB 커밋 → 발행. 그 사이에 끊기면 요청은 있는데 명령이 없다(유실)
            case "after-commit" -> {
                String payload = tx.execute(s -> save(n));
                kafka.flush(); // 실험 고정용. 앞 요청의 발행 결과가 나온 뒤에 끊는다
                crashIf(n);
                send(payload);
            }
            // 발행 → DB 커밋. 그 사이에 끊기면 명령은 나갔는데 요청이 없다(유령)
            case "in-tx" -> tx.executeWithoutResult(s -> {
                String payload = save(n);
                send(payload);
                kafka.flush();
                crashIf(n);
            });
            // 요청과 보낼 메시지를 한 트랜잭션으로 저장한다. Kafka에는 Relay가 보낸다
            case "outbox" -> {
                tx.executeWithoutResult(s -> {
                    String payload = save(n);
                    jdbc.sql("INSERT INTO outbox (event_id, device_id, payload) VALUES (:e, 'pump-1', :p)")
                            .param("e", "e" + n).param("p", payload).update();
                });
                crashIf(n);
            }
            default -> throw new IllegalArgumentException("모르는 방식: " + mode);
        }
    }

    /** 순번을 올리고 요청을 저장한다. 설비 행을 UPDATE로 잠그므로 같은 설비의 요청은 순번 순서로 커밋된다. */
    private String save(int n) {
        long seq = jdbc.sql("UPDATE device_target SET target = :v, seq = seq + 1 WHERE device_id = 'pump-1' RETURNING seq")
                .param("v", n * 10).query(Long.class).single();
        jdbc.sql("INSERT INTO control_request (event_id, seq, value) VALUES (:e, :s, :v)")
                .param("e", "e" + n).param("s", seq).param("v", n * 10).update();
        return payload(new Command("e" + n, "pump-1", seq, n * 10, System.currentTimeMillis() + 600_000));
    }

    /** send()는 버퍼에 넣고 바로 돌아온다. 도착했는지는 나중에 콜백으로만 안다. */
    private void send(String payload) {
        kafka.send(topic, "pump-1", payload).whenComplete((result, e) -> {
            // 콜백은 프로듀서의 전송 스레드에서 돈다. 여기서 DB를 부르거나 오래 걸리는 일을 하지 않는다
            if (e == null) log.info("발행 성공 offset={} {}", result.getRecordMetadata().offset(), payload);
            else log.warn("발행 실패 {} {}", payload, e.getCause() == null ? e.toString() : e.getCause().toString());
        });
    }

    private void crashIf(int n) {
        if (n != crashAt) return;
        log.warn("강제 종료: {}번 요청", n);
        Runtime.getRuntime().halt(137);
    }

    /** 실험 고정용. 스크립트가 브로커를 끄고 켤 때까지 n번 요청 앞에서 기다린다. */
    private void waitAtGate(int n) throws InterruptedException {
        if (!gates.contains(n)) return;
        kafka.flush();
        log.info("대기 {}번 앞", n);
        while (!Files.exists(Path.of(gateFile + n))) TimeUnit.MILLISECONDS.sleep(100);
    }

    private String payload(Command c) {
        try {
            return json.writeValueAsString(c);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 받는 쪽(모듈 2의 ControlCommand)과 필드 이름이 같다. 클래스를 나눠 쓰지 않고 JSON으로만 약속한다. */
    private record Command(String eventId, String deviceId, long seq, int value, long expiresAt) {}
}
