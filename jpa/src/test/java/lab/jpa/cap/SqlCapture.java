// jpa/src/test/java/lab/jpa/cap/SqlCapture.java
package lab.jpa.cap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.proxy.ParameterSetOperation;
import net.ttddyy.dsproxy.support.ProxyDataSource;

/**
 * Hibernate가 실제로 보낸 SQL과 바인딩 값을 기록한다. 04의 QueryCounter는 그대로 두고,
 * QueryCounter가 감싼 ProxyDataSource의 리스너 체인에 하나를 더 건다.
 */
final class SqlCapture implements QueryExecutionListener {

    record Stmt(String sql, List<Object> params) {}

    private final List<Stmt> stmts = new CopyOnWriteArrayList<>();

    static SqlCapture attach(DataSource dataSource) {
        SqlCapture capture = new SqlCapture();
        ((ProxyDataSource) dataSource).getProxyConfig().getQueryListener().addListener(capture);
        return capture;
    }

    @Override public void beforeQuery(ExecutionInfo info, List<QueryInfo> queries) {}

    @Override
    public void afterQuery(ExecutionInfo info, List<QueryInfo> queries) {
        QueryInfo q = queries.get(0);
        List<Object> params = new ArrayList<>();
        if (!q.getParametersList().isEmpty()) {
            q.getParametersList().get(0).stream()
                    .sorted(Comparator.comparingInt(op -> (Integer) op.getArgs()[0]))
                    .forEach(op -> params.add(
                            ParameterSetOperation.isSetNullParameterOperation(op) ? null : op.getArgs()[1]));
        }
        stmts.add(new Stmt(q.getQuery(), params));
    }

    void clear() { stmts.clear(); }
    List<Stmt> all() { return List.copyOf(stmts); }
}
