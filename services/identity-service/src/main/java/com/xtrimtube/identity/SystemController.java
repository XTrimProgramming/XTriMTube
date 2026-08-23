package com.xtrimtube.identity;

import java.lang.management.ManagementFactory;
import java.sql.SQLException;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The same endpoint the monolith serves, from a different process.
 *
 * <p>Curl both during episode 5 and the two pids differ. That is the proof the extraction
 * actually happened — a claim about "a separate service" is worth nothing if the only
 * evidence is a folder name.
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
                "identity-service",
                ProcessHandle.current().pid(),
                List.of("channels"),
                describeDatabase(),
                runtime.getUptime() / 1000);
    }

    private String describeDatabase() {
        try (var connection = dataSource.getConnection()) {
            var meta = connection.getMetaData();
            // Episode 5 shares the monolith's database on purpose; episode 6 ends that.
            var shared = meta.getURL().startsWith("jdbc:postgresql") ? " (shared with the monolith — until episode 6)" : "";
            return "%s %s — %s%s"
                    .formatted(meta.getDatabaseProductName(), meta.getDatabaseProductVersion(),
                            meta.getURL(), shared);
        } catch (SQLException e) {
            return "unavailable: " + e.getMessage();
        }
    }

    public record ProcessInfo(
            String application, long pid, List<String> contexts, String database, long uptimeSeconds) {}
}
