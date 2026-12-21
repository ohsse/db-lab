// kafka/src/test/java/lab/command/outbox/RequesterTest.java
package lab.command.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/** 요청과 outbox 행이 함께 남거나 함께 사라지는지만 본다. Kafka는 쓰지 않는다. compose의 pg가 떠 있어야 한다. */
@SpringBootTest(properties = {"spring.kafka.listener.auto-startup=false", "PUBLISH=outbox", "OUTBOX_TOPIC=unused", "TO=0"})
@ActiveProfiles("request")
class RequesterTest {

    @Autowired Requester requester;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;

    @BeforeEach
    void reset() {
        new ResourceDatabasePopulator(new ClassPathResource("outbox-schema.sql")).execute(dataSource);
    }

    @Test
    void 커밋하면_요청과_보낼_메시지가_함께_남는다() {
        requester.place(1);
        assertThat(count("control_request")).isEqualTo(1);
        assertThat(count("outbox")).isEqualTo(1);
    }

    @Test
    void 롤백하면_요청도_보낼_메시지도_남지_않는다() {
        tx.executeWithoutResult(s -> {
            requester.place(1);
            s.setRollbackOnly();
        });
        assertThat(count("control_request")).isZero();
        assertThat(count("outbox")).isZero();
    }

    private int count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
    }
}
