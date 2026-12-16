-- concurrency/src/main/resources/scripts/put-if-version.lua
-- KEYS[1] 캐시 키, KEYS[2] 버전 키, ARGV[1] 조회 전에 본 버전, ARGV[2] 값, ARGV[3] TTL(ms)
-- 조회하는 동안 무효화가 있었으면(버전이 올랐으면) 쓰지 않는다
if (redis.call('GET', KEYS[2]) or '0') ~= ARGV[1] then
    return 0
end
redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
return 1
