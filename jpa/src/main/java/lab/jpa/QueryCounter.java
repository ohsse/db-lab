// jpa/src/main/java/lab/jpa/QueryCounter.java
package lab.jpa;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * DataSource를 감싸 JDBC 실행을 기록한다. 실행 1건 = DB로 보낸 문장 1번(배치는 1번에 여러 행).
 */
@Component
public class QueryCounter implements QueryExecutionListener, BeanPostProcessor {

    public record Exec(String sql, boolean batch, int batchSize) {
        String verb() { return sql.strip().split("\\s+")[0].toLowerCase(Locale.ROOT); }
    }

    private final List<Exec> execs = new CopyOnWriteArrayList<>();

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DataSource ds && !(bean instanceof net.ttddyy.dsproxy.support.ProxyDataSource)) {
            return ProxyDataSourceBuilder.create(ds).listener(this).build();
        }
        return bean;
    }

    @Override public void beforeQuery(ExecutionInfo info, List<QueryInfo> queries) {}

    @Override
    public void afterQuery(ExecutionInfo info, List<QueryInfo> queries) {
        execs.add(new Exec(queries.get(0).getQuery(), info.isBatch(), info.getBatchSize()));
    }

    public void reset() { execs.clear(); }
    public List<Exec> all() { return List.copyOf(execs); }
    public int total() { return execs.size(); }
    // select에서 시퀀스 호출(nextval)은 뺀다. 따로 센다
    public long count(String verb) {
        return execs.stream().filter(e -> e.verb().equals(verb) && !e.sql().contains("nextval")).count();
    }
    public long nextvals() { return execs.stream().filter(e -> e.sql().contains("nextval")).count(); }
    public long batches() { return execs.stream().filter(Exec::batch).count(); }
    public long rowsInBatches() { return execs.stream().filter(Exec::batch).mapToLong(Exec::batchSize).sum(); }

    public String summary() {
        return "실행 " + total() + " (select " + count("select") + ", insert " + count("insert")
                + ", update " + count("update") + ", nextval " + nextvals()
                + ", 배치 " + batches() + "회/" + rowsInBatches() + "행)";
    }
}
