package com.xtrimtube.monolith;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.AutoConfigureMockRestServiceServer;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Episode 7: the monolith decides who you are without asking anyone.
 *
 * <p>Every rejection below is reached by arithmetic on a signature, in this process, with
 * no network involved. There is no identity-service running in these tests and no JWKS
 * fetch — which is the property the episode is about, demonstrated by the absence of any
 * mocking of a remote call.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMockRestServiceServer
@Transactional
@Import(TestTokens.class)
class PublishingRequiresATokenTest {

    private static final String BODY = """
            {"title":"Stateless auth","durationSeconds":720}
            """;

    @Autowired
    private MockMvc mvc;

    @Test
    void refusesToPublishWithoutTheToken() throws Exception {
        mvc.perform(post("/api/videos").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }

    /**
     * The question every viewer should ask: what stops me signing my own token? This one is
     * well-formed, unexpired, and carries exactly the claims it needs — it is simply signed
     * with a key the monolith does not trust. Without the private half of identity-service's
     * keypair, a forgery is arithmetic that does not check out.
     */
    @Test
    void refusesATokenSignedByTheWrongKey() throws Exception {
        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + TestTokens.forgedTokenFor("@xtrimprogramming"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Tampering, specifically: take a genuine token and change one character of the payload.
     * The signature covers the header and payload, so any edit invalidates it — which is why
     * a claim can be trusted even though the caller can read and retype the whole thing.
     */
    @Test
    void refusesATokenWhosePayloadHasBeenEdited() throws Exception {
        var genuine = TestTokens.validTokenFor("@xtrimprogramming");
        var parts = genuine.split("\\.");
        var tampered = parts[0] + "." + flipOneCharacter(parts[1]) + "." + parts[2];

        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + tampered)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Expiry is the only revocation a stateless token has. Nothing was looked up to reach
     * this 401 — the deadline travels inside the token itself.
     */
    @Test
    void refusesAnExpiredToken() throws Exception {
        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + TestTokens.expiredTokenFor("@xtrimprogramming"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized());
    }

    /**
     * Authenticated is not the same as allowed. This token is genuine and its signature is
     * perfect; it just does not say which channel the holder may publish to, so the answer
     * is 403 — "I know who you are, and no" — rather than 401.
     */
    @Test
    void refusesAGenuineTokenThatCarriesNoChannelClaim() throws Exception {
        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + TestTokens.tokenWithNoChannelClaim())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());
    }

    /**
     * A token can name a channel without naming its display name — a creator who registered
     * before their channel existed, for instance. The write must still succeed and must not
     * put a bare null in the response where every other path puts "(unknown channel)".
     */
    @Test
    void publishesWithAHandleThatHasNoDisplayName() throws Exception {
        mvc.perform(post("/api/videos")
                        .header("Authorization", "Bearer " + TestTokens.tokenWithHandleButNoName())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channelDisplayName").value("(unknown channel)"));
    }

    /** Reading the catalogue never needed an account and still does not. */
    @Test
    void readingStaysPublic() throws Exception {
        mvc.perform(get("/api/whoami")).andExpect(status().isOk());
    }

    private static String flipOneCharacter(String payload) {
        var middle = payload.length() / 2;
        var replacement = payload.charAt(middle) == 'A' ? 'B' : 'A';
        return payload.substring(0, middle) + replacement + payload.substring(middle + 1);
    }
}
