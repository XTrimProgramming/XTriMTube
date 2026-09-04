package com.xtrimtube.identity.token;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Says why a refresh was refused — but only when saying so is safe.
 *
 * <p>Spring omits error messages from responses by default, and switching that on globally
 * (`server.error.include-message: always`) would expose the internals of every failure in the
 * service. So this is deliberate rather than blanket: <b>one</b> case gets an explanation.
 *
 * <p>Reuse is that case, and telling the client is not a leak. Whoever is holding a replayed
 * token already knows they hold it; what they learn is that it has been burned and the session
 * is gone. The legitimate user, meanwhile, gets a message that explains why they were suddenly
 * signed out — which is the difference between a security control and an unexplained bug.
 *
 * <p>An unknown or expired token gets a bare 401 with no detail, because there the distinction
 * between "never existed" and "expired" is genuinely reconnaissance.
 */
@RestControllerAdvice
public class TokenErrorAdvice {

    /**
     * Redis is unreachable, so no refresh token can be checked, issued or revoked.
     *
     * <p>503 rather than 500, for the reason episode 6 gave when the monolith could not reach
     * identity-service: this service is not broken, a thing it depends on is missing, and the
     * status code is how a caller or a load balancer tells those apart.
     *
     * <p>Worth being blunt about the consequence, since episode 8 is what created it: moving
     * refresh tokens into Redis made Redis a dependency of signing in. Access tokens already
     * issued keep working — they are verified locally and nothing here is consulted — but for
     * their last few seconds only. This is the cost side of buying revocation back.
     */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> storeUnavailable(DataAccessException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of(
                        "status", 503,
                        "error", "Service Unavailable",
                        "reason", "token_store_unavailable",
                        "message",
                        "The refresh-token store is unreachable, so tokens cannot be issued or "
                                + "rotated. Existing access tokens keep working until they expire.",
                        "cause", String.valueOf(e.getMostSpecificCause().getMessage())));
    }

    @ExceptionHandler(TokenReuseDetectedException.class)
    public ResponseEntity<Map<String, Object>> reuse(TokenReuseDetectedException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of(
                        "status", 401,
                        "error", "Unauthorized",
                        "reason", "refresh_token_reuse_detected",
                        "message",
                        "This refresh token had already been spent. Someone else may hold a copy, "
                                + "so every session from that login has been revoked. Please sign in again.",
                        "revokedFamily", e.familyId()));
    }
}
