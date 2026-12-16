// concurrency/src/main/java/lab/coupon/ReconcileController.java
package lab.coupon;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 쿠폰 1의 차이를 보고 맞춘다. 실습 전용이다. 운영에서는 인증이 있는 관리 도구나 스케줄러가 부른다. */
@RestController
class ReconcileController {

    private final Reconciler reconciler;

    ReconcileController(Reconciler reconciler) { this.reconciler = reconciler; }

    @GetMapping("/lab/diff")
    Map<String, Object> diff() { return summary(reconciler.diff(1)); }

    /** 고치기 전에 찾은 차이를 돌려준다. */
    @PostMapping("/lab/reconcile")
    Map<String, Object> reconcile(@RequestParam(defaultValue = "1000") long graceMs) {
        return summary(reconciler.reconcile(1, Duration.ofMillis(graceMs)));
    }

    private static Map<String, Object> summary(Reconciler.Diff d) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("onlyRedis", d.onlyRedis().size());
        r.put("onlyDb", d.onlyDb().size());
        r.put("gateOpen", d.gateOpen());
        return r;
    }
}
