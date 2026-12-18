/**
 * Captures the running portals for review.
 *
 * Uses the machine's installed Chrome via puppeteer-core rather than downloading a
 * browser. Authenticated pages are captured by seeding the in-memory access token the
 * app expects — the same shape a real login produces — so the screenshots show the real
 * components with real empty/error states rather than a mocked shell.
 */
import puppeteer from 'puppeteer-core';
import { mkdirSync } from 'node:fs';

const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const OUT = new URL('./screenshots/', import.meta.url).pathname.replace(/^\//, '');
mkdirSync(OUT, { recursive: true });

/** A structurally valid unsigned JWT so the client-side session decoder is exercised. */
function fakeJwt() {
  const b64 = (o) =>
    Buffer.from(JSON.stringify(o))
      .toString('base64')
      .replace(/\+/g, '-')
      .replace(/\//g, '_')
      .replace(/=+$/, '');
  return `${b64({ alg: 'none', typ: 'JWT' })}.${b64({
    sub: 'demo-customer',
    email: 'alice@example.com',
    customerId: '2866104c-e8a9-430f-ab8f-0303db7c09c2',
    exp: Math.floor(Date.now() / 1000) + 3600,
  })}.`;
}

const CUSTOMER = [
  ['login', '/login', false],
  ['register', '/register', false],
  ['dashboard', '/dashboard', true],
  ['wallet', '/wallet', true],
  ['transactions', '/transactions', true],
  ['transfer', '/transfer', true],
  ['beneficiaries', '/beneficiaries', true],
  ['loans', '/loans', true],
  ['loans-apply', '/loans/apply', true],
  ['cards', '/cards', true],
  ['documents', '/documents', true],
  ['insights', '/insights', true],
  ['assistant', '/assistant', true],
  ['notifications', '/notifications', true],
  ['profile', '/profile', true],
  ['security', '/security', true],
];

const ADMIN = [
  ['admin-login', '/login', false],
  ['admin-kyc', '/kyc', true],
  ['admin-lending', '/lending', true],
  ['admin-recovery', '/recovery', true],
  ['admin-delivery', '/delivery', true],
  ['admin-ledger', '/ledger', true],
];

const browser = await puppeteer.launch({
  executablePath: CHROME,
  headless: 'new',
  args: ['--no-sandbox', '--disable-dev-shm-usage'],
});

async function capture(base, routes, theme) {
  for (const [name, path, authed] of routes) {
    const page = await browser.newPage();
    await page.setViewport({ width: 1440, height: 950, deviceScaleFactor: 1 });

    if (authed) {
      // Seed the session before any app script runs. The portal keeps its access token
      // in module memory and hydrates from a silent refresh; stubbing that endpoint is
      // the least invasive way to land on a real authenticated render.
      await page.evaluateOnNewDocument((token, mode) => {
        localStorage.setItem('theme', mode);
        localStorage.setItem('fintech.accountId', '019fa477-5f0d-70d6-8c6a-eec8b87d4aed');
        const realFetch = window.fetch;
        window.fetch = (input, init) => {
          const url = typeof input === 'string' ? input : input.url;
          if (url.includes('/api/auth/refresh')) {
            return Promise.resolve(
              new Response(JSON.stringify({ accessToken: token, expiresIn: 900 }), {
                status: 200,
                headers: { 'content-type': 'application/json' },
              }),
            );
          }
          return realFetch(input, init);
        };
      }, fakeJwt(), theme);
    } else {
      await page.evaluateOnNewDocument((mode) => {
        localStorage.setItem('theme', mode);
      }, theme);
    }

    // domcontentloaded, not networkidle: authenticated pages poll, so the network never
    // goes idle and the capture would time out on a perfectly healthy screen.
    await page.goto(`${base}${path}`, {
      waitUntil: 'domcontentloaded',
      timeout: 45000,
    });
    // Let data fetches settle into their loaded / empty / error states.
    await new Promise((resolve) => setTimeout(resolve, 2500));

    const file = `${OUT}${name}${theme === 'dark' ? '-dark' : ''}.png`;
    await page.screenshot({ path: file });
    console.log('captured', file);
    await page.close();
  }
}

await capture('http://localhost:3001', CUSTOMER, 'light');
await capture('http://localhost:3002', ADMIN, 'light');
// One dark capture to prove the theme is designed, not inverted.
await capture('http://localhost:3001', [['dashboard', '/dashboard', true]], 'dark');

await browser.close();
console.log('done');
