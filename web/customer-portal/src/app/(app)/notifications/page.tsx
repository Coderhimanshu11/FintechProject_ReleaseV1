'use client';

import { useState } from 'react';
import { apiFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { errorMessage, useQuery } from '@/lib/hooks';
import type { Notification } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Skeleton,
  StatusBadge,
} from '@/components/ui';

export default function NotificationsPage() {
  const { session } = useAuth();
  const recipientId = session?.customerId ?? session?.subject ?? '';
  const notifications = useQuery<Notification[]>(
    recipientId ? `/notifications?recipientId=${recipientId}&limit=100` : null,
  );
  const [busyId, setBusyId] = useState<string | null>(null);

  const markRead = async (id: string) => {
    setBusyId(id);
    try {
      await apiFetch(`/notifications/${id}/read?recipientId=${recipientId}`, {
        method: 'POST',
      });
      notifications.reload();
    } finally {
      setBusyId(null);
    }
  };

  const rows = notifications.data ?? [];
  const unread = rows.filter((n) => !n.read);

  return (
    <>
      <PageHeader
        title="Notifications"
        description={
          unread.length > 0
            ? `${unread.length} unread`
            : 'You are all caught up.'
        }
        actions={
          <Button variant="secondary" onClick={() => notifications.reload()}>
            Refresh
          </Button>
        }
      />

      {notifications.error && (
        <div className="mb-6">
          <Alert tone="negative" title="Could not load notifications">
            {errorMessage(notifications.error)}
          </Alert>
        </div>
      )}

      <Card>
        {notifications.loading ? (
          <Skeleton className="h-48 w-full" />
        ) : rows.length === 0 ? (
          <EmptyState title="Nothing here yet">
            You will be told when money moves and when anything needs your attention.
          </EmptyState>
        ) : (
          <ul className="divide-y divide-[var(--color-border)]">
            {rows.map((item) => (
              <li
                key={item.id}
                className={`flex items-start justify-between gap-4 py-3 ${
                  item.read ? 'opacity-60' : ''
                }`}
              >
                <div className="min-w-0">
                  <p className="flex flex-wrap items-center gap-2">
                    <span className="font-medium">{item.subject ?? 'Notification'}</span>
                    {/* Security notices are called out: they are the ones a customer
                        must never miss, and they cannot be switched off. */}
                    {item.category === 'SECURITY' && (
                      <span className="rounded-full bg-[var(--color-negative-soft)] px-2 py-0.5 text-xs font-medium text-[var(--color-negative)]">
                        security
                      </span>
                    )}
                    {!item.read && (
                      <span className="h-2 w-2 rounded-full bg-[var(--color-brand)]" aria-label="Unread" />
                    )}
                  </p>
                  <p className="mt-0.5 text-xs text-[var(--color-ink-muted)]">
                    {new Date(item.createdAt).toLocaleString()} · {item.channel.toLowerCase()}
                  </p>
                </div>
                <div className="flex shrink-0 items-center gap-2">
                  <StatusBadge status={item.status} />
                  {!item.read && (
                    <Button
                      variant="ghost"
                      loading={busyId === item.id}
                      onClick={() => markRead(item.id)}
                    >
                      Mark read
                    </Button>
                  )}
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  );
}
