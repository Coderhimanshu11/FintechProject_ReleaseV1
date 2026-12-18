import { NextRequest, NextResponse } from 'next/server';
import { forwardProblem, gatewayUrl, setRefreshCookie } from '@/lib/server/gateway';

/** Completes a login that was challenged for a second factor. */
export async function POST(request: NextRequest): Promise<NextResponse> {
  const payload: unknown = await request.json().catch(() => null);
  if (!payload) {
    return NextResponse.json(
      { title: 'Invalid request', status: 400, detail: 'Expected a JSON body.' },
      { status: 400 },
    );
  }

  const upstream = await fetch(gatewayUrl('/api/v1/mfa/verify'), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
    cache: 'no-store',
  });

  if (!upstream.ok) {
    return forwardProblem(upstream);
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
