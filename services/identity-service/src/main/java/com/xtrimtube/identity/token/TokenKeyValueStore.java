package com.xtrimtube.identity.token;

import java.time.Duration;

/**
 * The four operations refresh tokens need from a key-value store, and nothing else.
 *
 * <p>This exists so the rotation and reuse-detection logic in {@link RefreshTokenStore} can be
 * tested without a running Redis — the same trade the rest of this repo already makes by
 * testing against in-memory H2 rather than Postgres. The parity gap is real and named: these
 * tests prove the <i>rules</i> are right, not that the Redis wiring is.
 *
 * <p>It is deliberately this small. A general-purpose cache abstraction would be a different
 * and worse thing — an interface that exists to be swapped rather than to describe what one
 * caller actually requires.
 */
public interface TokenKeyValueStore {

    void put(String key, String value, Duration ttl);

    /** @return null when absent — including when it has expired. */
    String get(String key);

    boolean has(String key);

    void delete(String key);
}
