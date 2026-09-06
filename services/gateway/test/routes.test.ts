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
    '/api/uploads',
    '/api/uploads/some-upload-id/urls',
    '/api/uploads/some-upload-id/complete',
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
test('the gateway knows only about upstreams, and holds no other state', () => {
  // Episode 9 asserted exactly two upstreams. Episode 11 added media-service, so the
  // NUMBER was never the invariant — a table that grows is the gateway working as
  // designed. What must stay true is that every upstream is a service address and every
  // route says why it exists, because the moment this file holds anything else the
  // gateway has started becoming a distributed monolith.
  const targets = new Set(ROUTES.map((r) => r.target));
  assert.equal(targets.size, 3, `upstreams changed: ${[...targets].sort().join(', ')}`);
  for (const target of targets) {
    assert.match(target, /^https?:\/\/[^/]+$/, `${target} is not a bare service address`);
  }
  for (const route of ROUTES) {
    assert.ok(route.describes.length > 0, `${route.prefix} needs to say why it exists`);
  }
});

test('the upload control plane routes to media-service and needs a token', () => {
  // Episode 11. Every control-plane path lands on the same service...
  const target = routeFor('/api/uploads')?.target;
  assert.ok(target?.includes('8083'));
  for (const path of ['/api/uploads/abc/urls', '/api/uploads/abc/complete', '/api/uploads/abc']) {
    assert.equal(routeFor(path)?.target, target, `${path} went somewhere else`);
  }

  // ...and none of it is public. Starting an upload is a write.
  assert.notEqual(routeFor('/api/uploads')?.public, true);
});

test('uploads do not shadow the catalogue, and the catalogue does not shadow uploads', () => {
  // Both live under /api and both are prefixes of nothing else. This is the assertion that
  // would fail if someone ever added a bare '/api' route.
  assert.notEqual(routeFor('/api/videos')?.target, routeFor('/api/uploads')?.target);
  assert.equal(routeFor('/api/videos/1')?.target, routeFor('/api/videos')?.target);
});
