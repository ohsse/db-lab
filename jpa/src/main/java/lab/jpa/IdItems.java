// jpa/src/main/java/lab/jpa/IdItems.java
package lab.jpa;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

/** ID 전략 비교용 엔티티 네 개(카드 4). 저장소는 최상위 파일 네 개(*ItemRepository.java)다. Spring Data는 중첩 인터페이스를 저장소로 찾지 않는다. */
public final class IdItems {
    private IdItems() {}

    @Entity
    @Table(name = "identity_item")
    public static class IdentityItem {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String name;
        protected IdentityItem() {}
        public IdentityItem(String name) { this.name = name; }
    }

    @Entity
    @Table(name = "seq_item")
    public static class SeqItem {
        // allocationSize 기본값 50. 시퀀스 INCREMENT BY도 50으로 만들어진다
        @Id @GeneratedValue(strategy = GenerationType.SEQUENCE)
        private Long id;
        private String name;
        protected SeqItem() {}
        public SeqItem(String name) { this.name = name; }
    }

    @Entity
    @Table(name = "assigned_item")
    public static class AssignedItem {
        @Id
        private Long id;
        private String name;
        protected AssignedItem() {}
        public AssignedItem(Long id, String name) { this.id = id; this.name = name; }
    }

    /** ID를 직접 넣지만 isNew를 스스로 알려 merge(사전 SELECT)를 피한다. */
    @Entity
    @Table(name = "persistable_item")
    public static class PersistableItem implements Persistable<Long> {
        @Id
        private Long id;
        private String name;
        @Transient
        private boolean isNew = true;
        protected PersistableItem() {}
        public PersistableItem(Long id, String name) { this.id = id; this.name = name; }
        @Override public Long getId() { return id; }
        @Override public boolean isNew() { return isNew; }
        @PostLoad @PostPersist
        void markNotNew() { this.isNew = false; }
    }
}
