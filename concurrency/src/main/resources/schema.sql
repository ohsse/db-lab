-- concurrency/src/main/resources/schema.sql — 앱이 뜰 때마다 실행된다
CREATE TABLE IF NOT EXISTS coupon (
    id     bigint PRIMARY KEY,
    total  int NOT NULL,
    issued int NOT NULL DEFAULT 0
);
-- 락 없는 방식의 초과 발급을 재현해야 하므로 coupon에 CHECK (issued <= total)를 일부러 걸지 않았다
CREATE TABLE IF NOT EXISTS coupon_issue (
    id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    coupon_id bigint NOT NULL REFERENCES coupon (id),
    user_id   bigint NOT NULL,
    issued_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uk_coupon_issue UNIQUE (coupon_id, user_id)   -- 1인 1매의 최종 방어선
);
