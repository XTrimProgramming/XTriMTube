package com.xtrimtube.monolith;

import com.xtrimtube.monolith.video.Video;
import com.xtrimtube.monolith.video.VideoRepository;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Seed data for the videos this service owns — and <b>only</b> those.
 *
 * <p>Episode 2's version created the channels too, because there was one database and one
 * owner. identity-service seeds its own channels now; this seeder references them by
 * handle and cannot verify they exist, which is precisely the trade episode 6 made.
 */
@Component
public class DemoData implements CommandLineRunner {

    private final VideoRepository videos;

    public DemoData(VideoRepository videos) {
        this.videos = videos;
    }

    @Override
    public void run(String... args) {
        if (videos.count() > 0) {
            return;
        }

        var now = Instant.now();
        videos.save(new Video("Designing YouTube from zero", "@xtrimprogramming", 742, 12_904, now.minus(Duration.ofDays(2))));
        videos.save(new Video("Monolith first, and why", "@xtrimprogramming", 913, 8_431, now.minus(Duration.ofDays(1))));
        videos.save(new Video("Kafka partitions explained", "@systemsdeepdive", 1_180, 402_119, now.minus(Duration.ofDays(9))));
        videos.save(new Video("The saga pattern, slowly", "@systemsdeepdive", 1_502, 288_006, now.minus(Duration.ofDays(5))));
        videos.save(new Video("p99 is lying to you", "@latencylab", 655, 96_240, now.minus(Duration.ofDays(12))));
        videos.save(new Video("Cache stampedes in production", "@latencylab", 808, 51_733, now.minus(Duration.ofDays(3))));
    }
}
