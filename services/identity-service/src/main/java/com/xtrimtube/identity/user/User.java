package com.xtrimtube.identity.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Someone who can log in.
 *
 * <p>Two things are worth noticing about this table, and both are episode 7's subject.
 *
 * <p><b>There is no session here.</b> No token column, no "logged in at", nothing that
 * grows when someone signs in. That is the point of stateless authentication: the proof of
 * who you are lives in the token the caller holds, not in a row we have to look up on every
 * request. If this table had a sessions sibling, every service would need to read it —
 * and episode 6 spent its whole runtime establishing that services do not share databases.
 *
 * <p><b>The password is stored as a bcrypt hash and cannot be read back.</b> Bcrypt is
 * deliberately slow and salts every hash, so two people with the same password get
 * different rows and an attacker with a database dump still has to spend real money per
 * guess. A plain SHA-256 would be a fast hash, which is precisely the wrong property here.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 160)
    private String email;

    /** A bcrypt hash — never the password, and never anything reversible. */
    @Column(name = "password_hash", nullable = false, length = 72)
    private String passwordHash;

    /**
     * The channel this user may publish to.
     *
     * <p>A plain handle, not a foreign key, for the same reason {@code Video.channelHandle}
     * is one: it points at a row this service does own — but the monolith reads this claim
     * out of a token without being able to check it against anything, so keeping the shape
     * identical on both sides is the honest thing to do.
     */
    @Column(name = "channel_handle", nullable = false, length = 64)
    private String channelHandle;

    protected User() {
        // for JPA
    }

    public User(String email, String passwordHash, String channelHandle) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.channelHandle = channelHandle;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getChannelHandle() {
        return channelHandle;
    }
}
