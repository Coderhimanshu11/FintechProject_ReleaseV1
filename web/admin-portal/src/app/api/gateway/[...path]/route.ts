import { NextRequest, NextResponse } from 'next/server';
import { gatewayUrl } from '@/lib/server/gateway';

/**
 * Transparent proxy to the API gateway.
 *
 * Its only jobs are to keep the browser on one origin (so the refresh cookie stays
 * first-party) and to forward headers faithfully. It deliberately does **not** add,
 * rewrite, or interpret anything: the moment a proxy starts making decisions it becomes
 * a second, untested copy of the gateway's routing rules.
 *
 * `Idempotency-Key` in particular must arrive downstream byte-identical — stripping it
 * would silently break every write path on the platform.
 */

const FORWARDED_REQUEST_HEADERS = [
  'authorization',
  'content-type',
  'idempotency-key',
  'traceparent',
  'accept',
];

async function proxy(request: NextRequest, path: string[]): Promise<NextResponse> {
  const search = request.nextUrl.search;
  const target = gatewayUrl(`/api/v1/${path.join('/')}${search}`);

  const headers = new Headers();
  for (const name of FORWARDED_REQUEST_HEADERS) {
    const value = request.headers.get(name);
    if (value) {
      headers.set(name, value);
    }
  }

  const hasBody = request.method !== 'GET' && request.method !== 'HEAD';
  const upstream = await fetch(target, {
    method: request.method,
    headers,
    body: hasBody ? await request.text() : undefined,
    cache: 'no-store',
    redirect: 'manual',
  }).catch(
    () =>
      new Response(
        JSON.stringify({
          type: 'https://fintech.example/problems/service-unavailable',
          title: 'Service temporarily unavailable',
          status: 503,
          detail: 'The platform did not respond. A safe request may be retried.',
        }),
        { status: 503, headers: { 'content-type': 'application/problem+json' } },
      ),
  );

  const body = await upstream.text();
  const response = new NextResponse(body || null, { status: upstream.status });
  const contentType = upstream.headers.get('content-type');
  if (contentType) {
    response.headers.set('content-type', contentType);
  }
  return response;
}

type Context = { params: Promise<{ path: string[] }> };

export async function GET(request: NextRequest, context: Context) {
  return proxy(request, (await context.params).path);
}
export async function POST(request: NextRequest, context: Context) {
  return proxy(request, (await context.params).path);
}
export async function PUT(request: NextRequest, context: Context) {
  return proxy(request, (await context.params).path);
}
export async function PATCH(request: NextRequest, context: Context) {
  return proxy(request, (await context.params).path);
}
export async function DELETE(request: NextRequest, context: Context) {
  return proxy(request, (await context.params).path);
}
