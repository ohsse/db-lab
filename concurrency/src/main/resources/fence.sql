-- concurrency/src/main/resources/fence.sql — 펜싱 실험용. 테스트가 시작할 때 실행한다
CREATE TABLE IF NOT EXISTS coupon_fence (
    coupon_id  bigint PRIMARY KEY,
    last_token bigint NOT NULL   -- 지금까지 쓰기에 성공한 가장 큰 토큰
);
TRUNCATE coupon_fence;
