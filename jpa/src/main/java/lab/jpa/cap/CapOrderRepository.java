// jpa/src/main/java/lab/jpa/cap/CapOrderRepository.java
package lab.jpa.cap;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CapOrderRepository extends JpaRepository<CapOrder, Long> {

    // C0 출발점: 엔티티 페이지. 화면에서 고객 이름을 꺼낼 때 고객마다 SELECT가 나간다(N+1)
    Page<CapOrder> findByStatus(String status, Pageable pageable);

    // C1·C2: 조인 + DTO 프로젝션. 정렬·OFFSET은 Pageable이 붙인다. count는 조인 없이 센다(customer_id NOT NULL FK)
    @Query(value = """
            select new lab.jpa.cap.CapOrderRow(o.id, o.createdAt, c.name, o.amount)
            from CapOrder o join o.customer c
            where o.status = :status""",
           countQuery = "select count(o) from CapOrder o where o.status = :status")
    Page<CapOrderRow> findRows(@Param("status") String status, Pageable pageable);

    // C3: keyset. 직전 페이지 마지막 행 (createdAt, id)보다 작은 행부터 size건. count 쿼리가 없다
    @Query("""
            select new lab.jpa.cap.CapOrderRow(o.id, o.createdAt, c.name, o.amount)
            from CapOrder o join o.customer c
            where o.status = :status and (o.createdAt, o.id) < (:createdAt, :id)
            order by o.createdAt desc, o.id desc
            limit :size""")
    List<CapOrderRow> findRowsAfter(@Param("status") String status, @Param("createdAt") OffsetDateTime createdAt,
                                    @Param("id") Long id, @Param("size") int size);

    // F1 실패 재현: 같은 조건을 OR로 풀어 쓴다. 인덱스 조건이 status에서 멈추고 나머지는 Filter가 된다
    @Query("""
            select new lab.jpa.cap.CapOrderRow(o.id, o.createdAt, c.name, o.amount)
            from CapOrder o join o.customer c
            where o.status = :status
              and (o.createdAt < :createdAt or (o.createdAt = :createdAt and o.id < :id))
            order by o.createdAt desc, o.id desc
            limit :size""")
    List<CapOrderRow> findRowsAfterOr(@Param("status") String status, @Param("createdAt") OffsetDateTime createdAt,
                                      @Param("id") Long id, @Param("size") int size);
}
