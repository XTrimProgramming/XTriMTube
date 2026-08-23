package com.xtrimtube.monolith.channel;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The switch traffic shifts on.
 *
 * <p>One boolean decides whether channel requests are served from the monolith's own
 * tables or forwarded to identity-service. Both paths exist at once — that is the
 * strangler fig: the old code is not deleted until the new path has proven itself, and
 * going back is a flip rather than a rollback.
 *
 * <p><b>In production this is not a boolean in memory.</b> It is a feature-flag service, a
 * gateway route weight, or a percentage in a service mesh — usually shifting 1% of traffic
 * before 100%. The mechanism differs; the shape does not, and the shape is what matters:
 * two implementations behind one address, with something outside the code choosing.
 *
 * <p>{@code volatile} because the flip happens on an HTTP worker thread and is read on
 * every other one.
 */
@Component
public class ChannelRouting {

    private volatile boolean remote;

    public ChannelRouting(@Value("${xtrimtube.identity.remote:false}") boolean initial) {
        this.remote = initial;
    }

    public boolean isRemote() {
        return remote;
    }

    public void useRemote(boolean value) {
        this.remote = value;
    }

    /** What the {@code X-Served-By} header reports, so a caller can see the shift. */
    public String servedBy() {
        return remote ? "identity-service" : "monolith";
    }
}
