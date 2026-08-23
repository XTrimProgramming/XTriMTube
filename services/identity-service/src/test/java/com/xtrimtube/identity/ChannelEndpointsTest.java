package com.xtrimtube.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xtrimtube.identity.channel.ChannelController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * identity-service owns the channels now, and seeds them itself — episode 5's version of
 * this test had to insert rows by hand because the monolith's seeder owned the table.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ChannelEndpointsTest {

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void resetCounter() {
        ChannelController.resetLookups();
    }

    @Test
    void listsTheChannelsItSeededItself() throws Exception {
        mvc.perform(get("/api/channels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    /**
     * The batch lookup — what keeps the monolith's video list from making one call per
     * video. Three handles, one request.
     */
    @Test
    void looksUpManyHandlesInOneCall() throws Exception {
        mvc.perform(get("/api/channels")
                        .param("handles", "@xtrimprogramming", "@latencylab"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        assertThat(ChannelController.lookups()).isEqualTo(1);
    }

    /**
     * A stale handle must not fail the whole batch. A page of videos where one channel was
     * deleted should still render the other five.
     */
    @Test
    void unknownHandlesAreOmittedRatherThanFailingTheBatch() throws Exception {
        mvc.perform(get("/api/channels").param("handles", "@xtrimprogramming", "@ghost"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].handle").value("@xtrimprogramming"));
    }

    @Test
    void servesOneChannelInTheSameShapeTheMonolithDid() throws Exception {
        mvc.perform(get("/api/channels/@xtrimprogramming"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.handle").value("@xtrimprogramming"))
                .andExpect(jsonPath("$.displayName").value("XTrim Programming"))
                .andExpect(jsonPath("$.subscriberCount").value(550));
    }

    @Test
    void returns404ForAnUnknownHandle() throws Exception {
        mvc.perform(get("/api/channels/@ghost")).andExpect(status().isNotFound());
    }

    @Test
    void whoamiReportsItsOwnDatabaseAndTheLookupCount() throws Exception {
        mvc.perform(get("/api/channels/@latencylab")).andExpect(status().isOk());

        mvc.perform(get("/api/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application").value("identity-service"))
                .andExpect(jsonPath("$.channelLookups").value(1))
                .andExpect(jsonPath("$.database").value(org.hamcrest.Matchers.containsString("owned by identity-service")));
    }
}
