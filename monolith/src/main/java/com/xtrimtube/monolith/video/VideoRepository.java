package com.xtrimtube.monolith.video;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface VideoRepository extends JpaRepository<Video, Long> {

    /**
     * One query, one database round trip, both contexts. {@code join fetch} exists here
     * because the alternative is N+1 selects — a problem a single database can solve
     * with a keyword, and a distributed system cannot solve at all without redesign.
     */
    @Query("select v from Video v join fetch v.channel order by v.publishedAt desc")
    List<Video> findAllWithChannel();
}
