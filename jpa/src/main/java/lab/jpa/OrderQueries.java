// jpa/src/main/java/lab/jpa/OrderQueries.java
package lab.jpa;

import static lab.jpa.QCustomer.customer;
import static lab.jpa.QOrder.order;

import com.querydsl.core.types.Projections;
import com.querydsl.jpa.impl.JPAQueryFactory;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class OrderQueries {
    private final JPAQueryFactory query;

    public OrderQueries(JPAQueryFactory query) { this.query = query; }

    // S6a: 명시적 join + 생성자 프로젝션. 필요한 컬럼 3개만 SELECT 한다
    public List<OrderRow> findRows() {
        return query
                .select(Projections.constructor(OrderRow.class, order.id, order.status, customer.name))
                .from(order)
                .join(order.customer, customer)
                .fetch();
    }

    // S6c: join 없이 경로(order.customer.name)만 쓴다. Hibernate가 암묵 조인을 만든다
    public List<OrderRow> findRowsImplicitJoin() {
        return query
                .select(Projections.constructor(OrderRow.class, order.id, order.status, order.customer.name))
                .from(order)
                .fetch();
    }
}
