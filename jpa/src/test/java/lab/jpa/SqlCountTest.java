// jpa/src/test/java/lab/jpa/SqlCountTest.java
package lab.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class SqlCountTest extends LabTestSupport {

    @Test
    void s1_nPlusOne() {
        tx.executeWithoutResult(s -> orders.findAll().forEach(o -> o.getCustomer().getName()));
        report("S1 N+1 (LAZY, 해법 없음)");
        assertThat(counter.count("select")).isEqualTo(21); // 1 + 고객 20
    }

    @Test
    void s1_fetchJoin() {
        tx.executeWithoutResult(s -> orders.findAllFetchCustomer().forEach(o -> o.getCustomer().getName()));
        report("S1 해법 1 fetch join");
        assertThat(counter.count("select")).isEqualTo(1);
    }

    @Test
    void s1_entityGraph() {
        tx.executeWithoutResult(s -> orders.findAllWithCustomerGraph().forEach(o -> o.getCustomer().getName()));
        report("S1 해법 2 @EntityGraph");
        assertThat(counter.count("select")).isEqualTo(1);
    }

    @Test
    void s2_collectionFetchJoinPaging(CapturedOutput output) {
        Page<Customer> page = tx.execute(s -> {
            Page<Customer> p = customers.findPageWithOrders(PageRequest.of(0, 5));
            p.forEach(c -> c.getOrders().size());
            return p;
        });
        report("S2 컬렉션 fetch join + 페이징");
        String firstSql = counter.all().get(0).sql().toLowerCase();
        System.out.println("[04] S2 첫 SQL: " + firstSql);
        assertThat(page.getContent()).hasSize(5);
        assertThat(firstSql).doesNotContain("limit").doesNotContain("fetch first").doesNotContain("offset");
        assertThat(output).contains("HHH90003004");
    }

    @Test
    void s3_bulkUpdateLeavesStaleCache() {
        Long id = orderIds.get(0);
        String seen = tx.execute(s -> {
            orders.findById(id).orElseThrow();          // select 1
            orders.updateAllStatus("CLOSED");          // update 1 (컨텍스트는 그대로)
            return orders.findById(id).orElseThrow().getStatus(); // 1차 캐시 → SQL 없음
        });
        report("S3 벌크 뒤 조회 (clear 없음) → " + seen);
        assertThat(seen).isEqualTo("NEW");
        assertThat(counter.total()).isEqualTo(2);
    }

    @Test
    void s3_bulkUpdateWithClear() {
        Long id = orderIds.get(0);
        String seen = tx.execute(s -> {
            orders.findById(id).orElseThrow();
            orders.updateAllStatusAndClear("CLOSED");
            return orders.findById(id).orElseThrow().getStatus(); // 컨텍스트가 비어 다시 SELECT
        });
        report("S3 벌크 뒤 조회 (clearAutomatically) → " + seen);
        assertThat(seen).isEqualTo("CLOSED");
        assertThat(counter.total()).isEqualTo(3);
    }

    @Test
    void s5_requiresNewHasItsOwnContext(@org.springframework.beans.factory.annotation.Autowired
                                        OrderServices.OrderCloser closer) {
        Long id = orderIds.get(0);
        String seen = tx.execute(s -> {
            Order before = orders.findById(id).orElseThrow(); // 바깥 컨텍스트에 올림
            closer.closeInNewTx(id);                           // 다른 컨텍스트에서 select + update, 커밋
            Order after = orders.findById(id).orElseThrow();   // 바깥 1차 캐시
            assertThat(after).isSameAs(before);
            return after.getStatus();
        });
        String committed = tx.execute(s -> orders.findById(id).orElseThrow().getStatus());
        report("S5 REQUIRES_NEW 뒤 바깥에서 본 값 → " + seen + ", 커밋된 값 → " + committed);
        assertThat(seen).isEqualTo("NEW");
        assertThat(committed).isEqualTo("CLOSED");
    }

    @Test
    void s5_selfInvocationIgnoresRequiresNew(@org.springframework.beans.factory.annotation.Autowired
                                             OrderServices.SelfInvoker invoker) {
        String name = invoker.outer();
        System.out.println("[04] S5 자기 호출 안쪽의 트랜잭션 이름 → " + name);
        assertThat(name).endsWith(".outer");
    }
}
