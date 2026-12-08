// jpa/src/main/java/lab/jpa/PersistableItemRepository.java
package lab.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PersistableItemRepository extends JpaRepository<IdItems.PersistableItem, Long> {}
