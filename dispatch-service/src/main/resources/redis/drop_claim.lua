-- Ends a claim, but only if it still belongs to this order.
-- KEYS: claim    ARGV: order id
if redis.call('GET', KEYS[1]) == ARGV[1] then
  return redis.call('DEL', KEYS[1])
end
return 0
