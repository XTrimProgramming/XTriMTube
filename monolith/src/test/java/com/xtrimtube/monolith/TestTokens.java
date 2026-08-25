package com.xtrimtube.monolith;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * A stand-in for identity-service's signing key, so the monolith's tests can mint real
 * tokens without a running service or a network fetch.
 *
 * <p>Deliberately <b>not</b> a mocked {@code JwtDecoder}. A mock would happily accept a
 * token we handed it and would prove nothing about the property this episode is selling —
 * that a tampered or wrongly-signed token is rejected by arithmetic rather than by trust.
 * These tests do the real signature check against a real key; only the key's provenance
 * differs from production.
 *
 * <p>{@link #OTHER} exists to answer the question a viewer should be asking: what stops
 * anyone from signing their own token? It is a perfectly valid RSA key that simply is not
 * the one the decoder trusts.
 */
@TestConfiguration
public class TestTokens {

    /** The key the monolith trusts in tests — identity-service's stand-in. */
    private static final RSAKey TRUSTED = generate();

    /** A valid key that nobody trusts. Used to prove a forged token is rejected. */
    private static final RSAKey OTHER = generate();

    private static RSAKey generate() {
        try {
            return new RSAKeyGenerator(2048)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyIDFromThumbprint(true)
                    .generate();
        } catch (Exception e) {
            throw new IllegalStateException("Could not generate a test key", e);
        }
    }

    /**
     * Replaces the decoder that would otherwise fetch identity-service's JWKS. In
     * production this same class is built from the fetched key set — the verification path
     * under test is identical.
     */
    @Bean
    @Primary
    public JwtDecoder testJwtDecoder() throws Exception {
        // Same validators the real one uses (see JwtDecoderConfig) so the tests exercise
        // the same rules — only the key's provenance differs.
        var decoder = NimbusJwtDecoder.withPublicKey(TRUSTED.toRSAPublicKey()).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(java.time.Duration.ofSeconds(2)),
                new JwtIssuerValidator("http://localhost:8081")));
        return decoder;
    }

    public static String validTokenFor(String channelHandle) {
        return sign(TRUSTED, channelHandle, Duration.ofMinutes(15));
    }

    /** A token that is well-formed, unexpired, and signed by the wrong key. */
    public static String forgedTokenFor(String channelHandle) {
        return sign(OTHER, channelHandle, Duration.ofMinutes(15));
    }

    public static String expiredTokenFor(String channelHandle) {
        return sign(TRUSTED, channelHandle, Duration.ofSeconds(-30)); // well past the 2s skew
    }

    /** A token from the right issuer that simply does not say which channel it may use. */
    public static String tokenWithNoChannelClaim() {
        return sign(TRUSTED, null, Duration.ofMinutes(15));
    }

    /** A handle with no accompanying name — what a channel-less creator's token looks like. */
    public static String tokenWithHandleButNoName() {
        return sign(TRUSTED, "@nameless", Duration.ofMinutes(15), false);
    }

    /** Mirrors what identity-service puts in the claim, for the handles the demo uses. */
    private static String displayNameFor(String handle) {
        return switch (handle) {
            case "@xtrimprogramming" -> "XTrim Programming";
            case "@systemsdeepdive" -> "Systems Deep Dive";
            case "@latencylab" -> "Latency Lab";
            default -> handle;
        };
    }

    private static String sign(RSAKey key, String channelHandle, Duration ttl) {
        return sign(key, channelHandle, ttl, true);
    }

    private static String sign(RSAKey key, String channelHandle, Duration ttl, boolean withName) {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .subject("creator@xtrimtube.dev")
                .issuer("http://localhost:8081")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)));
        if (channelHandle != null) {
            claims.claim("channel", channelHandle);
            if (withName) {
                claims.claim("channelName", displayNameFor(channelHandle));
            }
        }
        var jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (Exception e) {
            throw new IllegalStateException("Could not sign a test token", e);
        }
        return jwt.serialize();
    }
}
