package com.xtrimtube.monolith;

import java.lang.management.ManagementFactory;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Proof of the episode's claim, served by the thing making it: every context of this
 * platform is answering from a single operating-system process, against a database that
 * lives inside that same process.
 *
 * <p>Come back to this endpoint in episode 6 and the honest answer will need several
 * lines — that is the trade being made visible.
 */
@RestController
@RequestMapping("/api")
public class SystemController {

    @GetMapping("/whoami")
    public ProcessInfo whoami() {
        var runtime = ManagementFactory.getRuntimeMXBean();
        return new ProcessInfo(
                "xtrimtube-monolith",
                ProcessHandle.current().pid(),
                List.of("channels", "videos"),
                "H2, in-process (no container, no server)",
                runtime.getUptime() / 1000);
    }

    public record ProcessInfo(
            String application, long pid, List<String> contexts, String database, long uptimeSeconds) {}
}
