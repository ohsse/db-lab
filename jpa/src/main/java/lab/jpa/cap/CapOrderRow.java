// jpa/src/main/java/lab/jpa/cap/CapOrderRow.java
package lab.jpa.cap;

import java.time.OffsetDateTime;

/** 주문 목록 API 한 행. 화면에 필요한 컬럼만 담는다. */
public record CapOrderRow(Long orderId, OffsetDateTime createdAt, String customerName, int amount) {}
