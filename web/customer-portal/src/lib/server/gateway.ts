import { cookies } from 'next/headers';
import { NextResponse } from 'next/server';

/**
 * Server-side gateway access.
 *
 * Everything the browser sends passes through this app's route handlers rather than
 * going to the gateway directly. That is what lets the refresh token live in an
 * httpOnly cookie: a script-readable refresh token turns any XSS into permanent account
 * takeover, whereas a stolen in-memory access token expires in minutes.
 */

export const REFRESH_COOKIE = 'fintech_refresh';

export function gatewayUrl(path: string): string {
  const base = process.env.GATEWAY_URL ?? 'http://localhost:8080';
  return `${base.replace(/\/$/, '')}${path}`;
}

export async function setRefreshCookie(
  response: NextResponse,
  refreshToken: string,
): Promise<NextResponse> {
  response.cookies.set(REFRESH_COOKIE, refreshToken, {
    httpOnly: true,
    sameSite: 'lax',
    secure: process.env.COOKIE_SECURE === '1',
    path: '/api/auth',
    // Bounded so an abandoned session cannot be resumed indefinitely; the server-side
    // token family expiry is the real control, this is defence in depth.
    maxAge: 60 * 60 * 24 * 14,
  });
  return response;
}

export async function readRefreshCookie(): Promise<string | undefined> {
  const store = await cookies();
  return store.get(REFRESH_COOKIE)?.value;
}

export function clearRefreshCookie(response: NextResponse): NextResponse {
  response.cookies.set(REFRESH_COOKIE, '', {
    httpOnly: true,
    sameSite: 'lax',
    secure: process.env.COOKIE_SECURE === '1',
    path: '/api/auth',
    maxAge: 0,
  });
  return response;
}

/**
 * Forwards a failure from the gateway without inventing detail of its own.
 *
 * The platform speaks RFC 7807 everywhere; re-wrapping it here would mean the browser
 * sees a different error shape depending on whether the failure happened at the edge or
 * in this app.
 */
export async function forwardProblem(upstream: Response): Promise<NextResponse> {
  const contentType = upstream.headers.get('content-type') ?? '';
  if (contentType.includes('json')) {
    const body: unknown = await upstream.json().catch(() => null);
    if (body) {
      return NextResponse.json(body, { status: upstream.status });
    }
  }
  return NextResponse.json(
    {
      type: 'https://fintech.example/problems/upstream-error',
      title: 'Request failed',
      status: upstream.status,
      detail: 'The service did not accept the request.',
    },
    { status: upstream.status },
  );
}
