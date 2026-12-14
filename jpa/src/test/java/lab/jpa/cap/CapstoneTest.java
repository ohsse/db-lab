// jpa/src/test/java/lab/jpa/cap/CapstoneTest.java
package lab.jpa.cap;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Supplier;
import javax.sql.DataSource;
import lab.jpa.QueryCounter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 느린 주문 목록 API를 원인 순서대로 고친다. 단계마다 SQL 수(QueryCounter)와 Buffers(PlanProbe)를 남긴다.
 * C0 출발점 → C1 N+1 제거 → C2 인덱스 → C3 keyset, F1은 실패 재현. 깊은 페이지는 5000쪽(OFFSET 100000)이다.
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.MethodName.class)
class CapstoneTest {
    static final int SIZE = 20;
    static final int DEEP_PAGE = 5000;
    static final Sort LATEST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    @Autowired CapOrderRepository orders;
    @Autowired QueryCounter counter;
    @Autowired TransactionTemplate tx;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    SqlCapture capture;
    PlanProbe probe;

    @BeforeAll
    void seed() throws Exception {
        try (Connection con = dataSource.getConnection()) {
            con.setAutoCommit(true); // VACUUM은 트랜잭션 안에서 못 돈다
            ScriptUtils.executeSqlScript(con, new FileSystemResource("../sql/07-seed.sql"));
        }
        capture = SqlCapture.attach(dataSource);
        probe = new PlanProbe(jdbc);
    }

    void useIndex(boolean on) {
        jdbc.execute(on
                ? "CREATE INDEX IF NOT EXISTS idx_orders_status_created_id ON cap07.orders (status, created_at, id)"
                : "DROP INDEX IF EXISTS cap07.idx_orders_status_created_id");
    }

    static Pageable page(int n) { return PageRequest.of(n, SIZE, LATEST); }

    /** 한 번의 API 호출을 트랜잭션 하나로 돌리고, 보낸 SQL을 모두 EXPLAIN 해 요약을 찍는다. */
    <T> T call(String scenario, Supplier<T> api) {
        counter.reset();
        capture.clear();
        T result = tx.execute(s -> api.get());
        String summary = counter.summary();
        List<SqlCapture.Stmt> sent = capture.all();
        long total = 0;
        for (int i = 0; i < sent.size(); i++) {
            PlanProbe.Plan plan = probe.explain(sent.get(i));
            total += plan.buffers();
            if (i < 2) { // 목록 쿼리와 count 쿼리는 계획 전체를 찍는다. N+1 쿼리는 합계에만 넣는다
                System.out.println("[07] " + scenario + " #" + (i + 1) + " Buffers " + plan.buffers());
                System.out.println("[07]   SQL: " + sent.get(i).sql());
                plan.lines().forEach(l -> System.out.println("[07]   " + l));
            }
        }
        System.out.println("[07] " + scenario + " : " + summary + " · Buffers 합 " + total);
        return result;
    }

    @Test
    void c0_entityPage_nPlusOne() {
        useIndex(false);
        List<String> names = call("C0 엔티티 페이지 · 인덱스 없음 · 5000쪽",
                () -> orders.findByStatus("PAID", page(DEEP_PAGE)).map(o -> o.getCustomer().getName()).getContent());
        assertThat(names).hasSize(SIZE);
        assertThat(counter.count("select")).isEqualTo(22); // 목록 1 + count 1 + 고객 20
    }

    @Test
    void c1_dtoPage_noIndex() {
        useIndex(false);
        var rows = call("C1 DTO 조인 · 인덱스 없음 · 5000쪽", () -> orders.findRows("PAID", page(DEEP_PAGE)).getContent());
        assertThat(rows).hasSize(SIZE);
        assertThat(counter.count("select")).isEqualTo(2);
    }

    @Test
    void c2a_dtoPage_index_firstPage() {
        useIndex(true);
        var rows = call("C2a DTO 조인 · 인덱스 · 0쪽", () -> orders.findRows("PAID", page(0)).getContent());
        assertThat(rows).hasSize(SIZE);
        assertThat(counter.count("select")).isEqualTo(2);
    }

    @Test
    void c2b_dtoPage_index_deepPage() {
        useIndex(true);
        var rows = call("C2b DTO 조인 · 인덱스 · 5000쪽", () -> orders.findRows("PAID", page(DEEP_PAGE)).getContent());
        assertThat(rows).hasSize(SIZE);
        assertThat(counter.count("select")).isEqualTo(2);
    }

    /** 커서 = 4999쪽의 마지막 행. 실제 API는 직전 응답의 마지막 행 값을 받는다 */
    record Cursor(OffsetDateTime createdAt, Long id) {}

    Cursor cursorBeforeDeepPage() {
        return jdbc.queryForObject("""
                SELECT created_at, id FROM cap07.orders WHERE status = 'PAID'
                ORDER BY created_at DESC, id DESC OFFSET ? LIMIT 1""",
                (rs, n) -> new Cursor(rs.getObject("created_at", OffsetDateTime.class), rs.getLong("id")),
                DEEP_PAGE * SIZE - 1);
    }

    List<Long> idsByOffset() {
        return tx.execute(s -> orders.findRows("PAID", page(DEEP_PAGE)).getContent())
                .stream().map(CapOrderRow::orderId).toList();
    }

    @Test
    void c3_keyset_deepCursor() {
        useIndex(true);
        Cursor cur = cursorBeforeDeepPage();
        var rows = call("C3 keyset · 인덱스 · 5000쪽에 해당하는 커서",
                () -> orders.findRowsAfter("PAID", cur.createdAt(), cur.id(), SIZE));
        assertThat(counter.count("select")).isEqualTo(1);
        // 같은 20건인가: OFFSET 방식 결과와 주문 id 목록이 같아야 한다
        assertThat(rows).extracting(CapOrderRow::orderId).containsExactlyElementsOf(idsByOffset());
    }

    @Test
    void f1_keysetWrittenWithOr() {
        useIndex(true);
        Cursor cur = cursorBeforeDeepPage();
        var rows = call("F1 keyset을 OR로 풀어 씀 · 인덱스 · 같은 커서",
                () -> orders.findRowsAfterOr("PAID", cur.createdAt(), cur.id(), SIZE));
        assertThat(counter.count("select")).isEqualTo(1);
        // 결과는 C3와 같다. 다른 것은 읽은 양이다
        assertThat(rows).extracting(CapOrderRow::orderId).containsExactlyElementsOf(idsByOffset());
    }
}
