// jpa/src/main/java/lab/jpa/cap/CapOrder.java
package lab.jpa.cap;

import jakarta.persistence.*;
import java.time.OffsetDateTime;

/** 07 캡스톤 주문. 목록 화면은 "결제 완료 주문을 최신순으로, 고객 이름과 함께" 보여 준다. */
@Entity
@Table(schema = "cap07", name = "orders")
public class CapOrder {
    @Id
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private CapCustomer customer;

    private String status;

    private OffsetDateTime createdAt;

    private int amount;

    protected CapOrder() {}

    public Long getId() { return id; }
    public CapCustomer getCustomer() { return customer; }
    public String getStatus() { return status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public int getAmount() { return amount; }
}
