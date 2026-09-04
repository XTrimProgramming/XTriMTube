package com.xtrimtube.identity.token;

/**
 * Thrown when an already-spent refresh token is presented again — the signature of a stolen
 * copy being replayed. Its own type, rather than a generic 401, because the caller deserves a
 * different answer and the operator deserves a different log line.
 */
public class TokenReuseDetectedException extends RuntimeException {

    private final String familyId;

    public TokenReuseDetectedException(String familyId) {
        super("Refresh token reuse detected; family " + familyId + " revoked");
        this.familyId = familyId;
    }

    public String familyId() {
        return familyId;
    }
}
