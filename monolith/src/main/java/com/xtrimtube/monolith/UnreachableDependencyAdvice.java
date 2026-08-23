package com.xtrimtube.monolith;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

/**
 * When identity-service is unreachable, say so.
 *
 * <p>This does <b>not</b> make the monolith more available — the request still fails, and
 * it must, because the display name it needs lives in a database this process cannot read.
 * That is the bill for splitting the data: a request that used to touch one database now
 * touches two systems, so its availability is the PRODUCT of theirs. Two services at
 * 99.9% compose to 99.8%, and every service added after that makes it worse.
 *
 * <p>What this class buys is honesty. A bare {@code ResourceAccessException} surfaces as
 * {@code 500 Internal Server Error}, which tells a caller the monolith is broken. It is
 * not broken; a thing it depends on is missing, which is what {@code 503} means. Getting
 * the status right is also what lets a load balancer or a retrying client do something
 * sensible instead of guessing.
 *
 * <p>Actually surviving the outage — timeouts, retries with backoff, a circuit breaker, a
 * cached last-known display name — is the reliability season (episodes 47-48) and the
 * caching episode (25). Naming the cost here is the honest version of not fixing it yet.
 */
@RestControllerAdvice
public class UnreachableDependencyAdvice {

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<Map<String, Object>> dependencyIsDown(ResourceAccessException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of(
                        "status", 503,
                        "error", "Service Unavailable",
                        "message", "identity-service is unreachable, so channel details cannot be composed",
                        "dependency", "identity-service",
                        "cause", String.valueOf(e.getMostSpecificCause().getMessage())));
    }
}
