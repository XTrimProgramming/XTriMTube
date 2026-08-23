package com.xtrimtube.identity.channel;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Resets the lookup counter, so the N+1 demo can be run twice on camera and compared.
 *
 * <p>A teaching artifact, like the counter it resets. Real metrics are cumulative and you
 * read a rate off a dashboard (episode 55); here we want two clean numbers side by side.
 */
@RestController
@RequestMapping("/api/admin/lookups")
public class LookupAdminController {

    @PostMapping("/reset")
    public Reset reset() {
        ChannelController.resetLookups();
        return new Reset(ChannelController.lookups());
    }

    public record Reset(long channelLookups) {}
}
