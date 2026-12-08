// jpa/src/main/java/lab/jpa/SeqItemRepository.java
package lab.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SeqItemRepository extends JpaRepository<IdItems.SeqItem, Long> {}
