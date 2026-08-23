package com.xtrimtube.monolith.video;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface VideoRepository extends JpaRepository<Video, Long> {

    /**
     * Episode 2's version was {@code select v from Video v join fetch v.channel}: one
     * query, one round trip, both halves of the response. Episode 6 deleted the join —
     * there is nothing left to fetch, because channels are in another database.
     *
     * <p>The join did not move somewhere cheaper. It moved into application code and onto
     * the network, which is the trade this whole episode is about.
     */
    @Query("select v from Video v order by v.publishedAt desc")
    List<Video> findAllNewestFirst();
}
