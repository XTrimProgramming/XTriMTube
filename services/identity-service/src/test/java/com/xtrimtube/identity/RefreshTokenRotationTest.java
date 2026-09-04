package com.xtrimtube.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Episode 8: buying back the revocation episode 7 gave up.
 *
 * <p>The test that matters is {@link #replayingASpentTokenRevokesTheWholeFamily()}. Rotation on
 * its own is close to decorative — it narrows the window but still lets a thief who refreshes
 * first keep the account. Detecting the reuse is what turns it into a defence.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(InMemoryTokenStore.class)
class RefreshTokenRotationTest {

    private static final String LOGIN =
            """
            {"email":"creator@xtrimtube.dev","password":"supersecret1"}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Test
    void loggingInReturnsBothAnAccessTokenAndARefreshToken() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                // 60 seconds, not 15 minutes — the number that makes "cannot revoke" survivable.
                .andExpect(jsonPath("$.expiresInSeconds").value(60));
    }

    /**
     * The refresh token is opaque on purpose. An access token is a JWT so nobody has to look it
     * up; this one has no structure at all, because the only thing making it valid is a record
     * we can delete.
     */
    @Test
    void theRefreshTokenIsOpaqueRatherThanAJwt() throws Exception {
        var refresh = refreshTokenFrom(login());
        assertThat(refresh).doesNotContain(".");
        assertThat(refresh.length()).isGreaterThanOrEqualTo(40); // 32 bytes, base64url
    }

    @Test
    void refreshingReturnsANewPairAndKillsTheOldRefreshToken() throws Exception {
        var first = refreshTokenFrom(login());

        var rotated = mvc.perform(refreshWith(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(refreshTokenFrom(rotated)).isNotEqualTo(first);

        // Single use: the token we just spent is gone.
        mvc.perform(refreshWith(first)).andExpect(status().isUnauthorized());
    }

    /**
     * <b>The episode, as a test.</b>
     *
     * <p>A thief copies a refresh token. The real client rotates first, so the thief's copy is
     * already spent when they present it. We cannot tell the two apart from the request — so the
     * only safe response is to assume compromise and destroy the entire chain descending from
     * that login.
     *
     * <p>Note what the last assertion says: the <i>legitimate</i> user is logged out too. That is
     * not a bug to be fixed, it is the trade — an unnecessary sign-in beats an attacker holding a
     * session indefinitely.
     */
    @Test
    void replayingASpentTokenRevokesTheWholeFamily() throws Exception {
        var stolen = refreshTokenFrom(login());

        // The real client refreshes first and moves on.
        var legitimate = refreshTokenFrom(
                mvc.perform(refreshWith(stolen)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString());

        // The thief replays their copy.
        mvc.perform(refreshWith(stolen))
                .andExpect(status().isUnauthorized())
                // The response has to SAY why: the legitimate user is about to be signed out
                // and deserves to know it was a security response, not a glitch.
                .andExpect(jsonPath("$.reason").value("refresh_token_reuse_detected"))
                .andExpect(jsonPath("$.revokedFamily").isNotEmpty());

        // …and the real user's current token dies with it.
        mvc.perform(refreshWith(legitimate)).andExpect(status().isUnauthorized());
    }

    @Test
    void loggingOutRevokesTheFamilyForReal() throws Exception {
        var refresh = refreshTokenFrom(login());

        mvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refresh + "\"}"))
                .andExpect(status().isNoContent());

        mvc.perform(refreshWith(refresh)).andExpect(status().isUnauthorized());
    }

    /** Logout must not tell a caller whether the token existed — that is free reconnaissance. */
    @Test
    void loggingOutWithNonsenseStillSaysNothing() throws Exception {
        mvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"not-a-real-token\"}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void anUnknownRefreshTokenIsRejected() throws Exception {
        mvc.perform(refreshWith("completely-made-up")).andExpect(status().isUnauthorized());
    }

    /** Rotation has to hand back a token that actually works, not merely a new string. */
    @Test
    void theRotatedAccessTokenCarriesTheSameIdentity() throws Exception {
        var rotated = mvc.perform(refreshWith(refreshTokenFrom(login())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel").value("@xtrimprogramming"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        var claims = com.nimbusds.jwt.SignedJWT.parse(
                json.readTree(rotated).get("accessToken").asText()).getJWTClaimsSet();
        assertThat(claims.getSubject()).isEqualTo("creator@xtrimtube.dev");
        assertThat(claims.getStringClaim("channel")).isEqualTo("@xtrimprogramming");
    }

    private org.springframework.test.web.servlet.RequestBuilder refreshWith(String token) {
        return post("/api/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}");
    }

    private String login() throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String refreshTokenFrom(String body) throws Exception {
        return json.readTree(body).get("refreshToken").asText();
    }
}
