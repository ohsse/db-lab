// concurrency/src/main/java/lab/coupon/MutexReader.java
package lab.coupon;

import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 한 요청만 DB에 가고 나머지는 캐시가 찰 때까지 기다린다.
 * 락이 깨져도 DB 조회가 한 번 더 나갈 뿐 값은 틀리지 않는다. 효율을 위한 락이다.
 */
@Component
class MutexReader implements CacheReader {

    static final Duration LOCK_TTL = Duration.ofSeconds(5);
    static final Duration WAIT = Duration.ofSeconds(1);

    private final CouponCache cache;
    private final CouponDetailSql sql;
    private final RedisLock lock;

    MutexReader(CouponCache cache, CouponDetailSql sql, RedisLock lock) {
        this.cache = cache;
        this.sql = sql;
        this.lock = lock;
    }

    @Override public String name() { return "mutex"; }

    @Override
    public int read(long couponId, Duration ttl, long costMs) { return read(couponId, ttl, ttl, costMs); }

    int read(long couponId, Duration fresh, Duration ttl, long costMs) {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (true) {
            Optional<CouponCache.Entry> hit = cache.get(couponId);
            if (hit.isPresent()) return hit.get().total();
            // 기다리다 지치면 직접 조회한다. 락을 쥔 쪽이 죽었을 때 화면까지 멈추지 않게 한다
            if (System.nanoTime() >= deadline) return loadAndPut(couponId, fresh, ttl, costMs);

            Optional<RedisLock.Lease> lease = lock.tryAcquire(CouponCache.lockKey(couponId), LOCK_TTL);
            if (lease.isEmpty()) {
                CouponSql.hold(20);
                continue;
            }
            try {
                // 락을 얻는 사이에 앞사람이 채웠을 수 있다. 다시 확인하지 않으면 또 조회한다
                Optional<CouponCache.Entry> filled = cache.get(couponId);
                if (filled.isPresent()) return filled.get().total();
                return loadAndPut(couponId, fresh, ttl, costMs);
            } finally {
                lock.release(lease.get());
            }
        }
    }

    private int loadAndPut(long couponId, Duration fresh, Duration ttl, long costMs) {
        int total = sql.load(couponId, costMs);
        cache.put(couponId, total, fresh, ttl);
        return total;
    }

    @Override public void expire(long couponId, int total) { cache.delete(couponId); }
}
