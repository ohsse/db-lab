// concurrency/src/main/java/lab/coupon/ConditionalIssuer.java
package lab.coupon;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 조건부 UPDATE. 성공하면 이쪽도 커밋까지 행 락을 쥔다. */
@Service
class ConditionalIssuer implements CouponIssuer {

    private final CouponSql sql;

    ConditionalIssuer(CouponSql sql) { this.sql = sql; }

    @Override public String name() { return "conditional"; }

    @Override
    @Transactional
    public IssueResult issue(long couponId, long userId, long holdMs) {
        if (!sql.increaseIfAvailable(couponId)) return IssueResult.SOLD_OUT;
        sql.insertIssue(couponId, userId);   // 중복이면 예외 → 롤백으로 증가분도 되돌아간다
        CouponSql.hold(holdMs);
        return IssueResult.SUCCESS;
    }
}
