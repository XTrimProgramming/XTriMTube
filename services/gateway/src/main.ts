import 'reflect-metadata';
import { NestFactory } from '@nestjs/core';
import { Module } from '@nestjs/common';
import type { NestExpressApplication } from '@nestjs/platform-express';
import { createProxyMiddleware } from 'http-proxy-middleware';
import { authMiddleware } from './auth.middleware';
import { rateLimitMiddleware } from './rate-limit.middleware';
import { connectRedis } from './redis';
import { requestIdMiddleware } from './request-id.middleware';
import { ROUTES, routeFor } from './routes';

/**
 * The XTriMTube API gateway.
 *
 * <p>One address — 8080, the port callers have used since episode 2 — in front of every
 * service. The monolith moved to 8082 to make room, which is episode 5's rule applied at the
 * edge: the thing in front keeps the address, the thing behind moves, and no caller changes.
 *
 * <p>The order of the middleware is the design. A request id first, so that everything after
 * it — including a rejection — can be traced. Then authentication, so bad traffic is refused
 * before it costs an upstream anything. Then the proxy, which is the only part that talks to
 * a service.
 */
@Module({})
class GatewayModule {}

async function bootstrap(): Promise<void> {
  const app = await NestFactory.create<NestExpressApplication>(GatewayModule, { logger: ['log', 'error', 'warn'] });

  // Lazy and forgiving: the gateway must route traffic whether or not Redis is up. If it is
  // not, the limiter fails open — see rate-limit.middleware.ts and ADR-0009.
  await connectRedis();

  // Trust the proxy in front of us for req.ip. Without this every caller looks like the load
  // balancer and they all share one bucket — which is a rate limiter that limits nobody.
  app.set('trust proxy', true);

  // Order is the design. A request id first, so everything after it can be traced — including
  // a refusal. Then the rate limit, so a caller who is already over budget does not also cost
  // us a signature verification. Then auth. Then the proxy, the only part that talks upstream.
  app.use(requestIdMiddleware);
  app.use(rateLimitMiddleware);
  app.use(authMiddleware);

  // ONE proxy, with the routing table choosing the upstream per request.
  //
  // NOT `app.use(prefix, proxy)` per route, which is the obvious shape and is wrong: Express
  // strips the mount path, so `/api/auth/login` reached identity-service as `/login` and
  // everything 404'd. Verified the hard way — every endpoint in the platform broke at once.
  //
  // Routing by table also keeps the promise routes.ts makes: the table decides, not code.
  app.use(
    createProxyMiddleware({
      target: ROUTES[0].target, // only a fallback; `router` decides per request
      changeOrigin: true,
      pathFilter: (path: string) => Boolean(routeFor(path)),
      router: (req: { path?: string; url?: string }) => routeFor(req.path ?? req.url ?? '')?.target,
      on: {
        proxyReq: (proxyReq, req) => {
          const id = (req as { headers: Record<string, unknown> }).headers['x-request-id'];
          if (typeof id === 'string') proxyReq.setHeader('X-Request-Id', id);
        },
      },
    }),
  );

  // Anything with no route is a 404 from here, not a mystery timeout.
  app.use((req: { path: string }, res: { status: (n: number) => { json: (b: unknown) => void } }) => {
    if (routeFor(req.path)) return;
    res.status(404).json({ status: 404, error: 'Not Found', message: `No route for ${req.path}`, rejectedBy: 'gateway' });
  });

  const port = Number(process.env.PORT ?? 8080);
  await app.listen(port);
  console.log(`gateway listening on ${port}`);
  for (const r of ROUTES) console.log(`  ${r.prefix.padEnd(16)} -> ${r.target}   (${r.describes})`);
}

void bootstrap();
