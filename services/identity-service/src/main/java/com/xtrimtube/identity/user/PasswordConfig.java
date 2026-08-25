package com.xtrimtube.identity.user;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Bcrypt, at the default strength of 10.
 *
 * <p>Declared by hand rather than inherited from a Spring Security auto-configuration,
 * because this service deliberately does not have Spring Security on the classpath — it
 * issues tokens, it does not guard endpoints, and pulling the whole framework in would
 * lock down these APIs as a side effect.
 *
 * <p>The strength is a deliberate cost: raising it makes every login slower for us and
 * every offline guess slower for an attacker, and the attacker is making far more guesses
 * than we are logins. That trade is why a purpose-built slow hash beats a fast one here.
 */
@Configuration
public class PasswordConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
