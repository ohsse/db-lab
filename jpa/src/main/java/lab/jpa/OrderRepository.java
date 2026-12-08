// jpa/src/main/java/lab/jpa/OrderRepository.java
package lab.jpa;

import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<Order, Long> {

    // 해법 1: fetch join
    @Query("select o from Order o join fetch o.customer")
    List<Order> findAllFetchCustomer();

    // 해법 2: @EntityGraph
    @EntityGraph(attributePaths = "customer")
    @Query("select o from Order o")
    List<Order> findAllWithCustomerGraph();

    // 벌크 연산: 영속성 컨텍스트를 건너뛴다(카드 6)
    @Modifying
    @Query("update Order o set o.status = :status")
    int updateAllStatus(@Param("status") String status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Order o set o.status = :status")
    int updateAllStatusAndClear(@Param("status") String status);
}
