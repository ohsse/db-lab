// jpa/src/main/java/lab/jpa/AssignedItemRepository.java
package lab.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AssignedItemRepository extends JpaRepository<IdItems.AssignedItem, Long> {}
