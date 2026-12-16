// concurrency/src/main/java/lab/coupon/NaiveIssuer.java
package lab.coupon;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 락 없이 읽고 → 확인하고 → 계산한 값을 쓴다. 초과 발급을 재현하려고 일부러 틀리게 둔 구현이다. */
@Service
class NaiveIssuer implements CouponIssuer {

    private final CouponSql sql;

    NaiveIssuer(CouponSql sql) { this.sql = sql; }

    @Override public String name() { return "naive"; }

    @Override
    @Transactional
    public IssueResult issue(long couponId, long userId, long holdMs) {
        CouponSql.Stock stock = sql.read(couponId);      // 여러 요청이 같은 issued를 읽는다
        if (stock.soldOut()) return IssueResult.SOLD_OUT;
        sql.insertIssue(couponId, userId);
        sql.writeIssued(couponId, stock.issued() + 1);   // 남이 올린 값을 덮어쓴다
        CouponSql.hold(holdMs);
        return IssueResult.SUCCESS;
    }
}
