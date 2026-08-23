package com.xtrimtube.monolith;

import java.lang.management.ManagementFactory;
import java.sql.SQLException;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Proof of the episode's claim, served by the thing making it.
 *
 * <p>Episode 2 used this to show that every context answered from ONE process. Episode 6
 * uses it to show the opposite, and the field names had to change to stay honest: this
 * service {@code owns} videos and merely {@code proxies} channels. Reporting both under one
 * "contexts" list would have made the endpoint that exists to prove the split the last
 * place still denying it.
 *
 * <p><b>The database line is read from the live connection, never hardcoded.</b> It used
 * to be the literal string "H2, in-process" — true in episode 2, and a lie the moment
 * episode 4 added a Postgres profile. An endpoint whose whole purpose is to prove a claim
 * on camera has to derive that claim, or it becomes the most confidently wrong thing in
 * the repository.
 */
@RestController
@RequestMapping("/api")
public class SystemController {

    private final DataSource dataSource;

    public SystemController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @GetMapping("/whoami")
    public ProcessInfo whoami() {
        var runtime = ManagementFactory.getRuntimeMXBean();
        return new ProcessInfo(
                "xtrimtube-monolith",
                ProcessHandle.current().pid(),
                // What this process is the source of truth for — one thing, since episode 6.
                List.of("videos"),
                // Still served at this address (ADR-0004), but the data is somewhere else.
                List.of("channels -> identity-service"),
                describeDatabase(),
                runtime.getUptime() / 1000);
    }

    /**
     * What we are actually talking to — product, version, and where it lives.
     *
     * <p>An in-process H2 URL and a Postgres URL look nothing alike, and that difference
     * is the entire subject of episode 4, so we show the URL rather than summarising it.
     */
    private String describeDatabase() {
        try (var connection = dataSource.getConnection()) {
            var meta = connection.getMetaData();
            var where = meta.getURL().startsWith("jdbc:h2:mem")
                    ? "in-process, dies with this JVM"
                    : "a server this process connects to";
            return "%s %s — %s (%s)"
                    .formatted(meta.getDatabaseProductName(), meta.getDatabaseProductVersion(),
                            meta.getURL(), where);
        } catch (SQLException e) {
            return "unavailable: " + e.getMessage();
        }
    }

    public record ProcessInfo(
            String application,
            long pid,
            List<String> owns,
            List<String> proxies,
            String database,
            long uptimeSeconds) {}
}
