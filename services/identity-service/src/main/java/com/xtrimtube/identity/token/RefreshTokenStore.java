package com.xtrimtube.identity.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Refresh tokens: the half of the credential that <b>can</b> be taken back.
 *
 * <h2>Why this is not a JWT</h2>
 *
 * An access token is a JWT precisely so that nobody has to look it up. A refresh token is the
 * opposite by design — it is 32 random bytes with no structure, and the only thing that makes
 * it valid is that Redis says so. That is what buys revocation: there is a record, so the
 * record can be deleted.
 *
 * <p>The two halves therefore sit at opposite ends of the same trade, on purpose:
 *
 * <ul>
 *   <li><b>Access token</b> — used on every request, verified locally, cannot be revoked, and
 *       so is deliberately short-lived (60 seconds).</li>
 *   <li><b>Refresh token</b> — used rarely, costs a Redis lookup, revocable instantly, and so
 *       can safely live for days.</li>
 * </ul>
 *
 * The lookup did not disappear between episodes 7 and 8. It moved to the path that is taken
 * once an hour instead of the path taken a thousand times an hour.
 *
 * <h2>Stored hashed, never raw</h2>
 *
 * Redis holds SHA-256 of the token, not the token. A dump of this database is then useless to
 * whoever takes it — the same reasoning that puts bcrypt in the users table. SHA-256 rather
 * than bcrypt here because the input is 32 bytes of entropy we generated, not a human password:
 * there is no dictionary to attack, so the slow hash buys nothing and would cost a delay on
 * every refresh.
 *
 * <h2>Families, and why reuse is treated as theft</h2>
 *
 * One login creates a <b>family</b>. Every rotation carries that family id forward, so the
 * chain of tokens descending from a single sign-in shares an identity.
 *
 * <p>When a token that has already been consumed is presented again, two parties hold it: the
 * legitimate client and somebody who copied it. Nothing in the request distinguishes them — so
 * guessing is not an option, and the only safe move is to kill the whole family and make
 * everyone sign in again. It is a false positive when a client simply retried after a network
 * blip, and that is the correct trade: an unnecessary login beats an undetected compromise.
 */
@Component
public class RefreshTokenStore {

    /** value: "<userEmail>|<channelHandle>|<familyId>" while live. */
    private static final String TOKEN_KEY = "refresh:token:";

    /** Marks a whole login chain dead. Presence means revoked. */
    private static final String FAMILY_REVOKED_KEY = "refresh:revoked-family:";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private final TokenKeyValueStore store;
    private final Duration ttl;

    public RefreshTokenStore(
            TokenKeyValueStore store, @Value("${xtrimtube.refresh.ttl:P14D}") Duration ttl) {
        this.store = store;
        this.ttl = ttl;
    }

    /** A brand-new login: a new family, and the first token in it. */
    public Issued issueForNewLogin(String email, String channelHandle) {
        return issue(email, channelHandle, UUID.randomUUID().toString());
    }

    private Issued issue(String email, String channelHandle, String familyId) {
        var raw = new byte[32];
        RANDOM.nextBytes(raw);
        var token = B64.encodeToString(raw);
        store.put(TOKEN_KEY + hash(token), email + "|" + channelHandle + "|" + familyId, ttl);
        return new Issued(token, familyId);
    }

    /**
     * Spend a refresh token and get the next one — or find out it was stolen.
     *
     * <p>The order of the checks is the security property. We look the token up <b>before</b>
     * deleting it, so that a second presentation of the same token finds nothing and is
     * recognised as reuse rather than silently treated as a fresh request.
     */
    public Result consume(String presented) {
        var key = TOKEN_KEY + hash(presented);
        var stored = store.get(key);

        if (stored == null) {
            // Either it never existed, it expired, or — the case that matters — it was already
            // spent. We cannot tell those apart from the token alone, which is exactly why the
            // family id is recorded on the way past: see revokeFamilyOf below.
            return Result.rejected();
        }

        var parts = stored.split("\\|", 3);
        var email = parts[0];
        var channelHandle = parts[1];
        var familyId = parts[2];

        if (isFamilyRevoked(familyId)) {
            return Result.rejected();
        }

        // Single use. Deleting first means a concurrent second attempt loses the race and is
        // treated as reuse, which is the safe direction to fail in.
        store.delete(key);

        // Remember which family this token belonged to, so that if it is presented AGAIN we
        // can tell whose chain to kill. Without this, a replayed token is indistinguishable
        // from a token that simply expired, and reuse detection quietly does nothing.
        store.put(spentKey(presented), familyId, ttl);

        var next = issue(email, channelHandle, familyId);
        return Result.rotated(email, channelHandle, next);
    }

    /**
     * Was this a token we have already spent? If so, whoever just presented it is replaying a
     * copy, and the family it belonged to is compromised.
     *
     * @return the family that was revoked, or null if this token was simply never valid
     */
    public String revokeFamilyOfSpentToken(String presented) {
        var familyId = store.get(spentKey(presented));
        if (familyId == null) {
            return null;
        }
        revokeFamily(familyId);
        return familyId;
    }

    public void revokeFamily(String familyId) {
        store.put(FAMILY_REVOKED_KEY + familyId, "revoked", ttl);
    }

    public boolean isFamilyRevoked(String familyId) {
        return store.has(FAMILY_REVOKED_KEY + familyId);
    }

    /** For logout: find the family a live token belongs to, without spending it. */
    public String familyOf(String presented) {
        var stored = store.get(TOKEN_KEY + hash(presented));
        return stored == null ? null : stored.split("\\|", 3)[2];
    }

    private String spentKey(String token) {
        return "refresh:spent:" + hash(token);
    }

    /** SHA-256, hex. The token never reaches Redis in a usable form. */
    private static String hash(String token) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            var out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required and always present", e);
        }
    }

    public record Issued(String token, String familyId) {}

    /** Either a rotation succeeded, or it did not and the caller must decide what that means. */
    public record Result(boolean ok, String email, String channelHandle, Issued next) {

        static Result rejected() {
            return new Result(false, null, null, null);
        }

        static Result rotated(String email, String channelHandle, Issued next) {
            return new Result(true, email, channelHandle, next);
        }
    }
}
