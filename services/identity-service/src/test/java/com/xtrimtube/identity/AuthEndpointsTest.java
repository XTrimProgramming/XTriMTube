package com.xtrimtube.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Episode 7: this service now issues the platform's tokens.
 *
 * <p>The test that matters most is {@link #theTokenVerifiesAgainstThePublishedPublicKey()}.
 * Everything else here checks this service against itself; that one checks the actual
 * contract with the rest of the platform, using nothing but the JWKS document a stranger
 * could fetch.
 */
@SpringBootTest
@AutoConfigureMockMvc
// Episode 8: logging in now also issues a refresh token, so even these tests need the
// token store. The in-memory one keeps `mvn test` free of containers.
@Import(InMemoryTokenStore.class)
class AuthEndpointsTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private static final String LOGIN =
            """
            {"email":"creator@xtrimtube.dev","password":"supersecret1"}
            """;

    @Test
    void logsInASeededCreatorAndReturnsATokenForTheirChannel() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.channel").value("@xtrimprogramming"));
    }

    /**
     * The claims are the session. Nothing in any database corresponds to this token, so
     * whatever a verifier needs to know has to be in here.
     */
    @Test
    void theTokenCarriesTheClaimsAVerifierNeeds() throws Exception {
        var jwt = SignedJWT.parse(login());
        var claims = jwt.getJWTClaimsSet();

        assertThat(claims.getSubject()).isEqualTo("creator@xtrimtube.dev");
        assertThat(claims.getStringClaim("channel")).isEqualTo("@xtrimprogramming");
        assertThat(claims.getIssuer()).isEqualTo("http://localhost:8081");
        assertThat(claims.getExpirationTime()).isAfter(claims.getIssueTime());
        // The key id is what makes rotation possible without coordinating a restart.
        assertThat(jwt.getHeader().getKeyID()).isNotBlank();
        assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
    }

    /**
     * <b>The contract with every other service.</b> Fetch the public key set the way the
     * monolith does, and verify a real token with it — no shared secret, no private
     * material, no call back to this service beyond the one public document.
     */
    @Test
    void theTokenVerifiesAgainstThePublishedPublicKey() throws Exception {
        var body = mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        var publicKey = (RSAKey) JWKSet.parse(body).getKeys().get(0);
        var jwt = SignedJWT.parse(login());

        assertThat(jwt.verify(new RSASSAVerifier(publicKey))).isTrue();
    }

    /**
     * A public key set that leaks the private exponent would hand every reader the ability
     * to mint tokens as anybody. This asserts the absence, because that is the failure that
     * would never show up as a broken test elsewhere.
     */
    @Test
    void theJwksExposesNoPrivateMaterial() throws Exception {
        mvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].kid").isNotEmpty())
                .andExpect(jsonPath("$.keys[0].n").isNotEmpty())
                .andExpect(jsonPath("$.keys[0].e").isNotEmpty())
                // the private exponent and the primes
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist())
                .andExpect(jsonPath("$.keys[0].q").doesNotExist());
    }

    @Test
    void rejectsAWrongPassword() throws Exception {
        var body = """
                {"email":"creator@xtrimtube.dev","password":"not-the-password"}
                """;
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    /**
     * An unknown email must fail exactly like a wrong password. Any difference — status,
     * message, even timing — turns this endpoint into a way to enumerate who has an account.
     */
    @Test
    void rejectsAnUnknownEmailTheSameWayAsAWrongPassword() throws Exception {
        var body = """
                {"email":"nobody@xtrimtube.dev","password":"supersecret1"}
                """;
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registersANewCreatorAndRefusesADuplicateEmail() throws Exception {
        var body =
                """
                {"email":"newbie@xtrimtube.dev","password":"supersecret1","channelHandle":"@newbie"}
                """;

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.channel").value("@newbie"));

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    /**
     * <b>Authorization at the point of issue.</b> A channel already claimed by somebody
     * must not be claimable again — otherwise anyone can register naming a channel they do
     * not own, and this service will hand them a signed token saying they do. Every
     * downstream service would then correctly honour it, because the signature is perfect
     * and the claim is a lie we minted ourselves.
     *
     * <p>Verifying a token is arithmetic; deciding what may go INTO one is a policy
     * decision, and it belongs here, at the only place that can make it.
     */
    @Test
    void refusesToRegisterAChannelSomeoneElseAlreadyOwns() throws Exception {
        var body =
                """
                {"email":"attacker@evil.dev","password":"supersecret1","channelHandle":"@xtrimprogramming"}
                """;

        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
    }

    @Test
    void refusesAShortPassword() throws Exception {
        var body = """
                {"email":"weak@xtrimtube.dev","password":"short","channelHandle":"@weak"}
                """;
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    /** The demo affordance that lets the episode film a token expiring. */
    @Test
    void canIssueADeliberatelyShortLivedTokenForTheDemo() throws Exception {
        var response = mvc.perform(post("/api/auth/login?ttlSeconds=5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(LOGIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(5))
                .andReturn()
                .getResponse()
                .getContentAsString();

        var claims = SignedJWT.parse(token(response)).getJWTClaimsSet();
        var lifetime = claims.getExpirationTime().getTime() - claims.getIssueTime().getTime();
        assertThat(lifetime).isLessThanOrEqualTo(5_000L);
    }

    private String login() throws Exception {
        var response = mvc.perform(
                        post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return token(response);
    }

    private String token(String responseBody) throws ParseException, java.io.IOException {
        return json.readTree(responseBody).get("accessToken").asText();
    }
}
