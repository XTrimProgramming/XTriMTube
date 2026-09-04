package com.xtrimtube.identity.user;

import com.xtrimtube.identity.channel.ChannelRepository;
import com.xtrimtube.identity.token.RefreshTokenStore;
import com.xtrimtube.identity.token.TokenReuseDetectedException;
import com.xtrimtube.identity.token.TokenSigner;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Register and log in. The only place in the platform where a password is ever seen.
 *
 * <p>Login is the one expensive, stateful-feeling moment in an otherwise stateless design:
 * we read a row, verify a bcrypt hash, and mint a token. Everything the caller does
 * afterwards — however many requests, against however many services — costs a local
 * signature check and nothing else. That asymmetry is the whole economic argument for
 * stateless auth, and it is why the cost of bcrypt here is a feature rather than a problem.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final TokenSigner tokens;
    private final ChannelRepository channels;
    private final RefreshTokenStore refreshTokens;

    public AuthController(
            UserRepository users,
            PasswordEncoder passwords,
            TokenSigner tokens,
            ChannelRepository channels,
            RefreshTokenStore refreshTokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.channels = channels;
        this.refreshTokens = refreshTokens;
    }

    /**
     * Spend a refresh token for a new pair — or trip the alarm.
     *
     * <p>Three outcomes, and the third is the episode:
     *
     * <ol>
     *   <li>The token is live: it is consumed, a new pair comes back, and the old one is dead.</li>
     *   <li>The token was never valid: 401, nothing happens.</li>
     *   <li><b>The token was already spent.</b> Somebody is replaying a copy — the legitimate
     *       client already rotated past it — so the entire family is revoked and the real user
     *       is logged out too. That is a deliberate false positive: an unnecessary sign-in is
     *       cheaper than an attacker holding a session indefinitely.</li>
     * </ol>
     */
    @PostMapping("/refresh")
    @Transactional(readOnly = true)
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        var result = refreshTokens.consume(request.refreshToken());

        if (!result.ok()) {
            // Was this a token we have already spent? If so it is not merely invalid, it is
            // evidence, and the whole chain descending from that login has to go.
            var compromised = refreshTokens.revokeFamilyOfSpentToken(request.refreshToken());
            if (compromised != null) {
                throw new TokenReuseDetectedException(compromised);
            }
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unknown or expired refresh token");
        }

        var name = channels.findByHandle(result.channelHandle()).map(c -> c.getDisplayName()).orElse(null);
        var ttl = tokens.defaultTtl();
        return new TokenResponse(
                tokens.issue(result.email(), result.channelHandle(), name, ttl),
                "Bearer",
                ttl.toSeconds(),
                result.channelHandle(),
                result.next().token());
    }

    /**
     * Log out for real, which episode 7 could not do.
     *
     * <p>Revoking the family kills every refresh token descending from that login. The access
     * token the caller is holding still works — for up to 60 seconds, until it expires. That
     * residue is the price of never checking a denylist per request, and it is why the access
     * token TTL is measured in seconds rather than minutes.
     */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        var family = refreshTokens.familyOf(request.refreshToken());
        if (family != null) {
            refreshTokens.revokeFamily(family);
        }
        // 204 either way: telling a caller whether a token existed is free reconnaissance.
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/register")
    @Transactional
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        if (users.existsByEmail(request.email())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That email is already registered");
        }
        // Without this, registration is a way to be handed a token for somebody else's
        // channel. The signature would be perfect and every service would honour it —
        // which is exactly why a claim must be earned here rather than merely asked for.
        if (users.existsByChannelHandle(request.channelHandle())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "That channel already has an owner");
        }
        var saved = users.save(new User(
                request.email(), passwords.encode(request.password()), request.channelHandle()));
        return ResponseEntity.status(HttpStatus.CREATED).body(tokenFor(saved, null));
    }

    /**
     * <b>{@code ttlSeconds} is a demo affordance</b>, like episode 6's {@code ?compose=naive}.
     * It issues a deliberately short-lived token so expiry can be shown happening on camera
     * rather than described. Nothing outside this series should let a caller choose how long
     * its own credential lasts.
     */
    @PostMapping("/login")
    @Transactional(readOnly = true)
    public TokenResponse login(
            @Valid @RequestBody LoginRequest request,
            @RequestParam(name = "ttlSeconds", required = false) Long ttlSeconds) {

        var user = users.findByEmail(request.email()).orElse(null);

        // Same answer for "no such user" and "wrong password", on purpose. Distinguishing
        // them turns this endpoint into an oracle for which email addresses have accounts.
        if (user == null || !passwords.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Bad credentials");
        }

        return tokenFor(user, ttlSeconds == null ? null : Duration.ofSeconds(ttlSeconds));
    }

    private TokenResponse tokenFor(User user, Duration ttl) {
        var effective = ttl == null ? tokens.defaultTtl() : ttl;
        // A local read of a table this service owns — not a network call. Done once, at
        // login, so that every later request the holder makes needs no lookup anywhere.
        var name = channels.findByHandle(user.getChannelHandle())
                .map(c -> c.getDisplayName())
                .orElse(null);
        // Episode 8: a signing in also starts a refresh FAMILY. Everything rotated from here
        // shares its id, so one revocation can end the whole chain.
        var refresh = refreshTokens.issueForNewLogin(user.getEmail(), user.getChannelHandle());
        return new TokenResponse(
                tokens.issue(user.getEmail(), user.getChannelHandle(), name, effective),
                "Bearer",
                effective.toSeconds(),
                user.getChannelHandle(),
                refresh.token());
    }

    public record RegisterRequest(
            @Email @NotBlank String email,
            @NotBlank @Size(min = 8, message = "Use at least 8 characters") String password,
            @NotBlank String channelHandle) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}

    /**
     * {@code expiresInSeconds} is there so a client knows when to get a new token without
     * having to parse the one it is holding. The token itself is the authority — this is a
     * convenience, and a client that trusts it blindly will still be told 401 by the
     * services when it is wrong.
     */
    public record RefreshRequest(@NotBlank String refreshToken) {}

    /**
     * {@code expiresInSeconds} is there so a client knows when to refresh without parsing the
     * access token. Since episode 8 that is 60 seconds, and the {@code refreshToken} beside it
     * is what the client spends to get the next one.
     */
    public record TokenResponse(
            String accessToken,
            String tokenType,
            long expiresInSeconds,
            String channel,
            String refreshToken) {}
}
