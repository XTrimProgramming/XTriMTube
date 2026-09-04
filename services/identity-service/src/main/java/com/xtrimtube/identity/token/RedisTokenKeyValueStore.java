package com.xtrimtube.identity.token;

import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * The real thing: refresh tokens in Redis.
 *
 * <p>Redis is the right home for this specific data rather than a general preference for it.
 * Every record here has a natural death — a refresh token is worthless after two weeks — and
 * Redis makes expiry a property of the record instead of a cleanup job somebody has to write,
 * schedule and monitor. Postgres would have needed that job.
 *
 * <p>The cost is stated rather than hidden: this store is not durable. A Redis flush logs
 * everybody out. That is survivable for refresh state and would be unacceptable for the users
 * table, which is exactly why the two live in different places.
 */
@Component
public class RedisTokenKeyValueStore implements TokenKeyValueStore {

    private final StringRedisTemplate redis;

    public RedisTokenKeyValueStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        redis.opsForValue().set(key, value, ttl);
    }

    @Override
    public String get(String key) {
        return redis.opsForValue().get(key);
    }

    @Override
    public boolean has(String key) {
        return Boolean.TRUE.equals(redis.hasKey(key));
    }

    @Override
    public void delete(String key) {
        redis.delete(key);
    }
}
