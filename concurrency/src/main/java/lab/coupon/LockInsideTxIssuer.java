// concurrency/src/main/java/lab/coupon/LockInsideTxIssuer.java
package lab.coupon;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 일부러 틀리게 둔 구현. 트랜잭션 안에서 락을 얻고 풀어서, 락이 풀린 뒤에야 커밋된다.
 * 그 사이에 락을 얻은 요청은 커밋되지 않은 값을 보지 못하고 옛 값을 읽는다.
 */
@Service
class LockInsideTxIssuer implements CouponIssuer {

    private final RedisLock lock;
    private final NaiveIssuer db;

    LockInsideTxIssuer(RedisLock lock, NaiveIssuer db) {
        this.lock = lock;
        this.db = db;
    }

    @Override public String name() { return "redis-lock-in-tx"; }

    @Override
    @Transactional
    public IssueResult issue(long couponId, long userId, long holdMs) {
        Optional<RedisLock.Lease> lease =
                lock.acquire(RedisLock.lockKey(couponId), LockIssuer.TTL, LockIssuer.WAIT);
        if (lease.isEmpty()) return IssueResult.FAILED;
        try {
            return db.issue(couponId, userId, holdMs);   // 바깥 트랜잭션에 합류한다. 아직 커밋 전이다
        } finally {
            lock.release(lease.get());
        }
    }
}
