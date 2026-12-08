// jpa/src/main/java/lab/jpa/Customer.java
package lab.jpa;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

@Entity
public class Customer {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;

    private String name;

    @OneToMany(mappedBy = "customer")
    private List<Order> orders = new ArrayList<>();

    protected Customer() {}

    public Customer(String name) { this.name = name; }

    public Long getId() { return id; }
    public String getName() { return name; }
    public List<Order> getOrders() { return orders; }
}
