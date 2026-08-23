package com.xtrimtube.identity;

import java.lang.management.ManagementFactory;
import java.sql.SQLException;
import com.xtrimtube.identity.channel.ChannelController;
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
                // Same field name the monolith uses, so the two responses can be read
                // side by side on camera: each process names what it is the source of
                // truth for, and the two lists do not overlap.
                List.of("channels"),
                describeDatabase(),
                runtime.getUptime() / 1000,
                ChannelController.lookups());
    }

    private String describeDatabase() {
        try (var connection = dataSource.getConnection()) {
            var meta = connection.getMetaData();
            // Episode 5's version of this line said "shared with the monolith", because it
            // was. Episode 6 gave this service a database of its own, so it says so.
            return "%s %s — %s (owned by identity-service)"
                    .formatted(meta.getDatabaseProductName(), meta.getDatabaseProductVersion(), meta.getURL());
        } catch (SQLException e) {
            return "unavailable: " + e.getMessage();
        }
    }

    public record ProcessInfo(
            String application,
            long pid,
            List<String> owns,
            String database,
            long uptimeSeconds,
            /** How many channel lookups this service has served — makes N+1 countable. */
            long channelLookups) {}
}
