// jpa/src/test/java/lab/jpa/ProjectionTest.java
package lab.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** S6: QueryDSL DTO 프로젝션. N+1이 생기지 않는 이유와, 엔티티가 아니라서 생기는 한계를 잰다. */
@SpringBootTest
class ProjectionTest extends LabTestSupport {
    @Autowired OrderQueries queries;

    @Test
    void s6a_projectionWithJoin() {
        List<OrderRow> rows = tx.execute(s -> queries.findRows());
        report("S6a QueryDSL DTO 프로젝션 (join)");
        String sql = counter.all().get(0).sql().toLowerCase();
        System.out.println("[04] S6a SQL: " + sql);
        assertThat(rows).hasSize(20).allMatch(r -> r.customerName().startsWith("customer-"));
        assertThat(counter.count("select")).isEqualTo(1);
    }

    @Test
    void s6b_projectionIsNotManaged() {
        Long id = orderIds.get(0);
        tx.executeWithoutResult(s -> {
            queries.findRows();                 // select 1 (DTO만 만든다)
            orders.findById(id).orElseThrow();  // 컨텍스트에 엔티티가 없어 다시 SELECT
        });
        report("S6b 프로젝션 뒤 findById");
        assertThat(counter.count("select")).isEqualTo(2);
    }

    @Test
    void s6b_fetchJoinIsManaged() {
        Long id = orderIds.get(0);
        tx.executeWithoutResult(s -> {
            orders.findAllFetchCustomer();      // select 1 (엔티티가 컨텍스트에 올라간다)
            orders.findById(id).orElseThrow();  // 1차 캐시 → SQL 없음
        });
        report("S6b 비교: fetch join 뒤 findById");
        assertThat(counter.count("select")).isEqualTo(1);
    }

    @Test
    void s6c_projectionImplicitJoin() {
        List<OrderRow> rows = tx.execute(s -> queries.findRowsImplicitJoin());
        report("S6c QueryDSL DTO 프로젝션 (암묵 조인)");
        String sql = counter.all().get(0).sql().toLowerCase();
        System.out.println("[04] S6c SQL: " + sql);
        assertThat(rows).hasSize(20);
        assertThat(counter.count("select")).isEqualTo(1);
    }
}
