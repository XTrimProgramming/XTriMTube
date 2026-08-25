package com.xtrimtube.monolith;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * How the monolith checks a token — and the two defaults that are worth overriding.
 *
 * <h2>Verify the issuer, not just the signature</h2>
 *
 * A valid signature only proves the token was minted by <i>someone whose key we fetched</i>.
 * The {@code iss} claim is what pins it to the issuer we meant. Checking it costs a string
 * comparison and closes the door on a token minted for a different system entirely being
 * replayed against this one.
 *
 * <h2>Clock skew is real, and its default is 60 seconds</h2>
 *
 * Two machines never agree on the time. Every JWT validator therefore allows some leeway
 * around {@code exp}, and Spring's default is a full minute — so a token that expired 30
 * seconds ago is still accepted, by design. That is a sensible production default and it
 * is exactly the sort of thing you discover at the worst possible moment if nobody told
 * you it existed.
 *
 * <p>This service tightens it to two seconds, which is defensible on a single machine
 * where both clocks are the same clock, and which is what makes a token's expiry
 * observable in a demo rather than something you take on faith. In a real deployment,
 * leave it near the default and run NTP.
 */
@Configuration
public class JwtDecoderConfig {

    @Bean
    public JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
            @Value("${xtrimtube.jwt.issuer:http://localhost:8081}") String issuer,
            @Value("${xtrimtube.jwt.clock-skew:PT2S}") Duration clockSkew) {

        var decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(clockSkew), issuerCheck(issuer)));
        return decoder;
    }

    private OAuth2TokenValidator<Jwt> issuerCheck(String issuer) {
        return new JwtIssuerValidator(issuer);
    }
}
