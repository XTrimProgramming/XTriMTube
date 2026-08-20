package com.xtrimtube.monolith;

import com.xtrimtube.monolith.channel.Channel;
import com.xtrimtube.monolith.channel.ChannelRepository;
import com.xtrimtube.monolith.video.Video;
import com.xtrimtube.monolith.video.VideoRepository;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Seed data, so every endpoint has something real to show on camera and in tests.
 * Recreated on each start because the database dies with the process.
 */
@Component
public class DemoData implements CommandLineRunner {

    private final ChannelRepository channels;
    private final VideoRepository videos;

    public DemoData(ChannelRepository channels, VideoRepository videos) {
        this.channels = channels;
        this.videos = videos;
    }

    @Override
    public void run(String... args) {
        if (channels.count() > 0) {
            return;
        }

        var xtrim = channels.save(new Channel("@xtrimprogramming", "XTrim Programming", 550));
        var deepDive = channels.save(new Channel("@systemsdeepdive", "Systems Deep Dive", 128_000));
        var latency = channels.save(new Channel("@latencylab", "Latency Lab", 42_500));

        var now = Instant.now();
        videos.save(new Video("Designing YouTube from zero", xtrim, 742, 12_904, now.minus(Duration.ofDays(2))));
        videos.save(new Video("Monolith first, and why", xtrim, 913, 8_431, now.minus(Duration.ofDays(1))));
        videos.save(new Video("Kafka partitions explained", deepDive, 1_180, 402_119, now.minus(Duration.ofDays(9))));
        videos.save(new Video("The saga pattern, slowly", deepDive, 1_502, 288_006, now.minus(Duration.ofDays(5))));
        videos.save(new Video("p99 is lying to you", latency, 655, 96_240, now.minus(Duration.ofDays(12))));
        videos.save(new Video("Cache stampedes in production", latency, 808, 51_733, now.minus(Duration.ofDays(3))));
    }
}
