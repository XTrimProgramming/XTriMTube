package com.xtrimtube.monolith.video;

import com.xtrimtube.monolith.channel.ChannelRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final VideoRepository videos;

    /**
     * A controller in the video context reaching directly into the channel context's
     * repository. In a monolith this is a method call that either works or throws — no
     * timeout, no retry, no partial failure. Episode 5 turns this line into a network
     * hop and everything that comes with one.
     */
    private final ChannelRepository channels;

    public VideoController(VideoRepository videos, ChannelRepository channels) {
        this.videos = videos;
        this.channels = channels;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<VideoResponse> list() {
        return videos.findAllWithChannel().stream().map(VideoResponse::of).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public VideoResponse byId(@PathVariable Long id) {
        return videos.findById(id)
                .map(VideoResponse::of)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No video " + id));
    }

    /**
     * Publishing a video writes to the video table and reads the channel table inside
     * ONE transaction. If the channel does not exist, nothing is written — the database
     * guarantees it. Holding onto that guarantee once these tables live in different
     * services is the whole subject of the saga episodes (20, 38, 45).
     */
    @PostMapping
    @Transactional
    public ResponseEntity<VideoResponse> publish(@Valid @RequestBody PublishRequest request) {
        var channel = channels
                .findByHandle(request.channelHandle())
                .orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "No channel " + request.channelHandle()));

        var saved = videos.save(new Video(request.title(), channel, request.durationSeconds(), 0, Instant.now()));
        return ResponseEntity.status(HttpStatus.CREATED).body(VideoResponse.of(saved));
    }

    public record PublishRequest(
            @NotBlank String title, @NotBlank String channelHandle, @Min(1) int durationSeconds) {}
}
