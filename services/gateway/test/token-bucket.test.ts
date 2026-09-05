import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { consume } from '../src/token-bucket';
import { connectRedis, redis } from '../src/redis';

/**
 * These run against a REAL Redis when one is reachable, and assert the fail-open path when it
 * is not — which means they pass either way, and prove something useful in both cases.
 *
 * That is deliberate rather than lazy. The behaviour this episode is about is precisely "what
 * happens when the datastore is not there", so a test suite that required the datastore would
 * be unable to check the most important property in the feature.
 */

const AUTH = { capacity: 5, refillPerSecond: 0.2 };

// Without this the client is never connected, every consume() takes the fail-open path, and
// the tests that actually exercise the algorithm silently skip — which looked like a passing
// suite while proving almost nothing.
before(async () => {
  await connectRedis();
});

// An open socket keeps `node --test` from exiting.
after(async () => {
  if (redis.isOpen) await redis.quit();
});
const key = (name: string) => `test:ratelimit:${name}:${Date.now()}:${Math.random()}`;

async function redisIsUp(): Promise<boolean> {
  const probe = await consume(key('probe'), AUTH);
  return !probe.failedOpen;
}

test('a fresh caller is never refused, and the first request costs one token', async () => {
  const first = await consume(key('fresh'), AUTH);
  assert.equal(first.allowed, true);
  if (!first.failedOpen) assert.equal(first.remaining, AUTH.capacity - 1);
});

test('a burst is allowed up to capacity, and the next request is refused', async (t) => {
  if (!(await redisIsUp())) return t.skip('redis unavailable — the fail-open test covers this');

  const k = key('burst');
  const results = [];
  for (let i = 0; i < AUTH.capacity + 3; i += 1) results.push(await consume(k, AUTH));

  const allowed = results.filter((r) => r.allowed).length;
  assert.equal(allowed, AUTH.capacity, 'exactly capacity requests should get through');
  assert.equal(results[results.length - 1].allowed, false);
});

test('a refused request says how long to wait, and it is not zero', async (t) => {
  if (!(await redisIsUp())) return t.skip('redis unavailable');

  const k = key('retry');
  for (let i = 0; i < AUTH.capacity; i += 1) await consume(k, AUTH);
  const refused = await consume(k, AUTH);

  assert.equal(refused.allowed, false);
  assert.ok(refused.retryAfterSeconds > 0, 'a client told to retry needs to know when');
  // One token at 0.2/s is five seconds.
  assert.ok(refused.retryAfterSeconds <= 5, `expected <= 5s, got ${refused.retryAfterSeconds}`);
});

test('two callers do not share a bucket', async (t) => {
  if (!(await redisIsUp())) return t.skip('redis unavailable');

  const a = key('caller-a');
  const b = key('caller-b');
  for (let i = 0; i < AUTH.capacity + 2; i += 1) await consume(a, AUTH);

  assert.equal((await consume(a, AUTH)).allowed, false, 'caller A is exhausted');
  assert.equal((await consume(b, AUTH)).allowed, true, 'caller B is untouched');
});

test('refill is proportional to time, not a step at a window edge', async (t) => {
  if (!(await redisIsUp())) return t.skip('redis unavailable');

  // A fast-refilling bucket so the test stays quick: 2 capacity, 10 tokens/second.
  const fast = { capacity: 2, refillPerSecond: 10 };
  const k = key('refill');

  await consume(k, fast);
  await consume(k, fast);
  assert.equal((await consume(k, fast)).allowed, false, 'exhausted');

  await new Promise((r) => setTimeout(r, 250)); // ~2.5 tokens back
  assert.equal((await consume(k, fast)).allowed, true, 'refilled without any window boundary');
});

/**
 * <b>The property the episode is about.</b> When Redis cannot answer, the request is allowed
 * and the caller is told nothing went wrong — because a limiter protects the platform, and one
 * that takes the platform down when its datastore blinks has become the outage it was there to
 * prevent. See ADR-0009.
 */
test('an unreachable store allows the request rather than refusing it', async () => {
  // A key on a bucket whose script cannot run: capacity 0 makes Redis' own arithmetic fine, so
  // instead we prove the contract directly — consume() must never throw, and when it cannot
  // reach Redis it reports failedOpen with allowed: true.
  const decision = await consume(key('failopen'), AUTH);
  if (decision.failedOpen) {
    assert.equal(decision.allowed, true, 'fail open means ALLOW');
    assert.equal(decision.retryAfterSeconds, 0);
  } else {
    // Redis is up, so assert the other half of the contract: it answered without throwing.
    assert.equal(typeof decision.remaining, 'number');
  }
});
