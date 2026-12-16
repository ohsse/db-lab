// concurrency/src/test/java/lab/coupon/IssuerTest.java
package lab.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.LongUnaryOperator;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;

/** 부하 도구 없이 방식별 정합성만 확인한다. docker compose가 떠 있어야 한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class IssuerTest {

    @Autowired List<CouponIssuer> issuers;
    @Autowired LabController lab;

    @ParameterizedTest
    @ValueSource(strings = {"pessimistic", "conditional", "redis-lua"})
    void 서로_다른_500명이_와도_100장만_나간다(String strategy) throws Exception {
        lab.reset(100, 1);
        Map<IssueResult, Long> r = run(strategy, 500, i -> i);
        assertThat(r).containsEntry(IssueResult.SUCCESS, 100L).containsEntry(IssueResult.SOLD_OUT, 400L).hasSize(2);
        assertThat(lab.result()).containsEntry("issuedRows", 100L).containsEntry("counter", 100L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pessimistic", "conditional", "redis-lua"})
    void 같은_사용자가_50번_와도_한_장이다(String strategy) throws Exception {
        lab.reset(100, 1);
        Map<IssueResult, Long> r = run(strategy, 50, i -> 1);
        assertThat(r).containsEntry(IssueResult.SUCCESS, 1L).containsEntry(IssueResult.DUPLICATED, 49L).hasSize(2);
        assertThat(lab.result()).containsEntry("issuedRows", 1L).containsEntry("counter", 1L);
    }

    @Test
    void 락이_없으면_초과_발급된다() throws Exception {
        lab.reset(100, 1);
        run("naive", 500, i -> i);
        assertThat((Long) lab.result().get("issuedRows")).isGreaterThan(100L);
    }

    private Map<IssueResult, Long> run(String strategy, int requests, LongUnaryOperator userId) throws Exception {
        CouponIssuer issuer = issuers.stream().filter(i -> i.name().equals(strategy)).findFirst().orElseThrow();
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<IssueResult>> futures = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(50)) {
            for (int i = 1; i <= requests; i++) {
                long user = userId.applyAsLong(i);
                futures.add(executor.submit(() -> {
                    gate.await();
                    try {
                        return issuer.issue(1, user, 0);
                    } catch (DuplicateKeyException e) {
                        return IssueResult.DUPLICATED;
                    }
                }));
            }
            gate.countDown();
            List<IssueResult> results = new ArrayList<>();
            for (Future<IssueResult> f : futures) results.add(f.get());
            return results.stream().collect(Collectors.groupingBy(r -> r, Collectors.counting()));
        }
    }
}
