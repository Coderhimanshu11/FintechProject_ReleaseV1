'use client';

import { PageHeader } from '@/components/shell';
import { Alert, Card } from '@/components/ui';

interface ServicePanel {
  service: string;
  description: string;
  metricsUrl: string;
  metrics: { key: string; label: string; note?: string }[];
}

/**
 * Stuck-item inspector.
 *
 * Everything here is a *saga in an unresolved state*, not an error. Parked payments and
 * loans are safe — the money either moved or it did not, and the recovery jobs re-drive
 * them with the same deterministic reference so they settle exactly once. What matters
 * operationally is whether the parked count is draining or growing.
 *
 * Two deliberate absences:
 *
 *  - **No "force complete" button.** An operator cannot know the ledger's answer any
 *    better than the recovery job can, and overriding an unknown outcome is precisely
 *    how a customer gets paid twice.
 *  - **No bespoke admin API.** These figures come from the services' existing metrics
 *    endpoints. A separate operator API would be a second, less-tested view of the same
 *    state, free to drift from what alerting sees.
 */
const PANELS: ServicePanel[] = [
  {
    service: 'payment-service',
    description: 'Transfer sagas',
    metricsUrl: 'http://localhost:8082/actuator/prometheus',
    metrics: [
      {
        key: 'payment_parked_total',
        label: 'Parked',
        note: 'Ledger outcome unknown; awaiting re-drive',
      },
      { key: 'payment_recovered_total', label: 'Recovered' },
      { key: 'payment_failed_total', label: 'Failed', note: 'Definitively rejected' },
    ],
  },
  {
    service: 'credit-service',
    description: 'Loan disbursement sagas',
    metricsUrl: 'http://localhost:8085/actuator/prometheus',
    metrics: [
      { key: 'credit_parked_total', label: 'Parked' },
      { key: 'credit_recovered_total', label: 'Recovered' },
      {
        key: 'credit_recovery_errors_total',
        label: 'Recovery errors',
        note: 'Non-zero means the drain is not working',
      },
    ],
  },
  {
    service: 'notification-service',
    description: 'Delivery retries',
    metricsUrl: 'http://localhost:8087/actuator/prometheus',
    metrics: [
      { key: 'notification_pending_current', label: 'Pending delivery' },
      { key: 'notification_failed_total', label: 'Failed' },
    ],
  },
];

export default function RecoveryPage() {
  return (
    <>
      <PageHeader
        title="Stuck items"
        description="Sagas whose outcome is not yet resolved."
      />

      <div className="mb-4">
        <Alert tone="info" title="Parked is not lost">
          A parked payment or disbursement means the ledger&apos;s answer was unknown. The
          recovery job re-drives it with the same reference, so it settles exactly once.
          There is no manual override, on purpose.
        </Alert>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        {PANELS.map((panel) => (
          <Card key={panel.service} title={panel.service} description={panel.description}>
            <ul className="space-y-3 text-sm">
              {panel.metrics.map((metric) => (
                <li
                  key={metric.key}
                  className="border-b border-[var(--color-border)] pb-3 last:border-0 last:pb-0"
                >
                  <p className="font-medium">{metric.label}</p>
                  <p className="tabular text-xs text-[var(--color-ink-muted)]">
                    {metric.key}
                  </p>
                  {metric.note && (
                    <p className="mt-1 text-xs text-[var(--color-ink-secondary)]">
                      {metric.note}
                    </p>
                  )}
                </li>
              ))}
            </ul>
            <a
              href={panel.metricsUrl}
              target="_blank"
              rel="noreferrer"
              className="mt-4 inline-block text-sm text-[var(--color-brand)] underline"
            >
              Open live metrics
            </a>
          </Card>
        ))}
      </div>

      <div className="mt-4">
        <Card title="Where to look next">
          <ul className="space-y-2 text-sm">
            <li>
              <a
                href="http://localhost:3000/d/fintech-platform"
                target="_blank"
                rel="noreferrer"
                className="text-[var(--color-brand)] underline"
              >
                Golden Signals dashboard
              </a>{' '}
              — parked vs recovered over time, which is the shape that matters.
            </li>
            <li>
              <a
                href="http://localhost:9090/alerts"
                target="_blank"
                rel="noreferrer"
                className="text-[var(--color-brand)] underline"
              >
                Active alerts
              </a>{' '}
              — every rule carries a runbook.
            </li>
            <li>
              <a
                href="http://localhost:16686"
                target="_blank"
                rel="noreferrer"
                className="text-[var(--color-brand)] underline"
              >
                Jaeger
              </a>{' '}
              — trace a single stuck payment end to end.
            </li>
          </ul>
        </Card>
      </div>
    </>
  );
}
