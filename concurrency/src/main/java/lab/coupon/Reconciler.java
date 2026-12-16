// concurrency/src/main/java/lab/coupon/Reconciler.java
package lab.coupon;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * 대사. Redis 명단을 DB 발급 이력에 맞춘다. DB가 기준이고, DB는 고치지 않는다.
 * 명단 전체를 메모리에 올린다. 명단이 크면 SSCAN과 구간 조회로 나눠야 한다.
 */
@Component
class Reconciler {

    /**
     * @param onlyRedis 자리는 잡았는데 발급 이력이 없다. 처리 중이거나, 새어 나간 자리다
     * @param onlyDb    발급됐는데 명단에 없다. Redis가 데이터를 잃었다
     * @param gateOpen  총수량 키가 있다. 없으면 발급 요청이 모두 거절된다
     */
    record Diff(Set<Long> onlyRedis, Set<Long> onlyDb, boolean gateOpen) {
        int count() { return onlyRedis.size() + onlyDb.size(); }
    }

    private final StringRedisTemplate redis;
    private final JdbcClient jdbc;

    Reconciler(StringRedisTemplate redis, JdbcClient jdbc) {
        this.redis = redis;
        this.jdbc = jdbc;
    }

    /** Redis를 먼저 읽는다. 반대로 읽으면 그 사이에 정상 발급된 사람이 "새어 나간 자리"로 보인다. */
    Diff diff(long couponId) {
        boolean open = Boolean.TRUE.equals(redis.hasKey(RedisLuaIssuer.totalKey(couponId)));
        Set<Long> inRedis = Objects.requireNonNull(redis.opsForSet().members(RedisLuaIssuer.usersKey(couponId)))
                .stream().map(Long::valueOf).collect(Collectors.toSet());
        Set<Long> inDb = jdbc.sql("SELECT user_id FROM coupon_issue WHERE coupon_id = ?").param(couponId)
                .query(Long.class).set();
        Set<Long> onlyRedis = new TreeSet<>(inRedis);
        onlyRedis.removeAll(inDb);
        Set<Long> onlyDb = new TreeSet<>(inDb);
        onlyDb.removeAll(inRedis);
        return new Diff(onlyRedis, onlyDb, open);
    }

    /**
     * @param grace 이 시간을 두고 두 번 봐도 남아 있는 자리만 거둔다. 처리 중인 요청을 건드리지 않기 위해서다.
     *              발급 트랜잭션의 최대 시간보다 길게 잡는다
     */
    Diff reconcile(long couponId, Duration grace) {
        Set<Long> suspects = diff(couponId).onlyRedis();
        CouponSql.hold(grace.toMillis());
        Diff found = diff(couponId);

        String users = RedisLuaIssuer.usersKey(couponId);
        String[] lost = found.onlyDb().stream().map(String::valueOf).toArray(String[]::new);
        if (lost.length > 0) redis.opsForSet().add(users, lost);
        Object[] leaked = found.onlyRedis().stream().filter(suspects::contains).map(String::valueOf).toArray();
        if (leaked.length > 0) redis.opsForSet().remove(users, leaked);

        // 총수량 키는 마지막에 만든다. 이 키가 생기는 순간 발급이 다시 열린다
        Integer total = jdbc.sql("SELECT total FROM coupon WHERE id = ?").param(couponId).query(Integer.class).single();
        redis.opsForValue().set(RedisLuaIssuer.totalKey(couponId), String.valueOf(total));
        return found;
    }
}
