package com.xtrimtube.monolith;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.xtrimtube.monolith.channel.ChannelController;
import com.xtrimtube.monolith.channel.ChannelRouting;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.AutoConfigureMockRestServiceServer;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The episode's claim, asserted: the same URL returns the same body on either side of the
 * switch, and only the {@code X-Served-By} header reveals which one answered.
 *
 * <p>The remote side is a {@link MockRestServiceServer} rather than a running
 * identity-service, so this stays a unit-speed test with no ports and no Docker. That the
 * two really do agree in the wild is proven by the live demo in the episode.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMockRestServiceServer
class StranglerRoutingTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ChannelRouting routing;

    @Autowired
    private MockRestServiceServer identityService;

    @AfterEach
    void backToTheMonolith() {
        // The switch is process-wide state; leaving it flipped would leak into other tests.
        routing.useRemote(false);
    }

    @Test
    void servesFromTheMonolithBeforeTheShift() throws Exception {
        mvc.perform(get("/api/channels/@xtrimprogramming"))
                .andExpect(status().isOk())
                .andExpect(header().string(ChannelController.SERVED_BY, "monolith"))
                .andExpect(jsonPath("$.handle").value("@xtrimprogramming"))
                .andExpect(jsonPath("$.displayName").value("XTrim Programming"))
                .andExpect(jsonPath("$.subscriberCount").value(550));
    }

    @Test
    void servesFromIdentityServiceAfterTheShift_withAnIdenticalBody() throws Exception {
        identityService
                // %40, not "@": RestClient percent-encodes the path variable. Worth
                // knowing — a handle that reads fine in a browser does not travel over
                // the wire unchanged, and identity-service has to decode it back.
                .expect(requestTo("http://localhost:8081/api/channels/%40xtrimprogramming"))
                .andRespond(withSuccess(
                        """
                        {"id":1,"handle":"@xtrimprogramming","displayName":"XTrim Programming","subscriberCount":550}
                        """,
                        MediaType.APPLICATION_JSON));

        routing.useRemote(true);

        mvc.perform(get("/api/channels/@xtrimprogramming"))
                .andExpect(status().isOk())
                .andExpect(header().string(ChannelController.SERVED_BY, "identity-service"))
                // Field for field, the same answer the monolith gave above.
                .andExpect(jsonPath("$.handle").value("@xtrimprogramming"))
                .andExpect(jsonPath("$.displayName").value("XTrim Programming"))
                .andExpect(jsonPath("$.subscriberCount").value(550));

        identityService.verify();
    }

    @Test
    void theAdminEndpointShiftsTrafficWithoutARestart() throws Exception {
        assertThat(routing.isRemote()).isFalse();

        mvc.perform(post("/api/admin/routing/identity").param("remote", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channelsServedBy").value("identity-service"));

        assertThat(routing.isRemote()).isTrue();
    }
}
