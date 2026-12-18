import type { NextConfig } from 'next';

/**
 * The browser never talks to the gateway directly for auth. Access tokens live in memory
 * and the refresh token lives in an httpOnly cookie set by this app's own route handlers
 * (src/app/api/auth/*), so a XSS bug cannot read the long-lived credential.
 *
 * GATEWAY_URL is therefore a *server-side* variable — deliberately not NEXT_PUBLIC.
 */
const nextConfig: NextConfig = {
  output: 'standalone',
  reactStrictMode: true,
  poweredByHeader: false,
  async headers() {
    return [
      {
        source: '/:path*',
        headers: [
          { key: 'X-Content-Type-Options', value: 'nosniff' },
          { key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin' },
          { key: 'X-Frame-Options', value: 'DENY' },
          {
            key: 'Permissions-Policy',
            value: 'camera=(), microphone=(), geolocation=()',
          },
        ],
      },
    ];
  },
};

export default nextConfig;
