import { NextResponse } from 'next/server';
import {
  clearRefreshCookie,
  forwardProblem,
  gatewayUrl,
  readRefreshCookie,
  setRefreshCookie,
} from '@/lib/server/gateway';

/**
 * Rotates the refresh token.
 *
 * identity-service rotates on every use and revokes the whole family if a token is
 * replayed, so the new refresh token MUST replace the cookie. Failing to store the
 * rotated value would make the next refresh look like a replay and log the user out —
 * and, worse, would trip the reuse alarm on a legitimate session.
 */
export async function POST(): Promise<NextResponse> {
  const refreshToken = await readRefreshCookie();
  if (!refreshToken) {
    return NextResponse.json(
      {
        type: 'https://fintech.example/problems/unauthenticated',
        title: 'No session',
        status: 401,
        detail: 'Sign in again.',
      },
      { status: 401 },
    );
  }

  const upstream = await fetch(gatewayUrl('/api/v1/auth/refresh'), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken }),
    cache: 'no-store',
  });

  if (!upstream.ok) {
    // A rejected refresh means the session is over: drop the cookie so the browser stops
    // retrying with a token the server has already revoked.
    const problem = await forwardProblem(upstream);
    return clearRefreshCookie(problem);
  }

  const tokens = (await upstream.json()) as {
    accessToken?: string;
    refreshToken?: string;
    expiresIn?: number;
  };

  const response = NextResponse.json({
    accessToken: tokens.accessToken,
    expiresIn: tokens.expiresIn ?? 900,
  });
  if (tokens.refreshToken) {
    await setRefreshCookie(response, tokens.refreshToken);
  }
  return response;
}
