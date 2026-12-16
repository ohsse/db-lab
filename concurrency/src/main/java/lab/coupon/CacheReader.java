// concurrency/src/main/java/lab/coupon/CacheReader.java
package lab.coupon;

import java.time.Duration;

/** 캐시가 비었을 때 누가 DB에 가는지를 방식마다 다르게 정한다. */
interface CacheReader {

    String name();

    /** @param costMs DB 조회에 걸리는 시간(실험용) */
    int read(long couponId, Duration ttl, long costMs);

    /** 실험 준비. 값을 넣어 두되 방금 만료된 상태로 만든다. */
    void expire(long couponId, int total);
}
