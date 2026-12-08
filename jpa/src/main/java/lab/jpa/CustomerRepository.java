// jpa/src/main/java/lab/jpa/CustomerRepository.java
package lab.jpa;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    // 컬렉션 fetch join + 페이징: SQL에 LIMIT이 없고 메모리에서 자른다(경고 HHH90003004)
    @Query(value = "select c from Customer c join fetch c.orders order by c.id",
           countQuery = "select count(c) from Customer c")
    Page<Customer> findPageWithOrders(Pageable pageable);
}
