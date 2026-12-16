// concurrency/src/main/java/lab/coupon/CouponDetailSql.java
package lab.coupon;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 캐시 뒤의 원본. DB 조회 수를 직접 센다. */
@Component
class CouponDetailSql {

    private final JdbcClient jdbc;
    private final AtomicInteger loads = new AtomicInteger();

    CouponDetailSql(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** @param costMs 무거운 조회를 흉내 내는 시간. 그동안 커넥션을 쥐고 있다 */
    int load(long couponId, long costMs) {
        loads.incrementAndGet();
        return jdbc.sql("SELECT total FROM coupon, pg_sleep(?) WHERE id = ?")
                .param(costMs / 1000.0).param(couponId).query(Integer.class).single();
    }

    void changeTotal(long couponId, int total) {
        jdbc.sql("UPDATE coupon SET total = ? WHERE id = ?").param(total).param(couponId).update();
    }

    int loads() { return loads.get(); }

    void resetLoads() { loads.set(0); }
}
