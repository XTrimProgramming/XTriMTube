package com.xtrimtube.monolith.video;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Video metadata.
 *
 * <p><b>Episode 6 killed the foreign key.</b> Until now this class held
 * {@code @ManyToOne Channel channel}, and the database guaranteed that every video pointed
 * at a channel that existed. Channels now live in another service's database, so that
 * guarantee is gone — a foreign key cannot span two Postgres servers.
 *
 * <p>What is left is {@link #channelHandle}: a plain string, unenforced. Nothing stops a
 * video from referencing a channel that was deleted an hour ago. That is not an oversight
 * in this episode, it is the actual cost of the split — and the replacement for it is a
 * saga (episodes 20 and 38), not a column type.
 *
 * <p>The handle rather than the numeric id, deliberately: ids are another service's
 * internal detail, and coupling to them means coupling to its storage. A handle is part
 * of identity-service's published contract.
 */
@Entity
@Table(name = "videos")
public class Video {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    /** A reference to data this service does not own, and cannot enforce. */
    @Column(name = "channel_handle", nullable = false, length = 64)
    private String channelHandle;

    @Column(nullable = false)
    private int durationSeconds;

    @Column(nullable = false)
    private long views;

    @Column(nullable = false)
    private Instant publishedAt;

    protected Video() {
        // for JPA
    }

    public Video(String title, String channelHandle, int durationSeconds, long views, Instant publishedAt) {
        this.title = title;
        this.channelHandle = channelHandle;
        this.durationSeconds = durationSeconds;
        this.views = views;
        this.publishedAt = publishedAt;
    }

    public Long getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getChannelHandle() {
        return channelHandle;
    }

    public int getDurationSeconds() {
        return durationSeconds;
    }

    public long getViews() {
        return views;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
