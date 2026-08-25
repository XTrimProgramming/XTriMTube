package com.xtrimtube.identity.token;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Mints the platform's access tokens. <b>The only thing that can.</b>
 *
 * <h2>Why RS256 and not a shared secret</h2>
 *
 * With HMAC (HS256) there is one secret, and every service that holds it can both verify
 * tokens and create them. That sounds convenient until you ask the question that matters
 * after an incident: <i>who issued this token?</i> With a shared secret the answer is
 * "any of the eleven services that had the key, or anyone who read it out of any one of
 * their configs". There is no such thing as a service that can only check.
 *
 * <p>RSA splits the capability in two. The private key never leaves this process, so
 * minting is something exactly one service can do. Everyone else gets the public half and
 * is structurally incapable of forging anything, no matter how compromised it is.
 *
 * <h2>Why the key is generated at boot</h2>
 *
 * A real deployment loads this from a secret manager or an HSM and rotates it on a
 * schedule. This one generates a fresh keypair every time it starts, for a blunt reason:
 * a private key committed to a public teaching repository would be malpractice, and a
 * fake one is worse, because it looks like a pattern worth copying.
 *
 * <p>Restarting therefore rotates the key, and what happens next was measured rather than
 * assumed — the result is not the tidy one you would expect:
 *
 * <ul>
 *   <li><b>New tokens work immediately.</b> They carry a {@code kid} the monolith has never
 *       seen, so it refetches this service's key set and carries on. No restart of the
 *       monolith, no config change, no coordination. Rotation is genuinely free.</li>
 *   <li><b>Old tokens keep working too</b>, which is the surprise. The monolith cached the
 *       previous public key and has no way to learn that we threw it away, so it goes on
 *       accepting signatures from a key that no longer exists here until its cache expires.</li>
 * </ul>
 *
 * <p>So a key, like a token, cannot be withdrawn on demand. That is the same limitation
 * twice, and it is the honest shape of this whole design: stateless systems buy their
 * availability and their speed by giving up the ability to take something back quickly.
 * Episode 8 buys some of it back, deliberately and at a cost.
 */
@Component
public class TokenSigner {

    private final RSAKey key;
    private final RSASSASigner signer;
    private final String issuer;
    private final Duration defaultTtl;

    public TokenSigner(
            @Value("${xtrimtube.jwt.issuer:http://localhost:8081}") String issuer,
            @Value("${xtrimtube.jwt.ttl:PT15M}") Duration defaultTtl) {
        this.issuer = issuer;
        this.defaultTtl = defaultTtl;
        try {
            // The key id is what lets a verifier pick the right key — and what makes
            // rotation possible without a coordinated restart of everything.
            this.key = new RSAKeyGenerator(2048)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyIDFromThumbprint(true)
                    .generate();
            this.signer = new RSASSASigner(this.key);
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not generate a signing key", e);
        }
    }

    /**
     * A signed access token for this user.
     *
     * <p>The claims are the whole point. {@code sub} says who, {@code channel} says what
     * they may publish to, {@code exp} says for how long — and because the payload is
     * signed, a verifier can trust all three without asking this service anything. The
     * claims ARE the session; there is no row anywhere that corresponds to this token.
     *
     * <p>Keep the claim set small. Every request in the system will carry this in a
     * header, so a fat token is a tax on every call, and anything you put in it is stale
     * from the moment it is signed.
     */
    public String issue(String subject, String channelHandle, String channelName, Duration ttl) {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .issuer(issuer)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl == null ? defaultTtl : ttl)))
                .claim("channel", channelHandle)
                // The display name travels too, so a service acting on this token needs
                // NOTHING from us — not even a name lookup. It is a snapshot: rename the
                // channel and tokens already issued keep the old name until they expire.
                // That staleness is the price of not making a network call, and the TTL
                // is what bounds it.
                .claim("channelName", channelName)
                .build();

        var header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(key.getKeyID())
                .build();

        var jwt = new SignedJWT(header, claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign the token", e);
        }
        return jwt.serialize();
    }

    public Duration defaultTtl() {
        return defaultTtl;
    }

    /**
     * The <b>public</b> half, in the shape every JWT library already knows how to read.
     *
     * <p>{@code toPublicJWK()} is doing the load-bearing work: it strips the private
     * exponent and the primes, so what is published here can verify a signature and can
     * never create one. Serving this by mistake with the private material in it would
     * hand every reader the ability to mint tokens as anyone.
     */
    public Map<String, Object> publicJwks() {
        return new JWKSet(key.toPublicJWK()).toJSONObject();
    }
}
