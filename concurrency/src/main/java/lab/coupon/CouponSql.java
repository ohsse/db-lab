// concurrency/src/main/java/lab/coupon/CouponSql.java
package lab.coupon;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** 발급 방식들이 함께 쓰는 SQL. 트랜잭션은 호출하는 쪽이 연다. */
@Component
class CouponSql {

    record Stock(int total, int issued) {
        boolean soldOut() { return issued >= total; }
    }

    private final JdbcClient jdbc;

    CouponSql(JdbcClient jdbc) { this.jdbc = jdbc; }

    Stock read(long couponId) {
        return jdbc.sql("SELECT total, issued FROM coupon WHERE id = ?").param(couponId)
                .query(Stock.class).single();
    }

    Stock readForUpdate(long couponId) {
        return jdbc.sql("SELECT total, issued FROM coupon WHERE id = ? FOR UPDATE").param(couponId)
                .query(Stock.class).single();
    }

    /** 애플리케이션이 계산한 값으로 덮어쓴다. 락 없이 쓰면 lost update가 난다. */
    void writeIssued(long couponId, int issued) {
        jdbc.sql("UPDATE coupon SET issued = ? WHERE id = ?").param(issued).param(couponId).update();
    }

    /** 확인과 증가를 한 문장으로 한다. @return false면 품절 */
    boolean increaseIfAvailable(long couponId) {
        return jdbc.sql("UPDATE coupon SET issued = issued + 1 WHERE id = ? AND issued < total")
                .param(couponId).update() == 1;
    }

    /** 이미 받은 사용자면 UNIQUE 위반으로 DuplicateKeyException이 난다. */
    void insertIssue(long couponId, long userId) {
        jdbc.sql("INSERT INTO coupon_issue (coupon_id, user_id) VALUES (?, ?)")
                .param(couponId).param(userId).update();
    }

    static void hold(long holdMs) {
        if (holdMs <= 0) return;
        try {
            Thread.sleep(holdMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
