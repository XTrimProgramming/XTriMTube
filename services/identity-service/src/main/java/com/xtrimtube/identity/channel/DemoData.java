package com.xtrimtube.identity.channel;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * identity-service seeds its own channels now.
 *
 * <p>In episode 5 the monolith's seeder created them, because there was one database and
 * one owner. Owning your data means owning the fixtures for it too — if this service
 * still depended on another service's seeder to have rows, the split would be cosmetic.
 */
@Component
@Order(10) // before DemoUsers, whose accounts name these channels
public class DemoData implements CommandLineRunner {

    private final ChannelRepository channels;

    public DemoData(ChannelRepository channels) {
        this.channels = channels;
    }

    @Override
    public void run(String... args) {
        if (channels.count() > 0) {
            return;
        }
        channels.save(new Channel("@xtrimprogramming", "XTrim Programming", 550));
        channels.save(new Channel("@systemsdeepdive", "Systems Deep Dive", 128_000));
        channels.save(new Channel("@latencylab", "Latency Lab", 42_500));
    }
}
