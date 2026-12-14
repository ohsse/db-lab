// jpa/src/test/java/lab/jpa/cap/PlanProbe.java
package lab.jpa.cap;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;

/** 기록한 SQL을 같은 바인딩 값으로 EXPLAIN (ANALYZE, BUFFERS) 한다. 수치는 시간이 아니라 Buffers 합계다. */
final class PlanProbe {

    record Plan(List<String> lines) {
        /** 맨 위 노드의 첫 Buffers 줄(자식 노드 몫을 포함한 누계)의 shared hit + read. 없으면 0 */
        long buffers() {
            for (String line : lines) {
                if (line.strip().startsWith("Planning")) break;
                if (line.contains("Buffers:")) return sum(line, "hit") + sum(line, "read");
            }
            return 0;
        }

        private static long sum(String line, String key) {
            Matcher m = Pattern.compile("shared [^,]*?\\b" + key + "=(\\d+)").matcher(line);
            return m.find() ? Long.parseLong(m.group(1)) : 0;
        }
    }

    private final JdbcTemplate jdbc;

    PlanProbe(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Plan explain(SqlCapture.Stmt stmt) {
        String sql = "EXPLAIN (ANALYZE, BUFFERS, COSTS OFF, TIMING OFF, SUMMARY OFF) " + stmt.sql();
        List<String> lines = jdbc.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql);
            for (int i = 0; i < stmt.params().size(); i++) ps.setObject(i + 1, stmt.params().get(i));
            return ps;
        }, (rs, n) -> rs.getString(1));
        return new Plan(lines);
    }
}
