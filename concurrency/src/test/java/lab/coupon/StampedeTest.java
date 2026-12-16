// concurrency/src/test/java/lab/coupon/StampedeTest.java
package lab.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 만료된 순간에 50개 요청이 한꺼번에 온다. DB 조회는 200ms 걸리고 커넥션 풀은 10이다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class StampedeTest {

    private static final int REQUESTS = 50;
    private static final Duration TTL = Duration.ofSeconds(60);

    @Autowired LabController lab;
    @Autowired CouponDetailSql sql;
    @Autowired RedisLock lock;
    @Autowired PlainReader plain;
    @Autowired MutexReader mutex;
    @Autowired EarlyRefreshReader early;

    @BeforeEach
    void 준비() throws Exception { lab.reset(100, 1); }

    @Test
    void S1_기본_방식은_모두_DB에_간다() throws Exception {
        assertThat(burst("S1 plain", plain).loads).isGreaterThan(1);
    }

    @Test
    void S2_뮤텍스는_한_번만_조회하고_나머지는_기다린다() throws Exception {
        Result r = burst("S2 mutex", mutex);
        assertThat(r.loads).isEqualTo(1);
        assertThat(r.oldValues).isZero();
    }

    @Test
    void S3_조기_갱신은_한_번만_조회하고_나머지는_낡은_값을_받는다() throws Exception {
        Result r = burst("S3 early", early);
        assertThat(r.loads).isEqualTo(1);
        assertThat(r.oldValues).isPositive();
    }

    @Test
    void S4_조기_갱신도_처음에는_기다린다() throws Exception {
        sql.changeTotal(1, 200);
        sql.resetLoads();                                       // 캐시가 완전히 비어 있다. 내줄 낡은 값이 없다
        Result r = run("S4 early, 빈 캐시", early);
        assertThat(r.loads).isEqualTo(1);
        assertThat(r.oldValues).isZero();
    }

    @Test
    void S5_락을_쥔_쪽이_죽으면_기다린_요청이_다시_몰린다() throws Exception {
        lock.tryAcquire(CouponCache.lockKey(1), MutexReader.LOCK_TTL).orElseThrow();   // 얻고 돌아오지 않는다
        assertThat(burst("S5 mutex, 락을 쥔 쪽이 죽음", mutex).loads).isGreaterThan(1);
    }

    private record Result(int loads, long oldValues) {}

    /** 캐시에는 100이 있었고 DB는 200으로 바뀌었다. 100을 받으면 낡은 값이다. */
    private Result burst(String label, CacheReader reader) throws Exception {
        sql.changeTotal(1, 200);
        reader.expire(1, 100);
        sql.resetLoads();
        return run(label, reader);
    }

    private Result run(String label, CacheReader reader) throws Exception {
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<long[]>> futures = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(REQUESTS)) {
            for (int i = 0; i < REQUESTS; i++) {
                futures.add(executor.submit(() -> {
                    gate.await();
                    long start = System.nanoTime();
                    int total = reader.read(1, TTL, 200);
                    return new long[] {total, (System.nanoTime() - start) / 1_000_000};
                }));
            }
            Thread.sleep(100);                                  // 스레드가 모두 문 앞에 설 때까지
            gate.countDown();
            long old = 0, slowest = 0, quick = 0;
            for (Future<long[]> f : futures) {
                long[] r = f.get();
                if (r[0] == 100) old++;
                if (r[1] < 150) quick++;
                slowest = Math.max(slowest, r[1]);
            }
            System.out.printf("[06] %s : 요청 %d → DB 조회 %d · 낡은 값 %d · 150ms 안에 응답 %d · 가장 느린 응답 %dms%n",
                    label, REQUESTS, sql.loads(), old, quick, slowest);
            return new Result(sql.loads(), old);
        }
    }
}
