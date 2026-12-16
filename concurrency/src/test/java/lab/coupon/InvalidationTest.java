// concurrency/src/test/java/lab/coupon/InvalidationTest.java
package lab.coupon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** 총수량을 100에서 200으로 바꾼 뒤 캐시에 무엇이 남는지 본다. 읽기와 쓰기를 한 단계씩 끼워 넣어 순서를 고정한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class InvalidationTest {

    private static final Duration TTL = Duration.ofSeconds(60);

    @Autowired LabController lab;
    @Autowired CouponCache cache;
    @Autowired CouponDetailSql sql;
    @Autowired PlainReader reader;
    @Autowired TransactionTemplate tx;
    @Autowired StringRedisTemplate redis;

    @BeforeEach
    @AfterEach
    void 처음으로_되돌린다() throws Exception {
        acl("+del");
        lab.reset(100, 1);
    }

    @Test
    void V1_지우지_않으면_TTL까지_낡은_값이_남는다() throws Exception {
        reader.read(1, Duration.ofSeconds(1), 0);
        sql.changeTotal(1, 200);
        int before = reader.read(1, TTL, 0);
        Thread.sleep(1100);
        int after = reader.read(1, TTL, 0);
        System.out.printf("[06] V1 지우지 않음(TTL 1초) : 바로 읽으면 %d · 만료 뒤 %d%n", before, after);
        assertThat(before).isEqualTo(100);
        assertThat(after).isEqualTo(200);
    }

    @Test
    void V2_커밋_전에_지우면_낡은_값이_다시_들어온다() {
        reader.read(1, TTL, 0);
        tx.executeWithoutResult(s -> {
            sql.changeTotal(1, 200);
            cache.delete(1);
            elsewhere(() -> reader.read(1, TTL, 0));   // 다른 요청. 커밋 전이라 100을 읽어 캐시에 넣는다
        });
        report("V2 커밋 전에 삭제", 100);
    }

    @Test
    void V3_커밋_뒤에_지우면_새_값이_들어온다() {
        reader.read(1, TTL, 0);
        tx.executeWithoutResult(s -> {
            sql.changeTotal(1, 200);
            elsewhere(() -> reader.read(1, TTL, 0));
        });
        cache.delete(1);
        report("V3 커밋 뒤에 삭제", 200);
    }

    @Test
    void V4_커밋_뒤에_지워도_먼저_읽은_요청이_늦게_쓰면_낡는다() {
        assertThat(cache.get(1)).isEmpty();            // 요청 R: 캐시가 비었다
        int seen = sql.load(1, 0);                     // 요청 R: 100을 읽고 멈춘다
        sql.changeTotal(1, 200);                       // 쓰기: 커밋하고
        cache.delete(1);                               // 지운다(지울 것이 아직 없다)
        cache.put(1, seen, TTL);                       // 요청 R: 깨어나 100을 넣는다
        report("V4 커밋 뒤에 삭제, 늦은 캐시 쓰기", 100);
    }

    @Test
    void V5_버전을_확인하면_늦은_캐시_쓰기를_거절한다() {
        String version = cache.version(1);             // 요청 R: 조회하기 전에 버전을 본다
        int seen = sql.load(1, 0);
        sql.changeTotal(1, 200);
        cache.invalidate(1);                           // 쓰기: 커밋한 뒤 버전을 올리고 지운다
        boolean written = cache.putIfVersion(1, version, seen, TTL);
        assertThat(written).isFalse();
        report("V5 V4와 같은 순서, 버전 확인", 200);
    }

    @Test
    void V6_삭제가_실패하면_TTL이_마지막_방어선이다() throws Exception {
        reader.read(1, Duration.ofSeconds(1), 0);
        sql.changeTotal(1, 200);
        acl("-del");
        assertThatThrownBy(() -> cache.delete(1)).isInstanceOf(DataAccessException.class);
        int before = reader.read(1, TTL, 0);
        Thread.sleep(1100);
        int after = reader.read(1, TTL, 0);
        System.out.printf("[06] V6 커밋 뒤 삭제 실패(TTL 1초) : 바로 읽으면 %d · 만료 뒤 %d%n", before, after);
        assertThat(before).isEqualTo(100);
        assertThat(after).isEqualTo(200);
    }

    private void report(String label, int expected) {
        int served = reader.read(1, TTL, 0);
        int inDb = sql.load(1, 0);
        System.out.printf("[06] %s : DB %d · 다음 요청이 받는 값 %d → %s%n", label, inDb, served,
                served == inDb ? "맞음" : "낡음(TTL까지)");
        assertThat(inDb).isEqualTo(200);
        assertThat(served).isEqualTo(expected);
    }

    /** 지금 트랜잭션과 다른 커넥션에서 실행한다. */
    private static void elsewhere(Runnable work) { CompletableFuture.runAsync(work).join(); }

    private void acl(String rule) {
        redis.execute((RedisCallback<Object>) c -> c.execute("ACL", bytes("SETUSER"), bytes("default"), bytes(rule)));
    }

    private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
