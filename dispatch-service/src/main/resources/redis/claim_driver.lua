-- Takes a driver out of the pool for one order. The script runs as one step, so of several orders that want the
-- same driver exactly one gets a 1.
-- KEYS: pool, last-seen, claim    ARGV: driver id, order id, oldest accepted last-seen (ms), claim lifetime (ms)
if not redis.call('ZSCORE', KEYS[1], ARGV[1]) then
  return 0
end
local seen = redis.call('ZSCORE', KEYS[2], ARGV[1])
if not seen or tonumber(seen) < tonumber(ARGV[3]) then
  return 0
end
redis.call('ZREM', KEYS[1], ARGV[1])
redis.call('SET', KEYS[3], ARGV[2], 'PX', ARGV[4])
return 1
