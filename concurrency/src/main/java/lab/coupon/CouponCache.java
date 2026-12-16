// concurrency/src/main/java/lab/coupon/CouponCache.java
package lab.coupon;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** 쿠폰 상세의 캐시. 값 하나(총수량)만 담아 이름·할인 조건 같은 실제 상세를 대신한다. */
@Component
class CouponCache {

    /** @param freshUntil 이 시각(ms)이 지나면 새로 읽을 때가 됐다. 조기 갱신만 쓴다 */
    record Entry(int total, long freshUntil) {
        boolean stale() { return System.currentTimeMillis() >= freshUntil; }
    }

    private final StringRedisTemplate redis;
    private final RedisScript<Long> putIfVersion =
            RedisScript.of(new ClassPathResource("scripts/put-if-version.lua"), Long.class);

    CouponCache(StringRedisTemplate redis) { this.redis = redis; }

    static String key(long couponId) { return "cache:coupon:{" + couponId + "}"; }
    static String versionKey(long couponId) { return key(couponId) + ":version"; }
    static String lockKey(long couponId) { return key(couponId) + ":lock"; }

    Optional<Entry> get(long couponId) {
        String raw = redis.opsForValue().get(key(couponId));
        if (raw == null) return Optional.empty();
        String[] parts = raw.split("\\|");
        return Optional.of(new Entry(Integer.parseInt(parts[0]), Long.parseLong(parts[1])));
    }

    void put(long couponId, int total, Duration ttl) { put(couponId, total, ttl, ttl); }

    /** @param fresh 새것으로 치는 시간 @param ttl Redis에서 지워지기까지의 시간. 둘의 차이만큼 낡은 값을 내줄 수 있다 */
    void put(long couponId, int total, Duration fresh, Duration ttl) {
        redis.opsForValue().set(key(couponId), encode(total, fresh), ttl);
    }

    void delete(long couponId) { redis.delete(key(couponId)); }

    // ---------- 버전을 쓰는 무효화 ----------

    String version(long couponId) {
        String v = redis.opsForValue().get(versionKey(couponId));
        return v == null ? "0" : v;
    }

    /** 버전을 먼저 올리고 지운다. 조회 중이던 요청은 옛 버전을 들고 있어 낡은 값을 쓰지 못한다. */
    void invalidate(long couponId) {
        redis.opsForValue().increment(versionKey(couponId));
        redis.delete(key(couponId));
    }

    /** @return false면 조회하는 동안 무효화가 있어 쓰지 않았다 */
    boolean putIfVersion(long couponId, String version, int total, Duration ttl) {
        return redis.execute(putIfVersion, List.of(key(couponId), versionKey(couponId)),
                version, encode(total, ttl), String.valueOf(ttl.toMillis())) == 1;
    }

    private static String encode(int total, Duration fresh) {
        return total + "|" + (System.currentTimeMillis() + fresh.toMillis());
    }
}
