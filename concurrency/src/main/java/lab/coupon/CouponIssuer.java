// concurrency/src/main/java/lab/coupon/CouponIssuer.java
package lab.coupon;

/** 발급 방식마다 하나씩 구현한다. 같은 부하에서 방식만 바꿔 끼우기 위한 인터페이스다. */
public interface CouponIssuer {

    /** URL 경로에 쓰는 방식 이름 */
    String name();

    /**
     * @param holdMs 쓰기를 마친 뒤 커밋하기 전에 멈추는 시간. 트랜잭션 안의 느린 작업(외부 호출 등)을 흉내 낸다. 0이면 멈추지 않는다
     */
    IssueResult issue(long couponId, long userId, long holdMs);
}
