import { redis } from './redis';

/**
 * A token bucket, kept in Redis, updated atomically.
 *
 * <h2>Why a bucket and not a counter</h2>
 *
 * The obvious rate limiter is a fixed window: count requests, reset every minute. It has a bug
 * that shows up exactly when it matters — a caller can spend the whole budget at 11:59:59 and
 * the whole budget again at 12:00:00, sending double the intended rate across the boundary
 * while every individual window looks compliant.
 *
 * A bucket has no boundary. It holds up to `capacity` tokens and refills continuously at
 * `refillPerSecond`; a request costs one token. That allows a genuine burst — which is what
 * real clients do, retrying or loading a page — and then settles to the sustained rate.
 *
 * <h2>Why Lua, and not GET then SET</h2>
 *
 * Read, compute, write is three steps across a network. Two gateway instances interleave, both
 * read the same count, and both allow the request — so the limit quietly becomes twice what you
 * configured under exactly the load it exists to control.
 *
 * Redis runs a script atomically, so the read and the write cannot be separated. This is the
 * standard fix, and it is the reason this file exists rather than a one-line `INCR`.
 */

/** Refill and consume in one indivisible step. */
const SCRIPT = `
local key        = KEYS[1]
local capacity   = tonumber(ARGV[1])
local refillRate = tonumber(ARGV[2])
local now        = tonumber(ARGV[3])
local ttl        = tonumber(ARGV[4])

local bucket = redis.call('HMGET', key, 'tokens', 'updated')
local tokens = tonumber(bucket[1])
local updated = tonumber(bucket[2])

-- An unseen caller starts with a full bucket, so a first request is never refused.
if tokens == nil then
  tokens = capacity
  updated = now
end

-- Continuous refill: however long it has been, that many tokens back, capped at capacity.
local elapsed = math.max(0, now - updated)
tokens = math.min(capacity, tokens + elapsed * refillRate)

local allowed = 0
if tokens >= 1 then
  allowed = 1
  tokens = tokens - 1
end

redis.call('HSET', key, 'tokens', tokens, 'updated', now)
-- Expire idle buckets so a botnet of one-shot IPs cannot grow this keyspace forever.
redis.call('EXPIRE', key, ttl)

-- Seconds until one whole token exists again; 0 when the request was allowed.
local retryAfter = 0
if allowed == 0 then
  retryAfter = math.ceil((1 - tokens) / refillRate)
end

return { allowed, math.floor(tokens), retryAfter }
`;

export interface Bucket {
  /** Maximum burst. */
  readonly capacity: number;
  /** Sustained rate. */
  readonly refillPerSecond: number;
}

export interface Decision {
  readonly allowed: boolean;
  readonly remaining: number;
  readonly retryAfterSeconds: number;
  /** True when Redis could not answer and we let the request through anyway. */
  readonly failedOpen: boolean;
}

/** Reject rather than wait: the limiter gets a latency budget, not an open-ended one. */
function withTimeout<T>(promise: Promise<T>, ms: number): Promise<T> {
  return Promise.race([
    promise,
    new Promise<T>((_, reject) => setTimeout(() => reject(new Error(`redis timeout after ${ms}ms`)), ms)),
  ]);
}

/**
 * Spend one token for this caller.
 *
 * <p><b>Any Redis problem allows the request.</b> That is the decision ADR-0009 is about: a
 * limiter protects the platform, so losing it costs protection, whereas an authentication check
 * that fails open costs correctness. A limiter that takes the platform down when its datastore
 * blinks has become the outage it was meant to prevent.
 */
export async function consume(key: string, bucket: Bucket): Promise<Decision> {
  const nowSeconds = Date.now() / 1000;
  // Idle buckets expire after enough time to refill completely — keeping them longer wastes
  // memory, dropping them sooner would hand a caller a fresh full bucket early.
  const ttl = Math.ceil(bucket.capacity / bucket.refillPerSecond) + 60;

  try {
    // A hard ceiling on how long the limiter may delay a request. `disableOfflineQueue` covers
    // a Redis that is DOWN; this covers one that is merely slow — a limiter that adds a second
    // of latency to every call has become a worse problem than the traffic it was shaping.
    const result = (await withTimeout(redis.eval(SCRIPT, {
      keys: [key],
      arguments: [
        String(bucket.capacity),
        String(bucket.refillPerSecond),
        String(nowSeconds),
        String(ttl),
      ],
    }), 150)) as [number, number, number];

    return {
      allowed: result[0] === 1,
      remaining: result[1],
      retryAfterSeconds: result[2],
      failedOpen: false,
    };
  } catch {
    return { allowed: true, remaining: bucket.capacity, retryAfterSeconds: 0, failedOpen: true };
  }
}
