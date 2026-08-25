package com.xtrimtube.monolith;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.AutoConfigureMockRestServiceServer;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;

/**
 * Episode 6: the video response is now ASSEMBLED from two sources instead of joined from
 * one row. identity-service is mocked here, so these stay unit-speed and need no ports.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMockRestServiceServer
@Transactional
@Import(TestTokens.class)
class VideoControllerTest {

    private static final String THREE_CHANNELS =
            """
            [{"id":1,"handle":"@xtrimprogramming","displayName":"XTrim Programming","subscriberCount":550},
             {"id":2,"handle":"@systemsdeepdive","displayName":"Systems Deep Dive","subscriberCount":128000},
             {"id":3,"handle":"@latencylab","displayName":"Latency Lab","subscriberCount":42500}]
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MockRestServiceServer identityService;

    /**
     * <b>The N+1 guard, and the most important test in this episode.</b>
     *
     * <p>Six videos across three channels must cost exactly ONE call to identity-service.
     * The naive composition — look up the channel for each video — would make six, and
     * each one is a network round trip now rather than a query. `ExpectedCount.once()`
     * plus `verify()` fails the moment a second request is made, so a future refactor
     * cannot quietly reintroduce the problem.
     */
    @Test
    void listComposesEveryVideoWithExactlyOneLookup() throws Exception {
        identityService
                .expect(ExpectedCount.once(), requestTo(Matchers.containsString("/api/channels?handles=")))
                .andRespond(withSuccess(THREE_CHANNELS, MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/videos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[0].channelDisplayName").isNotEmpty())
                .andExpect(jsonPath("$[5].channelDisplayName").isNotEmpty());

        identityService.verify();
    }

    /**
     * The counterpart to the guard above: `?compose=naive` really does make one call per
     * video. Six expectations, six requests — so the number quoted on camera is a measured
     * fact, not a guess about what the naive version "would" cost.
     */
    @Test
    void theNaiveCompositionMakesOneCallPerVideo() throws Exception {
        for (int i = 0; i < 6; i++) {
            identityService
                    .expect(ExpectedCount.once(), requestTo(Matchers.containsString("/api/channels/%40")))
                    .andRespond(withSuccess(
                            """
                            {"id":1,"handle":"@xtrimprogramming","displayName":"XTrim Programming","subscriberCount":550}
                            """,
                            MediaType.APPLICATION_JSON));
        }

        mvc.perform(get("/api/videos").param("compose", "naive"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));

        identityService.verify();
    }

    @Test
    void oneVideoComposesItsChannelFromTheOtherService() throws Exception {
        identityService
                .expect(ExpectedCount.once(), requestTo(Matchers.containsString("/api/channels/%40")))
                .andRespond(withSuccess(
                        """
                        {"id":1,"handle":"@xtrimprogramming","displayName":"XTrim Programming","subscriberCount":550}
                        """,
                        MediaType.APPLICATION_JSON));

        mvc.perform(get("/api/videos/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channelHandle").value("@xtrimprogramming"))
                // The half that came over the network.
                .andExpect(jsonPath("$.channelDisplayName").value("XTrim Programming"));

        identityService.verify();
    }

    /**
     * A case a SQL join could never produce: the referenced channel is simply not there.
     * The foreign key used to make this impossible; now it is Tuesday.
     */
    @Test
    void aVideoWhoseChannelIsGoneStillRenders() throws Exception {
        identityService
                .expect(ExpectedCount.once(), requestTo(Matchers.containsString("/api/channels/%40")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        mvc.perform(get("/api/videos/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channelDisplayName").value("(unknown channel)"));
    }

    /**
     * Episode 7: publishing makes <b>no network call at all</b>. Everything it needs — who
     * is asking, which channel, what that channel is called — arrived in the token. The
     * mock server is deliberately given no expectations, so any request would fail the
     * test rather than being quietly satisfied.
     */
    @Test
    void publishesWithoutAskingIdentityServiceAnything() throws Exception {
        var body = """
                {"title":"Database per service","durationSeconds":960}
                """;

        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + TestTokens.validTokenFor("@xtrimprogramming"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                // The handle was never in the request — it came out of the signed claim.
                .andExpect(jsonPath("$.channelHandle").value("@xtrimprogramming"))
                .andExpect(jsonPath("$.channelDisplayName").value("XTrim Programming"));

        identityService.verify(); // no requests were expected, and none were made
    }

    /**
     * A behaviour that CHANGED in episode 7, and the honest cost of not making that call.
     *
     * <p>Episode 6 refused to publish to a channel identity-service did not know about,
     * because it asked first. Now the token is the authority, so a handle whose channel has
     * since been deleted still writes — an orphan bounded by the token's lifetime. That is
     * the same class of gap episode 6 named around its check-then-write, narrowed to the
     * TTL, and it is what buys the write path its independence.
     */
    @Test
    void publishesToAChannelThatNoLongerExistsBecauseTheTokenSaidSo() throws Exception {
        var body = """
                {"title":"Orphan","durationSeconds":60}
                """;

        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + TestTokens.validTokenFor("@nobody"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channelHandle").value("@nobody"));

        identityService.verify();
    }

    /**
     * The availability bill, as a test. When identity-service cannot be reached, the video
     * list fails — it has to, because half of every response lives in a database this
     * process cannot read. What we control is whether the failure tells the truth: 503
     * ("a dependency is missing"), not 500 ("this service is broken").
     */
    @Test
    void saysServiceUnavailableWhenIdentityCannotBeReached() throws Exception {
        identityService
                .expect(ExpectedCount.once(), requestTo(Matchers.containsString("/api/channels?handles=")))
                .andRespond(request -> {
                    throw new ResourceAccessException("Connection refused: no further information");
                });

        mvc.perform(get("/api/videos"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.dependency").value("identity-service"));
    }

    @Test
    void returns404ForAnUnknownVideo() throws Exception {
        mvc.perform(get("/api/videos/999999")).andExpect(status().isNotFound());
    }
}
