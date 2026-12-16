// concurrency/src/test/java/lab/coupon/LockIssuerTest.java
package lab.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 같은 락, 같은 발급 코드에서 락 해제와 커밋의 순서만 다르다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class LockIssuerTest {

    @Autowired LabController lab;
    @Autowired LockIssuer commitThenRelease;
    @Autowired LockInsideTxIssuer releaseThenCommit;

    @Test
    void 커밋한_뒤_락을_풀면_100장만_나간다() throws Exception {
        assertThat(issuedRows(commitThenRelease)).isEqualTo(100);
    }

    @Test
    void 커밋_전에_락을_풀면_초과_발급된다() throws Exception {
        assertThat(issuedRows(releaseThenCommit)).isGreaterThan(100);
    }

    private long issuedRows(CouponIssuer issuer) throws Exception {
        lab.reset(100, 1);
        List<Future<IssueResult>> futures = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(50)) {
            for (long user = 1; user <= 500; user++) {
                long id = user;
                futures.add(executor.submit(() -> issuer.issue(1, id, 0)));
            }
            for (Future<IssueResult> f : futures) assertThat(f.get()).isNotEqualTo(IssueResult.FAILED);
        }
        long rows = (Long) lab.result().get("issuedRows");
        System.out.printf("[04] %s : 발급 행 %d%n", issuer.name(), rows);
        return rows;
    }
}
