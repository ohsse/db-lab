// kafka/src/main/java/lab/command/failure/DeviceFault.java
package lab.command.failure;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 장애 주입. FAIL_EVENT 명령의 설비 호출이 처음 FAIL_TIMES번 실패하고 그다음부터 성공한다. 다른 명령은 늘 성공한다. */
@Component
@Profile({"blocking", "nonblocking"})
class DeviceFault {

    /** 설비가 응답하지 않는다. 시간이 지나면 풀릴 수 있는 실패다. */
    static class Busy extends RuntimeException {
        Busy(String message) { super(message); }
    }

    private final String failEvent;
    private final int failTimes;
    private final Map<String, Integer> calls = new ConcurrentHashMap<>(); // 재시도 토픽은 다른 스레드가 읽는다

    DeviceFault(@Value("${FAIL_EVENT:}") String failEvent, @Value("${FAIL_TIMES:0}") int failTimes) {
        this.failEvent = failEvent;
        this.failTimes = failTimes;
    }

    void call(ControlCommand c) {
        if (!c.eventId().equals(failEvent)) return;
        int n = calls.merge(c.eventId(), 1, Integer::sum);
        if (n <= failTimes) throw new Busy(c.eventId() + " " + n + "번째 호출: 설비가 응답하지 않는다");
    }
}
