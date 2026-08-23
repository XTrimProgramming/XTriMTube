package com.xtrimtube.monolith.channel;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * The monolith calling the service that owns channels.
 *
 * <p>This class is where the extraction stops being free. In episode 2 the same lookup was
 * a method call that either returned or threw. It is now a network request that can also
 * time out, refuse the connection, or answer slowly — three failure modes that did not
 * exist then and are not handled here on purpose.
 *
 * <p>Retries, timeouts and circuit breakers are the reliability season (episodes 47–48).
 * Adding them now would bury the pattern this episode is about, and pretending the
 * problem does not exist would be worse than either.
 */
@Component
public class RemoteChannelClient {

    private final RestClient http;

    public RemoteChannelClient(RestClient.Builder builder,
                               @Value("${xtrimtube.identity.base-url:http://localhost:8081}") String baseUrl) {
        this.http = builder.baseUrl(baseUrl).build();
    }

    public List<ChannelResponse> list() {
        return http.get().uri("/api/channels").retrieve().body(new ChannelListType());
    }

    /**
     * ONE call for many handles — the fix for the N+1 that composing a page of videos
     * would otherwise cause.
     *
     * <p>An empty request is answered without touching the network at all: asking another
     * service for nothing is a round trip that can still fail.
     */
    public List<ChannelResponse> byHandles(List<String> handles) {
        if (handles == null || handles.isEmpty()) {
            return List.of();
        }
        return http.get()
                .uri(uri -> uri.path("/api/channels").queryParam("handles", handles).build())
                .retrieve()
                .body(new ChannelListType());
    }

    public ChannelResponse byHandle(String handle) {
        return http.get()
                .uri("/api/channels/{handle}", handle)
                .retrieve()
                .onStatus(status -> status.value() == HttpStatus.NOT_FOUND.value(),
                        (request, response) -> {
                            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No channel " + handle);
                        })
                .body(ChannelResponse.class);
    }

    /**
     * Null instead of an exception, for the composition path: a video whose channel has
     * gone is a rendering decision, not an error for the whole request. A join could never
     * return this case, which is exactly why it needs handling now.
     */
    public ChannelResponse byHandleOrNull(String handle) {
        try {
            return byHandle(handle);
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                return null;
            }
            throw e;
        }
    }

    /** Named type rather than an inline generic, so the list element type survives erasure. */
    private static final class ChannelListType
            extends org.springframework.core.ParameterizedTypeReference<List<ChannelResponse>> {}
}
