package com.xtrimtube.monolith;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may do what — and, more interestingly, how this service answers that question
 * without talking to anyone.
 *
 * <h2>There is no session</h2>
 *
 * {@code SessionCreationPolicy.STATELESS} is not a micro-optimisation, it is the design.
 * Spring would otherwise create an {@code HttpSession} on first authentication, which
 * would pin the caller to this instance and mean scaling out needs sticky sessions or a
 * replicated session store — the shared-state problem episode 6 just finished removing.
 * With no session, any instance of this service can serve any request, because everything
 * it needs to know arrived in the token.
 *
 * <h2>Nothing here calls identity-service</h2>
 *
 * The token is verified by checking a signature against a cached public key. No lookup,
 * no round trip, no dependency on identity-service being awake. That is the whole
 * difference from episode 6, where composing a video list needed the other service to
 * answer and returned 503 when it could not.
 *
 * <h2>Reads stay public; everything else must prove itself</h2>
 *
 * The rule is stated as "every GET under /api is public, anything else needs a token",
 * rather than "this one endpoint needs a token". The difference only shows up in the
 * future: with the second wording, the next episode that adds a write endpoint gets a
 * publicly writable one for free and nobody notices until someone uses it. The fallback
 * has to be the closed case, or the config is a list of things you happened to remember.
 *
 * <p>A viewer browsing videos is not a user of this system in any sense that needs an
 * account, which is why reading is open at all.
 *
 * <p>CSRF is disabled because there is no cookie and no browser form here. A token in an
 * {@code Authorization} header is not sent automatically by a browser, so the attack CSRF
 * defends against cannot happen. Turning it off for an API that used cookies would be a
 * serious mistake, which is why it is worth stating the reason rather than the setting.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain api(HttpSecurity http) throws Exception {
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Reading the catalogue is public — videos, channels, whoami.
                        .requestMatchers(HttpMethod.GET, "/api/**").permitAll()
                        // Dev affordances. The H2 console only exists on the default
                        // profile; under `docker` it is switched off entirely.
                        .requestMatchers("/h2-console/**", "/error").permitAll()
                        // Anything else — today's POST /api/videos, and whatever a later
                        // episode adds — has to bring a token.
                        .anyRequest().authenticated())
                // The H2 console renders in frames, which Spring Security blocks by
                // default. Same-origin only, and only relevant where the console exists.
                .headers(h -> h.frameOptions(f -> f.sameOrigin()))
                // `Customizer.withDefaults()` here means: decode a Bearer token using the
                // JWKS URI in application.yml. That one line is the entire integration.
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .build();
    }
}
