package com.xtrimtube.monolith;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ChannelControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void listsSeededChannels() throws Exception {
        mvc.perform(get("/api/channels"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void findsAChannelByHandle() throws Exception {
        mvc.perform(get("/api/channels/@xtrimprogramming"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("XTrim Programming"))
                .andExpect(jsonPath("$.subscriberCount").value(550));
    }

    @Test
    void returns404ForAnUnknownHandle() throws Exception {
        mvc.perform(get("/api/channels/@ghost")).andExpect(status().isNotFound());
    }
}
