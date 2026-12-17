// kafka/src/main/java/lab/command/Fault.java
package lab.command;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/** 장애 주입. 몇 건째에서 일어날지 고정해야 중복 건수가 매번 같다. */
@Component
class Fault {

    private static final Logger log = LoggerFactory.getLogger(Fault.class);

    private final ApplicationContext context;
    private final long delayMs;
    private final int crashAfter;
    private final int stopAfter;
    private int done; // 리스너 스레드 하나만 쓴다(concurrency 1)

    Fault(ApplicationContext context, @Value("${lab.delay-ms}") long delayMs,
          @Value("${lab.crash-after}") int crashAfter, @Value("${lab.stop-after}") int stopAfter) {
        this.context = context;
        this.delayMs = delayMs;
        this.crashAfter = crashAfter;
        this.stopAfter = stopAfter;
    }

    /** 느린 설비 호출. DB 트랜잭션 밖에서 기다린다. */
    void slowCall() throws InterruptedException {
        Thread.sleep(delayMs);
    }

    /** DB 커밋은 끝났고 오프셋 커밋은 아직인 자리에서 부른다. */
    void afterApplied() {
        done++;
        if (done == crashAfter) {
            log.warn("강제 종료: {}건째를 DB에 반영한 직후", done);
            Runtime.getRuntime().halt(137); // 종료 훅이 돌지 않는다. 컨슈머가 그룹에 떠난다는 말을 못 한다
        }
        if (done == stopAfter) {
            log.warn("정상 종료 시작: {}건째를 DB에 반영한 직후", done);
            // 리스너 스레드에서 바로 부르면 자기 자신이 끝나기를 기다리게 되므로 다른 스레드에서 부른다
            new Thread(() -> System.exit(SpringApplication.exit(context)), "stopper").start();
        }
    }
}
