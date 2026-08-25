package com.xtrimtube.identity.user;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     * Is this channel already spoken for?
     *
     * <p>The check that stops this service minting a signed lie. A token's claims are
     * trusted absolutely by everyone downstream — correctly, since the signature is ours —
     * so the only place a false claim can be prevented is before it is signed.
     */
    boolean existsByChannelHandle(String channelHandle);
}
