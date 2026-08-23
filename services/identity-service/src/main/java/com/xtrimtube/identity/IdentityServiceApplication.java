package com.xtrimtube.identity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The first context to leave the monolith.
 *
 * <p>It exists because of {@code docs/adr/0002-identity-extracted-first.md}: identity is a
 * leaf in the dependency graph, so extracting it means one direction of calls to design
 * rather than two.
 *
 * <p>This service does NOT own its database yet — it reads the same Postgres the monolith
 * writes. That is the honest intermediate state of a strangler migration, and episode 6
 * is where it ends.
 */
@SpringBootApplication
public class IdentityServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdentityServiceApplication.class, args);
    }
}
