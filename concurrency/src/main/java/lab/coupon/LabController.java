// concurrency/src/main/java/lab/coupon/LabController.java
package lab.coupon;

import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 실험 준비와 집계. 실습 전용이다. 다른 프로젝트로 옮기지 않는다. */
@RestController
class LabController {

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;
    private final MeterRegistry meters;
    private final HikariDataSource pool;
    private final AtomicInteger maxPending = new AtomicInteger();
    private volatile long acquiredAtReset;
    private volatile long timeoutsAtReset;

    LabController(JdbcClient jdbc, StringRedisTemplate redis, MeterRegistry meters, HikariDataSource pool) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.meters = meters;
        this.pool = pool;
    }

    /** 쿠폰 1..coupons를 각각 total장으로 새로 만들고 지표 기준점을 다시 잡는다. */
    @PostMapping("/lab/reset")
    Map<String, Object> reset(@RequestParam(defaultValue = "100") int total,
                              @RequestParam(defaultValue = "1") int coupons) throws InterruptedException {
        awaitIdle();
        jdbc.sql("TRUNCATE coupon_issue, coupon RESTART IDENTITY").update();
        jdbc.sql("INSERT INTO coupon (id, total) SELECT i, ? FROM generate_series(1, ?) AS s(i)")
                .param(total).param(coupons).update();
        redis.execute((RedisCallback<Void>) c -> {
            c.serverCommands().flushDb();
            return null;
        });
        for (long id = 1; id <= coupons; id++) {
            redis.opsForValue().set(RedisLuaIssuer.totalKey(id), String.valueOf(total));
        }
        maxPending.set(0);
        acquiredAtReset = acquired();
        timeoutsAtReset = timeouts();
        return Map.of("total", total, "coupons", coupons, "poolSize", pool.getMaximumPoolSize());
    }

    /** 집계 쿼리도 커넥션을 쓰므로, 풀 지표를 먼저 읽고 DB를 조회한다. */
    @GetMapping("/lab/result")
    Map<String, Object> result() throws InterruptedException {
        awaitIdle();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("connectionsAcquired", acquired() - acquiredAtReset);
        r.put("acquireTimeouts", timeouts() - timeoutsAtReset);
        r.put("maxPending", maxPending.get());
        r.put("issuedRows", jdbc.sql("SELECT count(*) FROM coupon_issue").query(Long.class).single());
        r.put("counter", jdbc.sql("SELECT sum(issued) FROM coupon").query(Long.class).single());
        return r;
    }

    /** 커넥션을 기다리는 스레드 수의 최댓값. 10ms마다 보므로 짧은 봉우리는 놓칠 수 있다. */
    @Scheduled(fixedRate = 10)
    void samplePending() {
        if (pool.getHikariPoolMXBean() == null) return;
        maxPending.accumulateAndGet(pool.getHikariPoolMXBean().getThreadsAwaitingConnection(), Math::max);
    }

    /** k6가 먼저 끝나도 서버는 남은 요청을 처리하고 있을 수 있다. 커넥션이 모두 반납될 때까지(최대 60초) 기다린다. */
    private void awaitIdle() throws InterruptedException {
        var mx = pool.getHikariPoolMXBean();
        for (int i = 0; mx != null && i < 600; i++) {
            if (mx.getActiveConnections() == 0 && mx.getThreadsAwaitingConnection() == 0) return;
            Thread.sleep(100);
        }
    }

    /** acquire 타이머는 타임아웃으로 끝난 시도도 센다. 실제로 얻은 수는 타임아웃을 빼야 나온다. */
    private long acquired() {
        return meters.get("hikaricp.connections.acquire").timer().count() - timeouts();
    }

    private long timeouts() { return (long) meters.get("hikaricp.connections.timeout").counter().count(); }
}
