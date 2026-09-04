package com.xtrimtube.identity;

import com.xtrimtube.identity.token.TokenKeyValueStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Redis, minus Redis — so `mvn test` needs no container, matching the rule this repo has
 * followed since episode 4.
 *
 * <p>It honours TTLs, because expiry is part of the behaviour under test rather than an
 * implementation detail of the real store. What it does not prove is that the Spring Data
 * Redis wiring is correct; that gap is the same shape as testing against H2 rather than
 * Postgres, and it is named in docs/patterns/dev-environment-as-code.md.
 */
@TestConfiguration
public class InMemoryTokenStore {

    @Bean
    @Primary
    public TokenKeyValueStore inMemoryTokenKeyValueStore() {
        return new TokenKeyValueStore() {
            private final Map<String, Entry> data = new ConcurrentHashMap<>();

            @Override
            public void put(String key, String value, Duration ttl) {
                data.put(key, new Entry(value, Instant.now().plus(ttl)));
            }

            @Override
            public String get(String key) {
                var e = data.get(key);
                if (e == null) return null;
                if (Instant.now().isAfter(e.expiresAt())) {
                    data.remove(key);
                    return null;
                }
                return e.value();
            }

            @Override
            public boolean has(String key) {
                return get(key) != null;
            }

            @Override
            public void delete(String key) {
                data.remove(key);
            }
        };
    }

    private record Entry(String value, Instant expiresAt) {}
}
