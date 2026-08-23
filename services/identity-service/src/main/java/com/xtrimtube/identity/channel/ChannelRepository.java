package com.xtrimtube.identity.channel;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChannelRepository extends JpaRepository<Channel, Long> {

    Optional<Channel> findByHandle(String handle);

    /** One query for many handles — the fix for the N+1 the monolith would otherwise cause. */
    List<Channel> findByHandleIn(List<String> handles);
}
