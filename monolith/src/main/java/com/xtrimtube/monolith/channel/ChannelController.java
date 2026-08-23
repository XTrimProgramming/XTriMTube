package com.xtrimtube.monolith.channel;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The facade the strangler fig grows around.
 *
 * <p>Callers still hit {@code localhost:8080/api/channels}, exactly as they did in episode
 * 2. Behind that unchanged address, one of two things now happens: the monolith answers
 * from its own tables, or it forwards to identity-service. {@link ChannelRouting} decides,
 * and it can be flipped at runtime.
 *
 * <p><b>The response body is identical either way.</b> That is the requirement, not a
 * nice-to-have: if a caller could tell the difference, the migration would not be
 * invisible and the pattern would have failed. The only clue is the {@code X-Served-By}
 * header, which exists so the shift can be SEEN — proof belongs in the envelope, never in
 * the payload.
 */
@RestController
@RequestMapping("/api/channels")
public class ChannelController {

    /** Not part of the contract — a window for humans, and for the episode 5 demo. */
    public static final String SERVED_BY = "X-Served-By";

    private final ChannelRepository channels;
    private final RemoteChannelClient remote;
    private final ChannelRouting routing;

    public ChannelController(ChannelRepository channels, RemoteChannelClient remote, ChannelRouting routing) {
        this.channels = channels;
        this.remote = remote;
        this.routing = routing;
    }

    @GetMapping
    public ResponseEntity<List<ChannelResponse>> list() {
        var body = routing.isRemote()
                ? remote.list()
                : channels.findAll().stream().map(ChannelResponse::of).toList();
        return ResponseEntity.ok().header(SERVED_BY, routing.servedBy()).body(body);
    }

    @GetMapping("/{handle}")
    public ResponseEntity<ChannelResponse> byHandle(@PathVariable String handle) {
        var body = routing.isRemote()
                ? remote.byHandle(handle)
                : channels.findByHandle(handle)
                        .map(ChannelResponse::of)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No channel " + handle));
        return ResponseEntity.ok().header(SERVED_BY, routing.servedBy()).body(body);
    }
}
