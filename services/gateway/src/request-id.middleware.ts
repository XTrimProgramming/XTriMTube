import { randomUUID } from 'node:crypto';
import type { NextFunction, Request, Response } from 'express';

/**
 * Gives every request an id, and passes it on.
 *
 * <p>This is the smallest possible demonstration of what a gateway is actually <i>for</i>. It
 * is not routing — routing is plumbing. It is that a concern which belongs to no single
 * service gets solved once, at the edge, instead of three times in three languages.
 *
 * <p>An id that arrives from outside is honoured rather than replaced, because in a real
 * deployment something in front of this — a load balancer, a CDN — may already have started
 * the trace, and breaking the chain here would make the two halves impossible to join.
 *
 * <p>Following one id across services that talk over a QUEUE rather than HTTP is a harder
 * problem and gets its own episode (22). This is the synchronous seed of it.
 */
export function requestIdMiddleware(req: Request, res: Response, next: NextFunction): void {
  const incoming = req.headers['x-request-id'];
  const id = typeof incoming === 'string' && incoming.length > 0 ? incoming : randomUUID();

  req.headers['x-request-id'] = id; // forwarded upstream by the proxy
  res.setHeader('X-Request-Id', id); // and returned, so a caller can quote it
  next();
}
