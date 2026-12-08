// jpa/src/test/java/lab/jpa/IdStrategyTest.java
package lab.jpa;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.LongStream;
import lab.jpa.IdItems.AssignedItem;
import lab.jpa.IdItems.IdentityItem;
import lab.jpa.IdItems.PersistableItem;
import lab.jpa.IdItems.SeqItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

/** 100건 저장. hibernate.jdbc.batch_size = 50. */
@SpringBootTest
class IdStrategyTest {
    static final int N = 100;

    @Autowired IdentityItemRepository identity;
    @Autowired SeqItemRepository seq;
    @Autowired AssignedItemRepository assigned;
    @Autowired PersistableItemRepository persistable;
    @Autowired QueryCounter counter;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void clean() {
        tx.executeWithoutResult(s -> {
            identity.deleteAllInBatch(); seq.deleteAllInBatch();
            assigned.deleteAllInBatch(); persistable.deleteAllInBatch();
        });
        counter.reset();
    }

    private void report(String scenario) {
        System.out.println("[04] " + scenario + " : " + counter.summary());
    }

    @Test
    void s4_identity() {
        tx.executeWithoutResult(s -> LongStream.rangeClosed(1, N).forEach(i -> identity.save(new IdentityItem("i" + i))));
        report("S4 IDENTITY 100건");
        assertThat(counter.count("insert")).isEqualTo(N);
        assertThat(counter.batches()).isZero();
    }

    @Test
    void s4_sequence() {
        tx.executeWithoutResult(s -> LongStream.rangeClosed(1, N).forEach(i -> seq.save(new SeqItem("s" + i))));
        report("S4 SEQUENCE(allocationSize 50) 100건");
        assertThat(counter.batches()).isEqualTo(2);
        assertThat(counter.rowsInBatches()).isEqualTo(N);
    }

    @Test
    void s4_assignedId() {
        tx.executeWithoutResult(s -> LongStream.rangeClosed(1, N).forEach(i -> assigned.save(new AssignedItem(i, "a" + i))));
        report("S4 직접 할당 ID + save 100건");
        assertThat(counter.count("select")).isEqualTo(N); // merge의 사전 SELECT
        assertThat(counter.batches()).isEqualTo(2);
    }

    @Test
    void s4_persistable() {
        tx.executeWithoutResult(s -> LongStream.rangeClosed(1, N).forEach(i -> persistable.save(new PersistableItem(i, "p" + i))));
        report("S4 직접 할당 ID + Persistable 100건");
        assertThat(counter.count("select")).isZero();
        assertThat(counter.batches()).isEqualTo(2);
    }
}
