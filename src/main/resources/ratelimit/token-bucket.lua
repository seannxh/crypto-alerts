-- Token bucket, run atomically inside Redis.
-- KEYS[1] = bucket key, ARGV[1] = capacity (biggest burst), ARGV[2] = tokens added per second.
-- Returns {allowed (1 or 0), whole tokens left, seconds until the next token}.

local capacity = tonumber(ARGV[1])
local refill_per_second = tonumber(ARGV[2])

-- The Redis server's clock, not the app's, so every copy of the app agrees on the time.
local time = redis.call('TIME')
local now_ms = time[1] * 1000 + math.floor(time[2] / 1000)

local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'updated_ms')
local tokens = tonumber(bucket[1])
local updated_ms = tonumber(bucket[2])

if tokens == nil then
  -- A caller we have not seen (or whose key expired) starts with a full bucket.
  tokens = capacity
else
  -- Add the tokens that came back since the last request, but never go above capacity.
  local elapsed_seconds = math.max(0, now_ms - updated_ms) / 1000
  tokens = math.min(capacity, tokens + elapsed_seconds * refill_per_second)
end

local allowed = 0
local retry_after = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
else
  retry_after = math.max(1, math.ceil((1 - tokens) / refill_per_second))
end

redis.call('HSET', KEYS[1], 'tokens', string.format('%.6f', tokens), 'updated_ms', now_ms)
-- Expire after the time an empty bucket needs to fill up again (plus a second of slack). A bucket
-- that is full again is the same as no bucket at all, so idle callers cost nothing.
redis.call('EXPIRE', KEYS[1], math.ceil(capacity / refill_per_second) + 1)

return {allowed, math.floor(tokens), retry_after}
