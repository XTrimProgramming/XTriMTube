package com.xtrimtube.monolith.channel;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/channels")
public class ChannelController {

    private final ChannelRepository channels;

    public ChannelController(ChannelRepository channels) {
        this.channels = channels;
    }

    @GetMapping
    public List<ChannelResponse> list() {
        return channels.findAll().stream().map(ChannelResponse::of).toList();
    }

    @GetMapping("/{handle}")
    public ChannelResponse byHandle(@PathVariable String handle) {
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
