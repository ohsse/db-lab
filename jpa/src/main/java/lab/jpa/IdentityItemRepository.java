// jpa/src/main/java/lab/jpa/IdentityItemRepository.java
package lab.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IdentityItemRepository extends JpaRepository<IdItems.IdentityItem, Long> {}
