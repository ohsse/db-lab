// concurrency/src/main/java/lab/coupon/LateWriter.java
package lab.coupon;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 락을 쥐고 읽은 값(seen)으로 나중에 쓰는 세 가지 방법. 락이 만료된 뒤의 늦은 쓰기가 어떻게 되는지 비교한다. */
@Component
class LateWriter {

    private final CouponSql sql;
    private final JdbcClient jdbc;

    LateWriter(CouponSql sql, JdbcClient jdbc) {
        this.sql = sql;
        this.jdbc = jdbc;
    }

    /** 저장소가 아무것도 확인하지 않는다. */
    @Transactional
    public boolean overwrite(long couponId, long userId, CouponSql.Stock seen) {
        if (seen.soldOut()) return false;
        sql.insertIssue(couponId, userId);
        sql.writeIssued(couponId, seen.issued() + 1);
        return true;
    }

    /** 이미 본 것보다 큰 토큰의 쓰기만 받는다. 필요한 테이블은 fence.sql에 있다. */
    @Transactional
    public boolean fenced(long couponId, long userId, CouponSql.Stock seen, long token) {
        int accepted = jdbc.sql("""
                INSERT INTO coupon_fence (coupon_id, last_token) VALUES (?, ?)
                ON CONFLICT (coupon_id) DO UPDATE SET last_token = excluded.last_token
                WHERE coupon_fence.last_token < excluded.last_token""").param(couponId).param(token).update();
        return accepted == 1 && overwrite(couponId, userId, seen);
    }

    /** 읽어 둔 값을 믿지 않고, 쓰는 순간에 DB가 재고를 다시 확인한다. */
    @Transactional
    public boolean conditional(long couponId, long userId) {
        if (!sql.increaseIfAvailable(couponId)) return false;
        sql.insertIssue(couponId, userId);
        return true;
    }
}
