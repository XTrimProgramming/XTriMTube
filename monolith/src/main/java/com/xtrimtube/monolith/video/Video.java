package com.xtrimtube.monolith.video;

import com.xtrimtube.monolith.channel.Channel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Video metadata. The bytes live nowhere yet — episode 11 adds real uploads.
 *
 * <p><b>The foreign key below is the most important line in episode 2.</b> A monolith
 * gets to point one context straight at another and let the database guarantee the
 * relationship. It is correct, fast, and free — right up to the moment channels move
 * into their own service with their own database, at which point this join becomes a
 * network call and this guarantee becomes our problem (episodes 5 and 6).
 *
 * <p>We are writing it this way on purpose. A monolith that pretends its contexts are
 * already remote gets the worst of both worlds.
 */
@Entity
@Table(name = "videos")
public class Video {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "channel_id", nullable = false)
    private Channel channel;

    @Column(nullable = false)
    private int durationSeconds;

    @Column(nullable = false)
    private long views;

    @Column(nullable = false)
    private Instant publishedAt;

    protected Video() {
        // for JPA
    }

    public Video(String title, Channel channel, int durationSeconds, long views, Instant publishedAt) {
        this.title = title;
        this.channel = channel;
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

    public Channel getChannel() {
        return channel;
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
