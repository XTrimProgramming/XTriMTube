package com.xtrimtube.monolith.video;

import com.xtrimtube.monolith.channel.ChannelResponse;
import com.xtrimtube.monolith.channel.RemoteChannelClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final VideoRepository videos;

    /**
     * Episode 2 held a {@code ChannelRepository} here and joined in SQL. Episode 6 holds an
     * HTTP client, because the channels table is in another service's database now.
     */
    private final RemoteChannelClient channels;

    public VideoController(VideoRepository videos, RemoteChannelClient channels) {
        this.videos = videos;
        this.channels = channels;
    }

    /**
     * API composition, done the only way that scales: ONE batch lookup for the whole page.
     *
     * <p>The obvious implementation calls identity-service once per video. With six videos
     * that is six round trips instead of one — the N+1 problem, except each "+1" is now a
     * network hop rather than a query, so it costs milliseconds instead of microseconds.
     * A page of fifty videos would make fifty calls.
     *
     * <p>Collecting the distinct handles first and asking once is the minimum honest fix.
     * The better fixes — a cache (episode 25), or keeping a denormalised copy of the
     * display name updated by events (episodes 30 and 32) — are their own episodes.
     */
    @GetMapping
    @Transactional(readOnly = true)
    public List<VideoResponse> list(
            @RequestParam(name = "compose", required = false, defaultValue = "batch") String compose) {
        var all = videos.findAllNewestFirst();

        // `?compose=naive` exists ONLY to make the N+1 visible on camera: it looks the
        // channel up once per video, which is what the obvious implementation does. Six
        // videos become six network calls. Never ship this path; it is here so the cost
        // can be counted rather than asserted.
        if ("naive".equals(compose)) {
            return all.stream()
                    .map(v -> VideoResponse.of(v, channels.byHandleOrNull(v.getChannelHandle())))
                    .toList();
        }

        var handles = all.stream().map(Video::getChannelHandle).distinct().toList();

        Map<String, ChannelResponse> byHandle = channels.byHandles(handles).stream()
                .collect(Collectors.toMap(ChannelResponse::handle, Function.identity(), (a, b) -> a));

        return all.stream().map(v -> VideoResponse.of(v, byHandle.get(v.getChannelHandle()))).toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public VideoResponse byId(@PathVariable Long id) {
        var video = videos.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No video " + id));
        return VideoResponse.of(video, channels.byHandleOrNull(video.getChannelHandle()));
    }

    /**
     * Publishing used to be atomic: read the channel row and insert the video in ONE
     * transaction, so an unknown channel meant nothing was written and the database
     * guaranteed it.
     *
     * <p>That guarantee is gone. We ask identity-service whether the handle exists, and
     * then we write — two steps, with a gap in between. If the channel is deleted inside
     * that gap, we store a video pointing at nothing. The window is small and this
     * episode does not close it, because closing it properly is what sagas are for
     * (episodes 20 and 38). Naming the gap is more useful than hiding it.
     *
     * <p><b>Episode 7 moved the channel out of the request body and into the token.</b>
     * Until now the caller named the channel they were publishing to, which meant anyone
     * could publish to anyone — the endpoint knew what to do but had no idea who was
     * asking. The handle now comes from a signed claim, so the answer to "may I publish
     * here?" is settled by the token rather than by the body.
     *
     * <p>That is the line between the two words people use interchangeably.
     * <b>Authentication</b> is the signature check that says this really is
     * {@code creator@xtrimtube.dev}. <b>Authorization</b> is the decision, made right
     * here, that they may write to their own channel and no other. Verifying a token
     * proves who someone is; it never, on its own, decides what they may touch.
     */
    @PostMapping
    @Transactional
    public ResponseEntity<VideoResponse> publish(
            @Valid @RequestBody PublishRequest request, @AuthenticationPrincipal Jwt token) {

        // Not request.channelHandle() — that field no longer exists. A claim cannot be
        // edited by the caller without breaking a signature they cannot reproduce.
        var handle = token.getClaimAsString("channel");
        if (handle == null || handle.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "This token carries no channel claim, so it cannot publish");
        }

        // NO call to identity-service. Episode 6's version of this method asked whether
        // the channel existed before writing; that question is already answered by the
        // token, which was signed by the service that OWNS channels. Asking again would
        // be paying a round trip to re-derive something we were handed proof of.
        //
        // The effect is measurable and it is this episode's best demonstration: publishing
        // keeps working while identity-service is down, where episode 6 returned 503.
        // Reads still compose live data and still fail, because a page of videos needs
        // channels the caller's token says nothing about.
        var channel = new ChannelResponse(null, handle, token.getClaimAsString("channelName"), 0);

        var saved = videos.save(
                new Video(request.title(), handle, request.durationSeconds(), 0, Instant.now()));
        return ResponseEntity.status(HttpStatus.CREATED).body(VideoResponse.of(saved, channel));
    }

    public record PublishRequest(@NotBlank String title, @Min(1) int durationSeconds) {}
}
