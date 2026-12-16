-- concurrency/src/main/resources/scripts/issue-coupon.lua
-- KEYS[1] 발급 사용자 Set, KEYS[2] 총수량, ARGV[1] userId
-- 반환 0 통과(Set에 추가됨) · 1 중복 · 2 품절 · 3 총수량 키 없음(판정 불가 → 거절한다)
local total = redis.call('GET', KEYS[2])
if not total then
    return 3
end
if redis.call('SISMEMBER', KEYS[1], ARGV[1]) == 1 then
    return 1
end
if redis.call('SCARD', KEYS[1]) >= tonumber(total) then
    return 2
end
redis.call('SADD', KEYS[1], ARGV[1])
return 0
