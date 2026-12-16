// concurrency/src/main/java/lab/coupon/PessimisticIssuer.java
package lab.coupon;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 비관적 락. 품절 요청까지 모두 행 락을 얻은 뒤에야 품절인 줄 안다. */
@Service
class PessimisticIssuer implements CouponIssuer {

    private final CouponSql sql;

    PessimisticIssuer(CouponSql sql) { this.sql = sql; }

    @Override public String name() { return "pessimistic"; }

    @Override
    @Transactional
    public IssueResult issue(long couponId, long userId, long holdMs) {
        CouponSql.Stock stock = sql.readForUpdate(couponId);   // 락은 커밋·롤백 때 풀린다
        if (stock.soldOut()) return IssueResult.SOLD_OUT;
        sql.insertIssue(couponId, userId);
        sql.writeIssued(couponId, stock.issued() + 1);
        CouponSql.hold(holdMs);
        return IssueResult.SUCCESS;
    }
}
