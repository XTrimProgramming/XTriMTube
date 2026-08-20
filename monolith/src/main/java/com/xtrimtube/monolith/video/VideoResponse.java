package com.xtrimtube.monolith.video;

import java.time.Instant;

/**
 * What a client gets for one video — video fields <i>and</i> channel fields, assembled
 * from two tables in a single transaction.
 *
 * <p>Keep an eye on {@code channelHandle} and {@code channelDisplayName}. Every episode
 * from 5 onward has to keep this response shape working while the data behind those two
 * fields moves to another service, another database, and eventually another process
 * that can be down.
 */
public record VideoResponse(
        Long id,
        String title,
        int durationSeconds,
        long views,
        Instant publishedAt,
        String channelHandle,
        String channelDisplayName) {

    public static VideoResponse of(Video video) {
        return new VideoResponse(
                video.getId(),
                video.getTitle(),
                video.getDurationSeconds(),
                video.getViews(),
                video.getPublishedAt(),
                video.getChannel().getHandle(),
                video.getChannel().getDisplayName());
    }
}
