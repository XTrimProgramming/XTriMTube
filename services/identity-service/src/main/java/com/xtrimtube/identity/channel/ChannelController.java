package com.xtrimtube.identity.channel;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The channel endpoints, served by the service that now owns the data.
 *
 * <p>The response shape has not changed since episode 2 — callers still cannot tell that
 * anything moved, which is the whole point of the strangler fig that put this service
 * here.
 */
@RestController
@RequestMapping("/api/channels")
public class ChannelController {

    /**
     * The crudest possible metric, and it exists for one reason: to make the N+1 problem
     * in episode 6 VISIBLE. Real instrumentation is episode 55 — this is a counter you
     * can read with curl, so the difference between six lookups and one is a number on
     * screen rather than a claim.
     *
     * <p><b>It counts REQUESTS, not channels.</b> A batch call for three handles is one
     * increment, not three, and that is deliberate: the number of channels resolved is
     * identical either way (six videos, three distinct channels). What the batch changes
     * is the number of network round trips, and round trips are what the N+1 costs you.
     */
    private static final AtomicLong LOOKUPS = new AtomicLong();

    private final ChannelRepository channels;

    public ChannelController(ChannelRepository channels) {
        this.channels = channels;
    }

    public static long lookups() {
        return LOOKUPS.get();
    }

    public static void resetLookups() {
        LOOKUPS.set(0);
    }

    /**
     * List, or — when {@code handles} is given — a BATCH lookup.
     *
     * <p>The batch parameter is what turns the monolith's video list from N network calls
     * into one. Without it, composing a page of 6 videos costs 6 round trips; with it,
     * one. That is the difference between API composition being viable and being a
     * latency disaster, and it is why "just call the other service" is never the whole
     * answer.
     *
     * <p>Unknown handles are simply absent from the result rather than an error: a batch
     * lookup that fails because one id is stale is far harder to use than one that
     * returns what it found.
     */
    @GetMapping
    public List<ChannelResponse> list(@RequestParam(required = false) List<String> handles) {
        LOOKUPS.incrementAndGet();
        var found = (handles == null || handles.isEmpty())
                ? channels.findAll()
                : channels.findByHandleIn(handles);
        return found.stream().map(ChannelResponse::of).toList();
    }

    @GetMapping("/{handle}")
    public ChannelResponse byHandle(@PathVariable String handle) {
        LOOKUPS.incrementAndGet();
        return channels
                .findByHandle(handle)
                .map(ChannelResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No channel " + handle));
    }

    public record ChannelResponse(Long id, String handle, String displayName, long subscriberCount) {

        static ChannelResponse of(Channel channel) {
            return new ChannelResponse(
                    channel.getId(), channel.getHandle(), channel.getDisplayName(), channel.getSubscriberCount());
        }
    }
}
