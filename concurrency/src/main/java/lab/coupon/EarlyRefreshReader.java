// concurrency/src/main/java/lab/coupon/EarlyRefreshReader.java
package lab.coupon;

import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 조기 갱신. 새것으로 치는 시간이 지나도 값을 지우지 않고, 한 요청만 새로 읽는 동안 나머지는 낡은 값을 받는다.
 * 낡은 값의 최대 나이는 ttl이 아니라 ttl × KEEP이다. 한동안 아무도 읽지 않으면 그만큼 낡은 값이 나간다.
 */
@Component
class EarlyRefreshReader implements CacheReader {

    static final int KEEP = 5;

    private final CouponCache cache;
    private final CouponDetailSql sql;
    private final RedisLock lock;
    private final MutexReader cold;

    EarlyRefreshReader(CouponCache cache, CouponDetailSql sql, RedisLock lock, MutexReader cold) {
        this.cache = cache;
        this.sql = sql;
        this.lock = lock;
        this.cold = cold;
    }

    @Override public String name() { return "early"; }

    @Override
    public int read(long couponId, Duration ttl, long costMs) {
        Duration keep = ttl.multipliedBy(KEEP);
        Optional<CouponCache.Entry> hit = cache.get(couponId);
        if (hit.isEmpty()) return cold.read(couponId, ttl, keep, costMs);   // 내줄 낡은 값도 없다
        if (!hit.get().stale()) return hit.get().total();

        Optional<RedisLock.Lease> lease = lock.tryAcquire(CouponCache.lockKey(couponId), MutexReader.LOCK_TTL);
        if (lease.isEmpty()) return hit.get().total();                      // 누가 새로 읽고 있다. 낡은 값을 준다
        try {
            Optional<CouponCache.Entry> again = cache.get(couponId);
            if (again.isPresent() && !again.get().stale()) return again.get().total();
            int total = sql.load(couponId, costMs);
            cache.put(couponId, total, ttl, keep);
            return total;
        } finally {
            lock.release(lease.get());
        }
    }

    @Override
    public void expire(long couponId, int total) {
        cache.put(couponId, total, Duration.ZERO, Duration.ofMinutes(1));   // 낡았지만 남아 있는 값
    }
}
