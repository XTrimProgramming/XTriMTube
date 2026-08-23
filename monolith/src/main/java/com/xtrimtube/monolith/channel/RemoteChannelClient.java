package com.xtrimtube.monolith.channel;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/**
 * The monolith calling the service that used to be part of it.
 *
 * <p>This class is where the extraction stops being free. In episode 2 the same lookup was
 * a method call that either returned or threw. It is now a network request that can also
 * time out, refuse the connection, or answer slowly — three failure modes that did not
 * exist last episode and are not handled here on purpose.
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

    public ChannelResponse byHandle(String handle) {
        return http.get()
                .uri("/api/channels/{handle}", handle)
                .retrieve()
                // A 404 from the service is a real answer, not a transport failure — pass
                // it through unchanged so the caller sees what it always saw. (onStatus
                // belongs after retrieve(); RestClient exposes it on the response spec.)
                .onStatus(status -> status.value() == HttpStatus.NOT_FOUND.value(),
                        (request, response) -> {
                            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No channel " + handle);
                        })
                .body(ChannelResponse.class);
    }

    /** Named type rather than an inline generic, so the list element type survives erasure. */
    private static final class ChannelListType
            extends org.springframework.core.ParameterizedTypeReference<List<ChannelResponse>> {}
}
