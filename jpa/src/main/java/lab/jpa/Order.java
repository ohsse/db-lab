// jpa/src/main/java/lab/jpa/Order.java
package lab.jpa;

import jakarta.persistence.*;

@Entity
@Table(name = "orders")
public class Order {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;

    // JPA 기본값은 EAGER. N+1을 보이려고 LAZY로 둔다(카드 5)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    private String status;

    protected Order() {}

    public Order(Customer customer, String status) {
        this.customer = customer;
        this.status = status;
        customer.getOrders().add(this);
    }

    public Long getId() { return id; }
    public Customer getCustomer() { return customer; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
