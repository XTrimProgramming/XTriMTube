package com.xtrimtube.monolith.video;

import com.xtrimtube.monolith.channel.ChannelResponse;
import java.time.Instant;

/**
 * What a client gets for one video — <b>unchanged since episode 2</b>, and that is the
 * point. Video fields and channel fields, in one flat object.
 *
 * <p>What changed is where the halves come from. Until episode 5 this was one row from one
 * SQL join. Now the video half comes from this service's database and the channel half
 * comes from a network call to identity-service, assembled here in application code.
 *
 * <p>That assembly is the pattern called <b>API composition</b>, and it is what you use
 * once a join is no longer available. It costs a round trip and it can half-fail, which a
 * join could not.
 */
public record VideoResponse(
        Long id,
        String title,
        int durationSeconds,
        long views,
        Instant publishedAt,
        String channelHandle,
        String channelDisplayName) {

    /**
     * @param channel may be null, and its display name may be null even when it is not.
     *     The channel could have been deleted, the lookup could have come back without it
     *     (episode 6), or — since episode 7 — the token that authorised a write could
     *     carry a handle with no name attached. A join could produce none of these cases;
     *     a composition produces all of them, so one fallback covers the lot rather than
     *     letting a null reach the client from whichever path happened to run.
     */
    private static String displayNameOf(ChannelResponse channel) {
        if (channel == null || channel.displayName() == null || channel.displayName().isBlank()) {
            return "(unknown channel)";
        }
        return channel.displayName();
    }

    public static VideoResponse of(Video video, ChannelResponse channel) {
        return new VideoResponse(
                video.getId(),
                video.getTitle(),
                video.getDurationSeconds(),
                video.getViews(),
                video.getPublishedAt(),
                video.getChannelHandle(),
                displayNameOf(channel));
    }
}
