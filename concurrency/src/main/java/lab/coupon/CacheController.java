// concurrency/src/main/java/lab/coupon/CacheController.java
package lab.coupon;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 쿠폰 1의 상세 조회와 실험 준비. 실습 전용이다. */
@RestController
class CacheController {

    private final Map<String, CacheReader> readers;
    private final CouponDetailSql sql;

    CacheController(List<CacheReader> readers, CouponDetailSql sql) {
        this.readers = readers.stream().collect(Collectors.toMap(CacheReader::name, Function.identity()));
        this.sql = sql;
    }

    @GetMapping("/cache/{reader}")
    int read(@PathVariable String reader, @RequestParam(defaultValue = "60000") long ttlMs,
             @RequestParam(defaultValue = "200") long costMs) {
        return find(reader).read(1, Duration.ofMillis(ttlMs), costMs);
    }

    /** 캐시를 방금 만료된 상태로 만들고 DB 조회 수를 0으로 돌린다. /lab/reset 뒤에 부른다. */
    @PostMapping("/cache/{reader}/expire")
    void expire(@PathVariable String reader) {
        find(reader).expire(1, 100);
        sql.resetLoads();
    }

    @GetMapping("/cache/loads")
    Map<String, Integer> loads() { return Map.of("dbLoads", sql.loads()); }

    private CacheReader find(String name) {
        CacheReader reader = readers.get(name);
        if (reader == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "없는 방식: " + name);
        return reader;
    }
}
