// concurrency/src/main/java/lab/coupon/CouponController.java
package lab.coupon;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 200 발급 · 409 품절이나 중복 · 503 처리 실패(커넥션 획득 타임아웃 등) */
@RestController
class CouponController {

    private final Map<String, CouponIssuer> issuers;

    CouponController(List<CouponIssuer> issuers) {
        this.issuers = issuers.stream().collect(Collectors.toMap(CouponIssuer::name, Function.identity()));
    }

    @PostMapping("/coupons/{couponId}/issue/{strategy}")
    ResponseEntity<IssueResult> issue(@PathVariable long couponId, @PathVariable String strategy,
                                      @RequestParam long userId,
                                      @RequestParam(defaultValue = "0") long holdMs) {
        return respond(issuers.get(strategy).issue(couponId, userId, holdMs));
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<IssueResult> duplicated() { return respond(IssueResult.DUPLICATED); }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<IssueResult> failed() { return respond(IssueResult.FAILED); }

    private static ResponseEntity<IssueResult> respond(IssueResult result) {
        int status = switch (result) {
            case SUCCESS -> 200;
            case SOLD_OUT, DUPLICATED -> 409;
            case FAILED -> 503;
        };
        return ResponseEntity.status(status).body(result);
    }
}
