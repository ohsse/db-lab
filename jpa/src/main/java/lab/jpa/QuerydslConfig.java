// jpa/src/main/java/lab/jpa/QuerydslConfig.java
package lab.jpa;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QuerydslConfig {
    // 주입되는 EntityManager는 트랜잭션별 실제 EntityManager로 위임하는 공유 프록시다
    @Bean
    JPAQueryFactory jpaQueryFactory(EntityManager em) {
        return new JPAQueryFactory(em);
    }
}
