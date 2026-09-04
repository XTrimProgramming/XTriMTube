import assert from 'node:assert/strict';
import { test } from 'node:test';
import { ROUTES, routeFor } from '../src/routes';

/**
 * The routing table is the gateway's entire contract, so it gets tested like one.
 *
 * These are deliberately fast and dependency-free — `node --test`, no running services. The
 * behaviour that needs real processes (proxying, token rejection, and the bypass) is verified
 * against the live stack and demonstrated in the episode; see the plan's verification list.
 */

test('the longest prefix wins, so /api/auth cannot be shadowed', () => {
  assert.equal(routeFor('/api/auth/login')?.target, routeFor('/api/auth')?.target);
  assert.equal(routeFor('/api/auth/login')?.public, true);
});

test('every route the series has used is reachable through the gateway', () => {
  for (const path of [
    '/api/videos',
    '/api/videos/1',
    '/api/channels',
    '/api/channels/@xtrimprogramming',
    '/api/auth/login',
    '/api/auth/refresh',
    '/api/whoami',
    '/.well-known/jwks.json',
  ]) {
    assert.ok(routeFor(path), `no route for ${path}`);
  }
});

test('an unrouted path has no route, so it can 404 rather than 401', () => {
  // Answering 401 for a path that does not exist tells a prober the path is interesting.
  assert.equal(routeFor('/admin'), undefined);
  assert.equal(routeFor('/api/secrets'), undefined);
});

test('logging in cannot require being logged in', () => {
  assert.equal(routeFor('/api/auth/login')?.public, true);
  assert.equal(routeFor('/api/auth/refresh')?.public, true);
});

test('the public key set stays public — a verifier that cannot fetch it cannot verify', () => {
  assert.equal(routeFor('/.well-known/jwks.json')?.public, true);
});

test('publishing is not marked public, so the edge will demand a token for it', () => {
  assert.notEqual(routeFor('/api/videos')?.public, true);
});

/**
 * The guard against the god-gateway slide. If a future episode adds a target that is not one
 * of the two services, or adds routing that needs code rather than a table, this fails and
 * makes somebody justify it.
 */
test('the gateway knows about exactly two upstreams and holds no other state', () => {
  const targets = new Set(ROUTES.map((r) => r.target));
  assert.equal(targets.size, 2, `expected 2 upstreams, found ${[...targets].join(', ')}`);
  for (const route of ROUTES) {
    assert.ok(route.describes.length > 0, `${route.prefix} needs to say why it exists`);
  }
});
