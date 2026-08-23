package com.xtrimtube.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xtrimtube.identity.channel.Channel;
import com.xtrimtube.identity.channel.ChannelRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ChannelEndpointsTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ChannelRepository channels;

    @BeforeEach
    void seed() {
        if (channels.count() == 0) {
            channels.save(new Channel("@xtrimprogramming", "XTrim Programming", 550));
            channels.save(new Channel("@systemsdeepdive", "Systems Deep Dive", 128_000));
        }
    }

    @Test
    void listsChannels() throws Exception {
        mvc.perform(get("/api/channels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    /**
     * The response shape must match the monolith's field for field — the monolith proxies
     * to this service, and a caller must not be able to tell which one answered.
     */
    @Test
    void servesOneChannelInTheSameShapeTheMonolithDid() throws Exception {
        mvc.perform(get("/api/channels/@xtrimprogramming"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.handle").value("@xtrimprogramming"))
                .andExpect(jsonPath("$.displayName").value("XTrim Programming"))
                .andExpect(jsonPath("$.subscriberCount").value(550));
    }

    @Test
    void returns404ForAnUnknownHandle() throws Exception {
        mvc.perform(get("/api/channels/@ghost")).andExpect(status().isNotFound());
    }

    @Test
    void whoamiIdentifiesADifferentServiceFromTheMonolith() throws Exception {
        mvc.perform(get("/api/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application").value("identity-service"))
                .andExpect(jsonPath("$.pid").isNumber())
                .andExpect(jsonPath("$.contexts.length()").value(1))
                .andExpect(jsonPath("$.contexts[0]").value("channels"));
    }
}
