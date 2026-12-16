// concurrency/src/main/java/lab/coupon/LockIssuer.java
package lab.coupon;

import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 분산락으로 감싼 락 없는 코드. 락만이 정확성을 지킨다.
 * 이 클래스에는 @Transactional이 없다. 락을 얻고 → 트랜잭션을 열고 → 커밋하고 → 락을 푼다.
 */
@Service
class LockIssuer implements CouponIssuer {

    static final Duration TTL = Duration.ofSeconds(5);
    static final Duration WAIT = Duration.ofSeconds(30);
    private static final Logger log = LoggerFactory.getLogger(LockIssuer.class);

    private final RedisLock lock;
    private final NaiveIssuer db;

    LockIssuer(RedisLock lock, NaiveIssuer db) {
        this.lock = lock;
        this.db = db;
    }

    @Override public String name() { return "redis-lock"; }

    @Override
    public IssueResult issue(long couponId, long userId, long holdMs) {
        Optional<RedisLock.Lease> lease = lock.acquire(RedisLock.lockKey(couponId), TTL, WAIT);
        if (lease.isEmpty()) return IssueResult.FAILED;
        try {
            return db.issue(couponId, userId, holdMs);   // 이 호출이 돌아왔을 때는 이미 커밋됐다
        } finally {
            if (!lock.release(lease.get())) log.warn("락이 먼저 만료됐다 couponId={} userId={}", couponId, userId);
        }
    }
}
