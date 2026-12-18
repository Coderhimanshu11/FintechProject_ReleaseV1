import { NextResponse } from 'next/server';
import {
  clearRefreshCookie,
  gatewayUrl,
  readRefreshCookie,
} from '@/lib/server/gateway';

/**
 * Ends the session on both sides.
 *
 * The cookie is cleared even when the upstream call fails: a logout that leaves a live
 * cookie behind because the network blipped is a logout the user cannot trust, and the
 * server-side revocation can be retried by the token's own expiry.
 */
export async function POST(): Promise<NextResponse> {
  const refreshToken = await readRefreshCookie();

  if (refreshToken) {
    await fetch(gatewayUrl('/api/v1/auth/logout'), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
      cache: 'no-store',
    }).catch(() => undefined);
  }

  return clearRefreshCookie(NextResponse.json({ ok: true }));
}
