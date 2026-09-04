/**
 * The routing table — and deliberately nothing else.
 *
 * This file is the entire "what goes where" of the platform. A caller talks to one address;
 * this decides which service actually answers. That is the whole job.
 *
 * <b>What must never appear in this file:</b> fetching from two services and merging the
 * results, applying a business rule, reaching into a database. Each of those is how a gateway
 * turns into the thing every team has to change in order to ship anything — a distributed
 * monolith with a load balancer bolted to the front. Composing responses for a specific client
 * is a real and separate pattern (Backend for Frontend, episode 23) and it does not live here.
 */

export interface Route {
  /** Path prefix a caller uses. Longest match wins, so order here is documentation only. */
  readonly prefix: string;
  /** Where it actually goes. */
  readonly target: string;
  /** Requests to these paths do not need a token. */
  readonly public?: boolean;
  readonly describes: string;
}

const MONOLITH = process.env.MONOLITH_URL ?? 'http://localhost:8082';
const IDENTITY = process.env.IDENTITY_URL ?? 'http://localhost:8081';

export const ROUTES: readonly Route[] = [
  // Logging in cannot require being logged in. These are the only endpoints in the platform
  // that take a password or a refresh token, which also makes them the two most attackable
  // things here — episode 10 puts a rate limit in front of exactly this line.
  {
    prefix: '/api/auth',
    target: IDENTITY,
    public: true,
    describes: 'login, refresh, logout — no token required, by definition',
  },

  // The public key set. Public is the point: a verifier that cannot fetch it cannot verify.
  {
    prefix: '/.well-known',
    target: IDENTITY,
    public: true,
    describes: 'JWKS — deliberately unauthenticated',
  },

  {
    prefix: '/api/channels',
    target: IDENTITY,
    public: true,
    describes: 'reading channels has never needed an account',
  },

  {
    prefix: '/api/videos',
    target: MONOLITH,
    // NOT public: GETs are open, POSTs are not. The gateway does not try to encode that —
    // see auth.middleware.ts. Method-level rules belong with the service that owns the
    // resource, and duplicating them here would create two places to get it wrong.
    describes: 'the catalogue',
  },

  {
    prefix: '/api/whoami',
    target: MONOLITH,
    public: true,
    describes: 'the monolith identifying itself',
  },
];

/** Longest prefix wins, so `/api/auth` cannot be shadowed by a shorter `/api`. */
export function routeFor(path: string): Route | undefined {
  return [...ROUTES]
    .sort((a, b) => b.prefix.length - a.prefix.length)
    .find((r) => path === r.prefix || path.startsWith(r.prefix + '/') || path.startsWith(r.prefix + '?'));
}
