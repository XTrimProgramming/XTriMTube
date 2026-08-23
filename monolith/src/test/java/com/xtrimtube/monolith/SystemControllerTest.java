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
class SystemControllerTest {

    @Autowired
    private MockMvc mvc;

    /**
     * Episode 6's claim, asserted: this process owns videos and nothing else. Channels are
     * still served from this address, but only by forwarding — the data belongs to another
     * service with another database.
     */
    @Test
    void reportsThatItOwnsVideosAndOnlyProxiesChannels() throws Exception {
        mvc.perform(get("/api/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application").value("xtrimtube-monolith"))
                .andExpect(jsonPath("$.pid").isNumber())
                .andExpect(jsonPath("$.owns.length()").value(1))
                .andExpect(jsonPath("$.owns[0]").value("videos"))
                .andExpect(jsonPath("$.proxies.length()").value(1))
                .andExpect(jsonPath("$.proxies[0]").value("channels -> identity-service"));
    }

    /**
     * The database line is DERIVED from the live connection, not hardcoded — so it stays
     * true when the `docker` profile points the same code at Postgres. Tests run on the
     * default profile, so what it must report here is H2, in-process.
     */
    @Test
    void reportsTheDatabaseItIsActuallyConnectedTo() throws Exception {
        mvc.perform(get("/api/whoami"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.database").value(org.hamcrest.Matchers.containsString("H2")))
                .andExpect(jsonPath("$.database").value(org.hamcrest.Matchers.containsString("jdbc:h2:mem")))
                .andExpect(jsonPath("$.database").value(org.hamcrest.Matchers.containsString("in-process")));
    }
}
