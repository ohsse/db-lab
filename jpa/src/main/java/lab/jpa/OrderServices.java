// jpa/src/main/java/lab/jpa/OrderServices.java
package lab.jpa;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 트랜잭션 경계 비교용 서비스(카드 7). */
public final class OrderServices {
    private OrderServices() {}

    @Service
    public static class OrderCloser {
        private final OrderRepository orders;
        public OrderCloser(OrderRepository orders) { this.orders = orders; }

        // 새 물리 트랜잭션 + 새 영속성 컨텍스트. 여기서 커밋된다
        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void closeInNewTx(Long orderId) {
            orders.findById(orderId).orElseThrow().setStatus("CLOSED");
        }
    }

    @Service
    public static class SelfInvoker {
        @Transactional
        public String outer() {
            return this.innerRequiresNew(); // 프록시를 거치지 않는다
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public String innerRequiresNew() {
            // 프록시를 거쳤다면 이 메서드 이름이, 아니면 outer의 이름이 나온다
            return TransactionSynchronizationManager.getCurrentTransactionName();
        }
    }
}
