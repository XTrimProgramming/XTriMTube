package com.xtrimtube.monolith;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The whole of XTriMTube, for now: channels and videos, one JVM, one database.
 *
 * <p>This is deliberate. See {@code docs/adr/0001-monolith-first.md} — the boundaries
 * inside this application (the {@code channel} and {@code video} packages) are the
 * seams episodes 5 and 6 cut along. Nothing here is meant to survive the series
 * unchanged, and that is the lesson rather than an apology.
 */
@SpringBootApplication
public class MonolithApplication {

    public static void main(String[] args) {
        SpringApplication.run(MonolithApplication.class, args);
    }
}
