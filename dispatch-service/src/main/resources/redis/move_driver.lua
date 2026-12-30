-- Updates the position of a driver who is in the pool. XX keeps a busy driver from being put back by accident.
-- KEYS: pool, last-seen    ARGV: driver id, longitude, latitude, last seen (ms)
redis.call('GEOADD', KEYS[1], 'XX', ARGV[2], ARGV[3], ARGV[1])
redis.call('ZADD', KEYS[2], 'XX', ARGV[4], ARGV[1])
return 1
