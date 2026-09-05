import { createClient, type RedisClientType } from 'redis';

/**
 * One Redis client for the gateway, deliberately unreliable-tolerant.
 *
 * <p>Two settings matter more than the rest. The connect timeout is short, because a rate
 * limiter that waits five seconds for a dead Redis has become a worse outage than the one it
 * was protecting against. And reconnection backs off rather than hammering, so a Redis that is
 * restarting is not also being DDoSed by its own gateway.
 *
 * <p>Nothing here throws on failure. Every caller treats an error as "no answer" and decides
 * what that means — see rate-limit.middleware.ts, which chooses to allow the request.
 */
const url = process.env.REDIS_URL ?? 'redis://localhost:6379';

export const redis: RedisClientType = createClient({
  url,
  // THE line that makes failing open actually work.
  //
  // By default node-redis QUEUES commands while the connection is down and replays them when
  // it comes back. That turns a dead Redis into an indefinite hang rather than an error — so
  // the catch block that was supposed to fail open never runs, and every request through the
  // limiter just stops. Measured: with Redis stopped, curl got no response at all.
  //
  // Rejecting immediately is what lets the caller decide, which is the whole design.
  disableOfflineQueue: true,
  socket: {
    connectTimeout: 2000,
    reconnectStrategy: (retries) => Math.min(200 * 2 ** retries, 5000),
  },
});

// Without a listener, a connection error is an unhandled 'error' event and takes the process
// down — which would turn a Redis blip into a gateway outage, the exact opposite of the point.
redis.on('error', (err: Error) => {
  if (!warned) {
    console.warn(`[rate-limit] redis unavailable (${err.message}) — limiter is failing OPEN`);
    warned = true;
  }
});
redis.on('ready', () => {
  warned = false;
  console.log('[rate-limit] redis connected — limiter enforcing');
});

let warned = false;

/** Connect lazily: the gateway must start and route traffic whether or not Redis is up. */
export async function connectRedis(): Promise<void> {
  try {
    await redis.connect();
  } catch (err) {
    console.warn(`[rate-limit] could not reach redis at startup (${(err as Error).message}) — failing OPEN`);
  }
}
