package com.xtrimtube.identity.user;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * One account per demo channel, so the episode can log in without registering first.
 *
 * <p>The passwords are in the source on purpose: these are fixtures for a teaching repo
 * that anyone can clone, and pretending otherwise by reading them from an environment
 * variable nobody has set would only make the demo fail on a viewer's machine. They are
 * still stored hashed, because the point of hashing is that even fixtures should not sit
 * in a database in plaintext.
 */
@Component
@Order(20) // after the channels these accounts refer to
public class DemoUsers implements CommandLineRunner {

    private final UserRepository users;
    private final PasswordEncoder passwords;

    public DemoUsers(UserRepository users, PasswordEncoder passwords) {
        this.users = users;
        this.passwords = passwords;
    }

    @Override
    public void run(String... args) {
        if (users.count() > 0) {
            return;
        }
        seed("creator@xtrimtube.dev", "supersecret1", "@xtrimprogramming");
        seed("deepdive@xtrimtube.dev", "supersecret1", "@systemsdeepdive");
        seed("latency@xtrimtube.dev", "supersecret1", "@latencylab");
    }

    private void seed(String email, String password, String channelHandle) {
        users.save(new User(email, passwords.encode(password), channelHandle));
    }
}
