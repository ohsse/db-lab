// concurrency/src/main/java/lab/coupon/RedisLuaIssuer.java
package lab.coupon;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

/**
 * Redis Lua로 먼저 거르고, 통과한 요청만 DB에 쓴다. DB 쪽은 조건부 UPDATE + UNIQUE를 그대로 둔다(최종 방어선).
 * 이 클래스에는 @Transactional이 없다. 있으면 Redis에서 거절될 요청까지 커넥션을 먼저 잡는다.
 */
@Service
class RedisLuaIssuer implements CouponIssuer {

    private static final Logger log = LoggerFactory.getLogger(RedisLuaIssuer.class);

    private final StringRedisTemplate redis;
    private final ConditionalIssuer db;
    private final RedisScript<Long> script =
            RedisScript.of(new ClassPathResource("scripts/issue-coupon.lua"), Long.class);

    RedisLuaIssuer(StringRedisTemplate redis, ConditionalIssuer db) {
        this.redis = redis;
        this.db = db;
    }

    /** 중괄호는 Redis Cluster 해시 태그다. 한 쿠폰의 두 키가 같은 슬롯에 놓여야 Lua 하나로 다룰 수 있다. */
    static String usersKey(long couponId) { return "coupon:{" + couponId + "}:users"; }
    static String totalKey(long couponId) { return "coupon:{" + couponId + "}:total"; }

    @Override public String name() { return "redis-lua"; }

    @Override
    public IssueResult issue(long couponId, long userId, long holdMs) {
        String user = String.valueOf(userId);
        Long verdict = redis.execute(script, List.of(usersKey(couponId), totalKey(couponId)), user);
        if (verdict == 1) return IssueResult.DUPLICATED;
        if (verdict == 2) return IssueResult.SOLD_OUT;
        if (verdict != 0) return IssueResult.FAILED;

        IssueResult result;
        try {
            result = db.issue(couponId, userId, holdMs);
        } catch (DuplicateKeyException e) {
            return IssueResult.DUPLICATED;   // DB에는 이미 있다. Redis 명단에 남겨 두는 것이 맞다
        } catch (RuntimeException e) {
            log.warn("DB 저장 실패 couponId={} userId={} : {}", couponId, userId, e.toString());
            result = IssueResult.FAILED;
        }
        if (result != IssueResult.SUCCESS) {
            // @Transactional은 Redis를 되돌리지 않는다. 직접 자리를 돌려준다.
            // 이 줄이 실패하거나 커밋 여부를 모를 때의 처리는 모듈 2에서 다룬다
            redis.opsForSet().remove(usersKey(couponId), user);
        }
        return result;
    }
}
