import { createRemoteJWKSet, jwtVerify } from 'jose';
import type { NextFunction, Request, Response } from 'express';
import { routeFor } from './routes';

/**
 * Verifies the token at the edge — without becoming the reason the platform is safe.
 *
 * <h2>This is a layer, not the boundary</h2>
 *
 * The services behind this gateway verify every token themselves and will go on doing so. That
 * is not wasted work, it is the difference between defence in depth and a single point of
 * bypass: anything that can reach the network can reach those services directly, and a gateway
 * that is the *only* check is one misconfigured route away from an open platform.
 *
 * The episode demonstrates this rather than claiming it — a forged token sent straight to the
 * monolith, bypassing this file entirely, is still rejected.
 *
 * What the edge buys is that obvious rubbish is refused early and cheaply, before it costs a
 * service a thread.
 *
 * <h2>No lookup. Deliberately.</h2>
 *
 * Verification is a signature check against a cached public key — the same JWKS document
 * identity-service has published since episode 7, fetched once and kept. No database, no
 * Redis, no denylist.
 *
 * That restraint is a promise this codebase made out loud in episode 8
 * (ADR-0007): revocation costs a lookup, so it lives on the refresh path, which is taken once
 * an hour. A gateway is the easiest place in any system to quietly break that rule, because
 * "just check the denylist here" sounds so reasonable — and it would put a network call in
 * front of every request in the platform.
 */

const JWKS_URI = process.env.IDENTITY_JWKS_URI ?? 'http://localhost:8081/.well-known/jwks.json';
const ISSUER = process.env.JWT_ISSUER ?? 'http://localhost:8081';

// createRemoteJWKSet caches the key set and refetches only on an unknown `kid`, which is what
// makes both offline verification and key rotation work. Same behaviour as Spring's decoder.
const jwks = createRemoteJWKSet(new URL(JWKS_URI));

export async function authMiddleware(req: Request, res: Response, next: NextFunction): Promise<void> {
  const route = routeFor(req.path);

  // Unknown paths are not this middleware's problem — the proxy returns 404 for them. Rejecting
  // here would mean an unrouted path answers 401, which tells a prober that the path is
  // interesting rather than absent.
  if (!route || route.public) {
    next();
    return;
  }

  // GETs on the catalogue are public; writes are not. The gateway does not duplicate that
  // rule, it just refuses to be the place a write slips through unauthenticated.
  if (req.method === 'GET') {
    next();
    return;
  }

  const header = req.headers.authorization;
  if (!header?.startsWith('Bearer ')) {
    unauthorized(res, req, 'no_bearer_token', 'This endpoint needs an Authorization: Bearer header.');
    return;
  }

  try {
    const { payload } = await jwtVerify(header.slice('Bearer '.length), jwks, { issuer: ISSUER });

    // Pass what we learned downstream as plain headers. The service still verifies the token
    // itself — these are for logging and for the request id story, never for authorization.
    if (typeof payload.sub === 'string') req.headers['x-authenticated-subject'] = payload.sub;
    next();
  } catch (error) {
    unauthorized(res, req, 'invalid_token', (error as Error).message);
  }
}

function unauthorized(res: Response, req: Request, reason: string, message: string): void {
  res.status(401).json({
    status: 401,
    error: 'Unauthorized',
    reason,
    message,
    // Echoed so a caller can quote it in a bug report and it can be found in the logs.
    requestId: req.headers['x-request-id'],
    rejectedBy: 'gateway',
  });
}
