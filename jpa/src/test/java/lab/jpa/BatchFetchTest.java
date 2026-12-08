// jpa/src/test/java/lab/jpa/BatchFetchTest.java
package lab.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.annotation.DirtiesContext;

/** 해법 3: batch fetch. SessionFactory 설정이라 별도 컨텍스트로 띄운다. */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.default_batch_fetch_size=100")
@DirtiesContext
class BatchFetchTest extends LabTestSupport {

    @Test
    void s1_batchFetch() {
        tx.executeWithoutResult(s -> orders.findAll().forEach(o -> o.getCustomer().getName()));
        report("S1 해법 3 batch fetch(100)");
        assertThat(counter.count("select")).isEqualTo(2); // 주문 1 + 고객 IN 1
    }

    @Test
    void s2_pageRootThenBatchFetch() {
        tx.executeWithoutResult(s -> customers.findAll(PageRequest.of(0, 5, Sort.by("id")))
                .forEach(c -> c.getOrders().size()));
        report("S2 해법: 루트만 페이징 + batch fetch");
        String firstSql = counter.all().get(0).sql().toLowerCase();
        System.out.println("[04] S2 해법 첫 SQL: " + firstSql);
        assertThat(firstSql).containsAnyOf("limit", "fetch first", "offset");
        assertThat(counter.count("select")).isEqualTo(3); // 고객 페이지 1 + count 1 + 주문 IN 1
    }
}
