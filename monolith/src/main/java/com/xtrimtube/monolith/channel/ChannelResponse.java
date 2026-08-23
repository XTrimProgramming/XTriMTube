package com.xtrimtube.monolith.channel;

/**
 * What a caller gets for one channel.
 *
 * <p>Lifted out of {@code ChannelController} in episode 5 because two things now produce
 * it: the local repository, and {@link RemoteChannelClient} talking to identity-service.
 * Both must produce it <b>identically</b> — the strangler fig's whole promise is that a
 * caller cannot tell which side of the migration answered.
 */
public record ChannelResponse(Long id, String handle, String displayName, long subscriberCount) {

    static ChannelResponse of(Channel channel) {
        return new ChannelResponse(
                channel.getId(), channel.getHandle(), channel.getDisplayName(), channel.getSubscriberCount());
    }
}
