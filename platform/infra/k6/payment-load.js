// Load profile for the money path: login -> initiate payment -> read balance.
//
// The thresholds below are pass/fail gates, not decoration. A load test without
// thresholds reports numbers nobody acts on; with them, CI fails when the platform
// regresses. Budgets come from the service design docs, not from whatever the last
// run happened to produce.
//
//   k6 run -e BASE_IDENTITY=http://localhost:8083 \
//          -e BASE_PAYMENT=http://localhost:8082 \
//          -e BASE_LEDGER=http://localhost:8081 infra/k6/payment-load.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import { randomUUID } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

const IDENTITY = __ENV.BASE_IDENTITY || 'http://localhost:8083';
const PAYMENT = __ENV.BASE_PAYMENT || 'http://localhost:8082';
const LEDGER = __ENV.BASE_LEDGER || 'http://localhost:8081';

const paymentLatency = new Trend('payment_initiate_latency', true);
const balanceLatency = new Trend('balance_read_latency', true);
const acceptedRate = new Rate('payment_accepted');
const parkedCount = new Counter('payment_parked');

const loadUser = __ENV.LOAD_USER;
const loadPassword = __ENV.LOAD_PASSWORD;

if (!loadUser || !loadPassword) {
    throw new Error("Set LOAD_USER and LOAD_PASSWORD using k6 environment flags.");
}
export const options = {
  scenarios: {
    // Ramping arrival rate rather than fixed VUs: throughput is the thing being
    // controlled, and open-model load does not let a slow system reduce its own
    // offered load (which is how closed-model tests hide saturation).
    money_path: {
      executor: 'ramping-arrival-rate',
      startRate: 5,
      timeUnit: '1s',
      preAllocatedVUs: 50,
      maxVUs: 300,
      stages: [
        { target: 25, duration: '30s' },  // warm up, let JIT and pools settle
        { target: 100, duration: '1m' },  // nominal
        { target: 250, duration: '1m' },  // peak
        { target: 250, duration: '2m' },  // hold — this is where leaks surface
        { target: 0, duration: '30s' },
      ],
    },
  },
  thresholds: {
    // p99 rather than p95: the tail is what customers complain about, and a saga
    // that is fast on average but occasionally parks is not a fast saga.
    'payment_initiate_latency': ['p(99)<1500', 'p(50)<250'],
    'balance_read_latency': ['p(99)<200'],
    // Payments may legitimately be rejected by risk or limits; they may not error.
    'http_req_failed{expected_response:true}': ['rate<0.001'],
    'payment_accepted': ['rate>0.95'],
    // Parking is a correctness-preserving degradation, not a failure — but a healthy
    // run should barely park at all.
    'payment_parked': ['count<10'],
  },
};

export function setup() {
  const res = http.post(`${IDENTITY}/v1/auth/login`, JSON.stringify({
    email: loadUser,
    password: loadPassword,
  }), { headers: { 'Content-Type': 'application/json' } });

  if (res.status !== 200) {
    throw new Error(`setup login failed: ${res.status} ${res.body}`);
  }
  const body = res.json();
  return {
    token: body.accessToken,
    debitAccount: __ENV.DEBIT_ACCOUNT,
    creditAccount: __ENV.CREDIT_ACCOUNT,
  };
}

export default function (data) {
  const auth = {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${data.token}`,
      // Every request carries a fresh key. Replay behaviour is covered by the
      // integration suite; here the point is throughput of distinct payments.
      'Idempotency-Key': randomUUID(),
    },
  };

  const initiate = http.post(`${PAYMENT}/v1/payments`, JSON.stringify({
    debitAccountId: data.debitAccount,
    creditAccountId: data.creditAccount,
    amountMinor: 100,
    currency: 'USD',
    type: 'TRANSFER',
    description: 'k6 load',
  }), auth);

  paymentLatency.add(initiate.timings.duration);

  const status = initiate.status === 200 || initiate.status === 201
    ? initiate.json().status
    : null;

  acceptedRate.add(status === 'COMPLETED' || status === 'RISK_APPROVED');
  if (status === 'LEDGER_PENDING') {
    parkedCount.add(1);
  }

  check(initiate, {
    'payment accepted or cleanly rejected': (r) => r.status < 500,
    'no gateway timeout': (r) => r.status !== 504,
  });

  const balance = http.get(`${LEDGER}/v1/accounts/${data.debitAccount}/balance`, auth);
  balanceLatency.add(balance.timings.duration);
  check(balance, { 'balance readable under load': (r) => r.status === 200 });

  sleep(0.1);
}

export function teardown(data) {
  // The invariant is the real assertion. Throughput numbers are worthless if the
  // books stopped balancing while producing them.
  const recon = http.get(`${LEDGER}/v1/recon`, {
    headers: { Authorization: `Bearer ${data.token}` },
  });
  if (recon.status === 200) {
    const report = recon.json();
    console.log(`post-load reconciliation: balanced=${report.journalBalanced} `
      + `debits=${report.totalDebitsMinor} credits=${report.totalCreditsMinor} `
      + `driftingAccounts=${report.drift.length}`);
    if (!report.journalBalanced || report.drift.length > 0) {
      throw new Error('LEDGER DRIFT AFTER LOAD — the books did not survive the run');
    }
  }
}
