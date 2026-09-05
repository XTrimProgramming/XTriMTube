import type { NextFunction, Request, Response } from 'express';
import { consume, type Bucket } from './token-bucket';

/**
 * Rate limiting, at the edge — and the episode where the gateway's own rule gets tested.
 *
 * <h2>ADR-0008 said no per-request lookup. This does one. Why that is allowed</h2>
 *
 * Episode 9 refused to put a revocation denylist here, because it would make a datastore a hard
 * dependency of every request in the platform. This middleware talks to Redis on every request
 * it guards. The difference is not need — it is the failure mode:
 *
 * <ul>
 *   <li>A <b>denylist</b> answers "may this proceed?". If the store is down it must fail
 *       CLOSED, or revocation is a lie — so the store becomes a hard dependency, and every
 *       request in the platform inherits its availability.</li>
 *   <li>A <b>rate limiter</b> answers "has this caller had too many?". If the store is down it
 *       can fail OPEN. You lose protection for the duration; you do not lose correctness, and
 *       nothing that should have been refused is now authenticated.</li>
 * </ul>
 *
 * So one of them may be best-effort and the other may not. That is the whole justification, and
 * it is why {@link consume} swallows Redis errors and returns `allowed` rather than throwing.
 *
 * <h2>Order matters</h2>
 *
 * This runs before authentication, so a caller who is already over their limit does not also
 * cost us a signature verification. Refusing early is the point of refusing at the edge.
 */

/**
 * Budgets by what the endpoint actually costs us.
 *
 * Login runs bcrypt deliberately — it is meant to be expensive — so a few hundred concurrent
 * guesses is both credential stuffing and a denial of service in one. Reading the catalogue is
 * cheap and a browser may legitimately fire a dozen requests rendering one page.
 *
 * A single global number would either strangle the catalogue or leave login wide open.
 */
const AUTH_BUCKET: Bucket = { capacity: 5, refillPerSecond: 0.2 }; // burst 5, then 1 per 5s
const DEFAULT_BUCKET: Bucket = { capacity: 60, refillPerSecond: 5 }; // burst 60, then 5/s

function bucketFor(path: string): { bucket: Bucket; name: string } {
  if (path.startsWith('/api/auth')) return { bucket: AUTH_BUCKET, name: 'auth' };
  return { bucket: DEFAULT_BUCKET, name: 'default' };
}

/**
 * Who is this?
 *
 * <p>An authenticated caller gets their own bucket, keyed by the token's subject. Everyone else
 * shares a bucket per IP.
 *
 * <p>Both are blunt. NAT puts an office behind one address, so limiting by IP can punish
 * strangers for each other; and an IP is only as trustworthy as the proxy that reported it. The
 * honest framing is that a rate limiter raises the cost of abuse — it is not an identity
 * control, and treating it as one is how people end up surprised.
 */
function callerFor(req: Request): string {
  const subject = req.headers['x-authenticated-subject'];
  if (typeof subject === 'string' && subject.length > 0) return `sub:${subject}`;
  return `ip:${req.ip ?? 'unknown'}`;
}

export async function rateLimitMiddleware(req: Request, res: Response, next: NextFunction): Promise<void> {
  const { bucket, name } = bucketFor(req.path);
  const decision = await consume(`ratelimit:${name}:${callerFor(req)}`, bucket);

  res.setHeader('X-RateLimit-Limit', String(bucket.capacity));
  res.setHeader('X-RateLimit-Remaining', String(Math.max(0, decision.remaining)));

  if (decision.allowed) {
    next();
    return;
  }

  // 429 with Retry-After is what every HTTP client and library already understands. Inventing
  // our own signal would mean every caller has to learn it.
  res.setHeader('Retry-After', String(decision.retryAfterSeconds));
  res.status(429).json({
    status: 429,
    error: 'Too Many Requests',
    reason: 'rate_limited',
    message: `Too many requests to ${name}. Retry in ${decision.retryAfterSeconds}s.`,
    retryAfterSeconds: decision.retryAfterSeconds,
    requestId: req.headers['x-request-id'],
    rejectedBy: 'gateway',
  });
}
