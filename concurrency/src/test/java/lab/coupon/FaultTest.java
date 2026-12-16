// concurrency/src/test/java/lab/coupon/FaultTest.java
package lab.coupon;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.jdbc.Sql;

/** 장애를 한 지점에만 넣고 Redis와 DB가 몇 건 어긋나는지 센다. 요청을 하나씩 보내므로 건수가 매번 같다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Sql("/fence.sql")
class FaultTest {

    private static final Duration GRACE = Duration.ofMillis(50);
    private static final String LOCK = RedisLock.lockKey(1);

    @Autowired LabController lab;
    @Autowired RedisLuaIssuer issuer;
    @Autowired Reconciler reconciler;
    @Autowired RedisLock lock;
    @Autowired LateWriter writer;
    @Autowired CouponSql sql;
    @Autowired StringRedisTemplate redis;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    @AfterEach
    void 장애를_걷어낸다() throws Exception {
        redisCommand("ACL", "SETUSER", "default", "+srem");
        jdbc.sql("DROP TRIGGER IF EXISTS lab_fault ON coupon_issue").update();
        lab.reset(100, 1);
    }

    // ---------- 락 만료 ----------

    @Test
    void L1_락이_만료되면_마지막_한_장이_두_번_나간다() throws Exception {
        lab.reset(1, 1);
        Overlap o = overlap();
        boolean b = writer.overwrite(1, 2, o.bSeen);
        boolean a = writer.overwrite(1, 1, o.aSeen);   // 늦게 깨어난 A
        printRows("L1 확인 없는 쓰기", "B 쓰기 " + b + " · A 늦은 쓰기 " + a);
        assertThat(rows()).isEqualTo(2);
        assertThat(counter()).isEqualTo(1);
    }

    @Test
    void L2_펜싱_토큰이_늦은_쓰기를_거절한다() throws Exception {
        lab.reset(1, 1);
        Overlap o = overlap();
        boolean b = writer.fenced(1, 2, o.bSeen, o.b.token());
        boolean a = writer.fenced(1, 1, o.aSeen, o.a.token());
        printRows("L2 펜싱 토큰", "B(토큰 " + o.b.token() + ") " + b + " · A(토큰 " + o.a.token() + ") 늦은 쓰기 " + a);
        assertThat(a).isFalse();
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void L3_DB_조건이_늦은_쓰기를_거절한다() throws Exception {
        lab.reset(1, 1);
        overlap();
        boolean b = writer.conditional(1, 2);
        boolean a = writer.conditional(1, 1);
        printRows("L3 조건부 UPDATE", "B 쓰기 " + b + " · A 늦은 쓰기 " + a);
        assertThat(a).isFalse();
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void L4_펜싱_토큰도_읽고_쓰는_사이의_끼어들기는_못_막는다() throws Exception {
        lab.reset(1, 1);
        Overlap o = overlap();                                       // B는 A가 쓰기 전에 이미 읽었다
        boolean a = writer.fenced(1, 1, o.aSeen, o.a.token());       // 이번에는 A가 먼저 쓴다
        boolean b = writer.fenced(1, 2, o.bSeen, o.b.token());       // 토큰이 더 크니 통과한다
        printRows("L4 펜싱 토큰, A가 먼저", "A(토큰 " + o.a.token() + ") " + a + " · B(토큰 " + o.b.token() + ") " + b);
        assertThat(rows()).isEqualTo(2);
    }

    @Test
    void L5_남의_락을_지우지_않는다() throws Exception {
        Overlap o = overlap();
        boolean released = lock.release(o.a);
        boolean stillHeld = Boolean.TRUE.equals(redis.hasKey(LOCK));
        redis.delete(LOCK);                                          // 주인을 확인하지 않는 DEL
        boolean afterDel = Boolean.TRUE.equals(redis.hasKey(LOCK));
        System.out.printf("[04] L5 A의 늦은 해제 : 값 확인 → 해제 %s, B의 락 %s / 그냥 DEL → B의 락 %s%n",
                released, stillHeld ? "남음" : "사라짐", afterDel ? "남음" : "사라짐");
        assertThat(released).isFalse();
        assertThat(stillHeld).isTrue();
        assertThat(afterDel).isFalse();
    }

    // ---------- Redis와 DB가 어긋날 때 (redis-lua 방식) ----------

    @Test
    void D1_DB가_실패하면_자리를_돌려준다() {
        failInsertForEveryTenthUser();
        print("D1 DB 예외 10건", issue(1, 100));
        assertDiff(0, 0);
        assertThat(rows()).isEqualTo(90);
    }

    @Test
    void D2_보상까지_실패하면_자리가_샌다() {
        failInsertForEveryTenthUser();
        redisCommand("ACL", "SETUSER", "default", "-srem");          // 자리 반환(SREM)만 막는다
        print("D2-1 DB 예외 10건 + 보상 실패", issue(1, 100));
        assertDiff(10, 0);

        jdbc.sql("DROP TRIGGER lab_fault ON coupon_issue").update();
        redisCommand("ACL", "SETUSER", "default", "+srem");          // 장애는 끝났다
        print("D2-2 장애가 끝난 뒤 새 사용자 20명", issue(101, 120));
        assertThat(rows()).isEqualTo(90);                            // 10장이 남았는데 품절이다
        Map<IssueResult, Integer> retried = issue(LongStream.rangeClosed(1, 10).map(i -> i * 10));
        print("D2-3 실패했던 10명이 재시도", retried);
        assertThat(retried).containsOnlyKeys(IssueResult.DUPLICATED);   // 쿠폰이 없는데 "이미 받았다"고 답한다

        healed("D2-4");
        print("D2-5 대사 뒤 새 사용자 20명", issue(121, 140));
        assertDiff(0, 0);
        assertThat(rows()).isEqualTo(100);
    }

    @Test
    void D3_Redis_타임아웃은_실패가_아니라_모름이다() throws Exception {
        redisCommand("CLIENT", "PAUSE", "3000", "ALL");              // 앱의 Redis 타임아웃(2초)보다 길다
        String seen;
        try {
            seen = issuer.issue(1, 1, 0).name();
        } catch (QueryTimeoutException e) {
            seen = "QueryTimeoutException";
        }
        Thread.sleep(1500);                                          // 멈춤이 풀리면 밀린 스크립트가 실행된다
        print("D3-1 Redis 응답 타임아웃", seen);
        assertThat(seen).isEqualTo("QueryTimeoutException");
        assertDiff(1, 0);
        healed("D3-2");
        assertDiff(0, 0);
    }

    @Test
    void D4_Redis를_비우면_문을_닫고_대사가_연다() {
        issue(1, 60);
        redis.execute((RedisCallback<Void>) c -> { c.serverCommands().flushDb(); return null; });
        print("D4-1 60명 발급 뒤 FLUSHDB, 새 사용자 40명", issue(61, 100));
        assertDiff(0, 60);
        healed("D4-2");
        print("D4-3 대사 뒤 새 사용자 100명", issue(101, 200));
        assertDiff(0, 0);
        assertThat(rows()).isEqualTo(100);
    }

    @Test
    void D5_명단만_사라지면_DB가_막는다() {
        issue(1, 60);
        redis.delete(RedisLuaIssuer.usersKey(1));                    // 총수량 키는 남아 있어 문은 열려 있다
        print("D5-1 명단만 삭제, 새 사용자 100명", issue(61, 160));
        assertThat(rows()).isEqualTo(100);
        assertDiff(0, 60);
        healed("D5-2");
        assertDiff(0, 0);
    }

    @Test
    void D6_DB_방어선이_없으면_초과_발급된다() {
        RedisScript<Long> script = RedisScript.of(new ClassPathResource("scripts/issue-coupon.lua"), Long.class);
        List<String> keys = List.of(RedisLuaIssuer.usersKey(1), RedisLuaIssuer.totalKey(1));
        LongStream.rangeClosed(1, 160).forEach(user -> {
            if (user == 61) redis.delete(RedisLuaIssuer.usersKey(1));
            if (redis.execute(script, keys, String.valueOf(user)) == 0) sql.insertIssue(1, user);   // 조건부 UPDATE가 없다
        });
        print("D6 D5와 같은 장애, 조건부 UPDATE 없음", "요청 160");
        assertThat(rows()).isEqualTo(160);
    }

    @Test
    void D7_명단을_잃은_사용자의_재시도는_UNIQUE가_막는다() {
        issue(1, 60);
        redis.delete(RedisLuaIssuer.usersKey(1));
        print("D7 명단만 삭제, 이미 받은 60명이 재시도", issue(1, 60));
        assertThat(rows()).isEqualTo(60);
        assertThat(counter()).isEqualTo(60);                         // 올렸던 카운터도 롤백됐다
        assertDiff(0, 0);                                            // 재시도가 명단을 되살렸다
    }

    // ---------- 도구 ----------

    private record Overlap(RedisLock.Lease a, CouponSql.Stock aSeen, RedisLock.Lease b, CouponSql.Stock bSeen) {}

    /** A가 락을 얻고 읽은 뒤 멈춘다. 락이 만료되고 B가 락을 얻어 같은 값을 읽는다. */
    private Overlap overlap() throws InterruptedException {
        RedisLock.Lease a = lock.tryAcquire(LOCK, Duration.ofMillis(200)).orElseThrow();
        CouponSql.Stock aSeen = sql.read(1);
        assertThat(lock.tryAcquire(LOCK, Duration.ofSeconds(5))).isEmpty();   // 아직은 A의 락이다
        while (Boolean.TRUE.equals(redis.hasKey(LOCK))) Thread.sleep(20);     // A가 멈춘 사이(GC, 느린 호출) 만료된다
        RedisLock.Lease b = lock.tryAcquire(LOCK, Duration.ofSeconds(5)).orElseThrow();
        return new Overlap(a, aSeen, b, sql.read(1));
    }

    private Map<IssueResult, Integer> issue(long from, long to) { return issue(LongStream.rangeClosed(from, to)); }

    private Map<IssueResult, Integer> issue(LongStream users) {
        Map<IssueResult, Integer> results = new EnumMap<>(IssueResult.class);
        users.forEach(user -> {
            IssueResult r;
            try {
                r = issuer.issue(1, user, 0);
            } catch (DataAccessException e) {
                r = IssueResult.FAILED;                              // 컨트롤러가 503으로 바꾸는 예외
            }
            results.merge(r, 1, Integer::sum);
        });
        return results;
    }

    private void failInsertForEveryTenthUser() {
        jdbc.sql("""
                CREATE OR REPLACE FUNCTION lab_fault() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.user_id % 10 = 0 THEN RAISE EXCEPTION 'lab fault'; END IF;
                    RETURN NEW;
                END $$""").update();
        jdbc.sql("CREATE TRIGGER lab_fault BEFORE INSERT ON coupon_issue FOR EACH ROW EXECUTE FUNCTION lab_fault()")
                .update();
    }

    private void healed(String label) {
        Reconciler.Diff found = reconciler.reconcile(1, GRACE);
        print(label + " 대사", "찾은 차이 " + found.count());
        assertThat(reconciler.diff(1).count()).isZero();
    }

    private void assertDiff(int onlyRedis, int onlyDb) {
        Reconciler.Diff d = reconciler.diff(1);
        assertThat(d.onlyRedis()).hasSize(onlyRedis);
        assertThat(d.onlyDb()).hasSize(onlyDb);
    }

    private void redisCommand(String command, String... args) {
        byte[][] raw = Arrays.stream(args).map(s -> s.getBytes(StandardCharsets.UTF_8)).toArray(byte[][]::new);
        redis.execute((RedisCallback<Object>) c -> c.execute(command, raw));
    }

    private long rows() { return jdbc.sql("SELECT count(*) FROM coupon_issue").query(Long.class).single(); }

    private long counter() { return jdbc.sql("SELECT issued FROM coupon WHERE id = 1").query(Long.class).single(); }

    private void printRows(String label, String result) {
        System.out.printf("[04] %s : %s → 재고 1 · 발급 행 %d · 카운터 %d%n", label, result, rows(), counter());
    }

    private void print(String label, Object result) {
        Reconciler.Diff d = reconciler.diff(1);
        System.out.printf("[04] %s : %s → 발급 행 %d · 카운터 %d · Redis에만 %d · DB에만 %d · 문 %s%n", label, result,
                rows(), counter(), d.onlyRedis().size(), d.onlyDb().size(), d.gateOpen() ? "열림" : "닫힘");
    }
}
