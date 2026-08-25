package com.xtrimtube.identity.token;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How every other service learns to verify our tokens, without us telling anyone anything.
 *
 * <p>{@code /.well-known/jwks.json} is a standard location (RFC 8615 for the prefix, RFC
 * 7517 for the document), which is the entire reason this works with three lines of config
 * on the other side instead of a bespoke key-distribution mechanism. The monolith does not
 * have XTriMTube-specific code for this; Spring Security speaks JWKS because Auth0, Okta,
 * Google and AWS all do.
 *
 * <p><b>It is deliberately public and unauthenticated.</b> A public key is not a secret —
 * publishing it is what it is for. The thing worth guarding is the private half, which
 * lives in {@link TokenSigner} and is never serialised anywhere.
 *
 * <p>Consumers cache this. That cache is why authentication in this platform survives
 * identity-service being down: the monolith fetched the key once and verifies locally
 * forever after, which is the exact opposite of the availability bill episode 6 paid.
 */
@RestController
public class JwksController {

    private final TokenSigner signer;

    public JwksController(TokenSigner signer) {
        this.signer = signer;
    }

    @GetMapping("/.well-known/jwks.json")
    public Map<String, Object> jwks() {
        return signer.publicJwks();
    }
}
