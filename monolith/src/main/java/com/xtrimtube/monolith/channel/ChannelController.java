package com.xtrimtube.monolith.channel;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What is left of the facade once the strangle is finished.
 *
 * <p>Episode 5 had two implementations behind this class and a switch to choose between
 * them. Episode 6 deleted the local one, along with the monolith's {@code Channel} entity
 * and its table — so there is nothing left to choose. Every call forwards.
 *
 * <p>It still exists, rather than telling callers to go to port 8081 themselves, because
 * the promise the strangler fig made in episode 5 was that the address would not change.
 * A permanent proxy in the application is not the end state either: episode 9 puts an API
 * gateway in front of everything, and this forwarding rule belongs there.
 */
@RestController
@RequestMapping("/api/channels")
public class ChannelController {

    private final RemoteChannelClient identity;

    public ChannelController(RemoteChannelClient identity) {
        this.identity = identity;
    }

    @GetMapping
    public List<ChannelResponse> list() {
        return identity.list();
    }

    @GetMapping("/{handle}")
    public ChannelResponse byHandle(@PathVariable String handle) {
        return identity.byHandle(handle);
    }
}
