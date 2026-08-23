package com.xtrimtube.monolith.channel;

/**
 * What a caller gets for one channel.
 *
 * <p>Episode 5 built this from a {@code Channel} entity OR from a remote call. Episode 6
 * deleted the entity along with the monolith's channels table, so there is only one
 * source left: this is now purely a <b>deserialisation target</b> for what
 * identity-service returns.
 *
 * <p>It stays defined here rather than shared from the other service as a library type.
 * A shared type across a service boundary means neither side can change its model without
 * the other's release — which is the distributed monolith this whole arc has been avoiding.
 * Two copies of four fields is the cheaper mistake, and the duplication is the price of
 * independent deployment.
 */
public record ChannelResponse(Long id, String handle, String displayName, long subscriberCount) {}
