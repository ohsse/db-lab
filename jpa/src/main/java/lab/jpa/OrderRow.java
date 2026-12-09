// jpa/src/main/java/lab/jpa/OrderRow.java
package lab.jpa;

/** 주문 목록 화면용 DTO. 엔티티가 아니므로 영속성 컨텍스트가 관리하지 않는다. */
public record OrderRow(Long orderId, String status, String customerName) {}
