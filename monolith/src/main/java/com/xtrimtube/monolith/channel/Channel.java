package com.xtrimtube.monolith.channel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A creator's channel — the identity context of the platform.
 *
 * <p>In the target architecture this becomes {@code identity-service} (Spring Boot),
 * and episode 5 extracts it with the strangler fig pattern. Today it is three fields
 * and a table in the same database as everything else.
 */
@Entity
@Table(name = "channels")
public class Channel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Stable public identifier, e.g. {@code @xtrimprogramming}. */
    @Column(nullable = false, unique = true, length = 64)
    private String handle;

    @Column(nullable = false, length = 120)
    private String displayName;

    @Column(nullable = false)
    private long subscriberCount;

    protected Channel() {
        // for JPA
    }

    public Channel(String handle, String displayName, long subscriberCount) {
        this.handle = handle;
        this.displayName = displayName;
        this.subscriberCount = subscriberCount;
    }

    public Long getId() {
        return id;
    }

    public String getHandle() {
        return handle;
    }

    public String getDisplayName() {
        return displayName;
    }

    public long getSubscriberCount() {
        return subscriberCount;
    }
}
