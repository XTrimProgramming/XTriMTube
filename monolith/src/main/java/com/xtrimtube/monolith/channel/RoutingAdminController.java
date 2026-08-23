package com.xtrimtube.monolith.channel;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Flips the routing switch without a restart, so traffic shifting can be shown live
 * rather than described.
 *
 * <p>A restart-to-switch demo would prove that configuration works, which nobody doubts.
 * The interesting claim is that the shift happens <i>while the system is serving</i>, and
 * that requires flipping it in flight.
 *
 * <p>This endpoint has no authentication because it is a teaching artifact on a laptop.
 * A real one is an operations control with an audit trail — and in most production
 * systems the decision does not live in the application at all, but in a feature-flag
 * service or the gateway in front of it.
 */
@RestController
@RequestMapping("/api/admin/routing")
public class RoutingAdminController {

    private final ChannelRouting routing;

    public RoutingAdminController(ChannelRouting routing) {
        this.routing = routing;
    }

    @PostMapping("/identity")
    public RoutingState shift(@RequestParam boolean remote) {
        routing.useRemote(remote);
        return new RoutingState(routing.servedBy(), remote);
    }

    public record RoutingState(String channelsServedBy, boolean remote) {}
}
