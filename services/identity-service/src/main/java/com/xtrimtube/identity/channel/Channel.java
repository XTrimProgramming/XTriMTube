package com.xtrimtube.identity.channel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * This service's own model of a channel.
 *
 * <p>It maps to the same {@code channels} table the monolith uses, and it is deliberately
 * a <b>separate class</b> rather than a shared library type. Sharing an entity across a
 * service boundary means the two services can never change independently — which would
 * make this a distributed monolith and would make episode 6 impossible.
 *
 * <p>Two copies of a small class is the cheaper mistake.
 */
@Entity
@Table(name = "channels")
public class Channel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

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
