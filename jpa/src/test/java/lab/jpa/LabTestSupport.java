// jpa/src/test/java/lab/jpa/LabTestSupport.java
package lab.jpa;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** 시나리오마다 같은 데이터(고객 20명 × 주문 1건)에서 시작하고, 시드 SQL은 세지 않는다. */
abstract class LabTestSupport {
    @Autowired protected CustomerRepository customers;
    @Autowired protected OrderRepository orders;
    @Autowired protected QueryCounter counter;
    @Autowired protected TransactionTemplate tx;

    protected List<Long> orderIds;

    @BeforeEach
    void seed() {
        orderIds = tx.execute(s -> {
            orders.deleteAllInBatch();
            customers.deleteAllInBatch();
            List<Long> ids = new ArrayList<>();
            for (int i = 1; i <= 20; i++) {
                Customer c = customers.save(new Customer("customer-" + i));
                ids.add(orders.save(new Order(c, "NEW")).getId());
            }
            return ids;
        });
        counter.reset();
    }

    protected void report(String scenario) {
        System.out.println("[04] " + scenario + " : " + counter.summary());
    }
}
