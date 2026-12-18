import { NextRequest, NextResponse } from 'next/server';
import { forwardProblem, gatewayUrl, setRefreshCookie } from '@/lib/server/gateway';

/**
 * Exchanges credentials for tokens.
 *
 * The refresh token is captured here and stored in an httpOnly cookie; only the
 * short-lived access token is returned to the browser, where it lives in memory. An
 * MFA challenge is passed straight through — the client shows a code prompt and calls
 * /api/auth/mfa next.
 */
export async function POST(request: NextRequest): Promise<NextResponse> {
  const credentials: unknown = await request.json().catch(() => null);
  if (!credentials) {
    return NextResponse.json(
      { title: 'Invalid request', status: 400, detail: 'Expected a JSON body.' },
      { status: 400 },
    );
  }

  const upstream = await fetch(gatewayUrl('/api/v1/auth/login'), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(credentials),
    cache: 'no-store',
  });

  if (!upstream.ok) {
    return forwardProblem(upstream);
  }

  const tokens = (await upstream.json()) as {
    accessToken?: string;
    refreshToken?: string;
    mfaRequired?: boolean;
    mfaToken?: string;
    expiresIn?: number;
  };

  if (tokens.mfaRequired) {
    // No refresh token exists yet — the session is not established until the second
    // factor is proved.
    return NextResponse.json({ mfaRequired: true, mfaToken: tokens.mfaToken });
  }

  const response = NextResponse.json({
    accessToken: tokens.accessToken,
    expiresIn: tokens.expiresIn ?? 900,
  });
  if (tokens.refreshToken) {
    await setRefreshCookie(response, tokens.refreshToken);
  }
  return response;
}
