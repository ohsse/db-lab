// concurrency/src/main/java/lab/coupon/RedisLock.java
package lab.coupon;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Redis 한 대로 만든 최소 분산락. 동작 원리를 보려고 직접 만들었다. 자동 연장도, 대기 순서 보장도 없다.
 * 운영에서는 검증된 라이브러리를 쓴다. 라이브러리를 써도 만료 문제는 남는다.
 */
@Component
class RedisLock {

    /** @param token 얻을 때마다 커지는 번호(펜싱 토큰). 저장소가 늦은 쓰기를 거절하는 데 쓴다 */
    record Lease(String key, String owner, long token) {}

    private final StringRedisTemplate redis;
    private final RedisScript<Long> unlock =
            RedisScript.of(new ClassPathResource("scripts/unlock.lua"), Long.class);

    RedisLock(StringRedisTemplate redis) { this.redis = redis; }

    static String lockKey(long couponId) { return "lock:coupon:{" + couponId + "}"; }

    /** 한 번만 시도한다. TTL이 없으면 락을 쥔 프로세스가 죽었을 때 영원히 풀리지 않는다. */
    Optional<Lease> tryAcquire(String key, Duration ttl) {
        String owner = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, owner, ttl))) return Optional.empty();
        long token = redis.opsForValue().increment(key + ":fence");   // 락을 쥔 뒤에 번호를 받는다
        return Optional.of(new Lease(key, owner, token));
    }

    /** waitFor 동안 5~20ms 간격으로 다시 시도한다. 먼저 온 요청이 먼저 얻는다는 보장은 없다. */
    Optional<Lease> acquire(String key, Duration ttl, Duration waitFor) {
        long deadline = System.nanoTime() + waitFor.toNanos();
        while (true) {
            Optional<Lease> lease = tryAcquire(key, ttl);
            if (lease.isPresent() || System.nanoTime() >= deadline) return lease;
            CouponSql.hold(ThreadLocalRandom.current().nextLong(5, 21));
        }
    }

    /** @return false면 이미 만료돼 내 락이 아니다. 임계 구역이 겹쳤을 수 있다는 신호다 */
    boolean release(Lease lease) {
        return redis.execute(unlock, List.of(lease.key()), lease.owner()) == 1;
    }
}
