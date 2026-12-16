// concurrency/src/main/java/lab/coupon/PlainReader.java
package lab.coupon;

import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 기본 cache-aside. 캐시가 비면 온 요청이 모두 DB에 간다. */
@Component
class PlainReader implements CacheReader {

    private final CouponCache cache;
    private final CouponDetailSql sql;

    PlainReader(CouponCache cache, CouponDetailSql sql) {
        this.cache = cache;
        this.sql = sql;
    }

    @Override public String name() { return "plain"; }

    @Override
    public int read(long couponId, Duration ttl, long costMs) {
        Optional<CouponCache.Entry> hit = cache.get(couponId);
        if (hit.isPresent()) return hit.get().total();
        int total = sql.load(couponId, costMs);
        cache.put(couponId, total, ttl);
        return total;
    }

    @Override public void expire(long couponId, int total) { cache.delete(couponId); }
}
