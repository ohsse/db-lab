// jpa/src/main/java/lab/jpa/cap/CapCustomer.java
package lab.jpa.cap;

import jakarta.persistence.*;

/** 07 캡스톤 고객. 행은 sql/07-seed.sql이 만든다(ID 직접 할당, 시퀀스 없음). */
@Entity
@Table(schema = "cap07", name = "customer")
public class CapCustomer {
    @Id
    private Long id;

    private String name;

    protected CapCustomer() {}

    public Long getId() { return id; }
    public String getName() { return name; }
}
