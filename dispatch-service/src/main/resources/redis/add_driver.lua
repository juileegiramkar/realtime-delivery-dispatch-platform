-- Puts a driver into the pool, unless an order is claiming them right now.
-- KEYS: pool, last-seen, claim    ARGV: driver id, longitude, latitude, last seen (ms)
if redis.call('EXISTS', KEYS[3]) == 1 then
  return 0
end
redis.call('GEOADD', KEYS[1], ARGV[2], ARGV[3], ARGV[1])
redis.call('ZADD', KEYS[2], ARGV[4], ARGV[1])
return 1
