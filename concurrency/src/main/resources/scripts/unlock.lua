-- concurrency/src/main/resources/scripts/unlock.lua
-- KEYS[1] 락 키, ARGV[1] 내가 넣은 값. 내 락일 때만 지운다. 확인과 삭제가 한 덩어리여야 한다
if redis.call('GET', KEYS[1]) == ARGV[1] then
    return redis.call('DEL', KEYS[1])
end
return 0
