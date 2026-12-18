'use client';

import { useState } from 'react';
import { isAccountId } from '@/lib/account';
import { useBeneficiaries } from '@/lib/beneficiaries';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Field,
  Skeleton,
  TableWrap,
  TextInput,
} from '@/components/ui';

export default function BeneficiariesPage() {
  const { beneficiaries, ready, add, remove } = useBeneficiaries();
  const [form, setForm] = useState({ name: '', accountId: '', nickname: '' });
  const [confirmingId, setConfirmingId] = useState<string | null>(null);

  const valid = form.name.trim().length > 0 && isAccountId(form.accountId);
  const duplicate = beneficiaries.some(
    (b) => b.accountId.toLowerCase() === form.accountId.trim().toLowerCase(),
  );

  if (!ready) return <Skeleton className="h-40 w-full" />;

  return (
    <>
      <PageHeader
        title="Beneficiaries"
        description="Accounts you send to regularly."
      />

      <div className="mb-6">
        <Alert tone="warning" title="Saved on this device only">
          The platform has no beneficiary service yet, so this list lives in this browser.
          It will not follow you to another device, and clearing site data removes it.
        </Alert>
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card title="Saved payees">
            {beneficiaries.length === 0 ? (
              <EmptyState title="No saved payees">
                Add one to make transfers quicker.
              </EmptyState>
            ) : (
              <TableWrap>
                <table className="w-full min-w-[34rem] text-sm">
                  <caption className="sr-only">Your saved beneficiaries</caption>
                  <thead>
                    <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                      <th scope="col" className="pb-2 font-medium">Name</th>
                      <th scope="col" className="pb-2 font-medium">Account</th>
                      <th scope="col" className="pb-2 text-right font-medium">
                        <span className="sr-only">Actions</span>
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {beneficiaries.map((b) => (
                      <tr key={b.id} className="border-t border-[var(--color-border)]">
                        <td className="py-2.5">
                          <span className="block font-medium">{b.name}</span>
                          {b.nickname && (
                            <span className="text-xs text-[var(--color-ink-muted)]">
                              {b.nickname}
                            </span>
                          )}
                        </td>
                        <td className="tabular py-2.5 text-xs text-[var(--color-ink-secondary)]">
                          {b.accountId}
                        </td>
                        <td className="py-2.5 text-right">
                          {confirmingId === b.id ? (
                            // Two-step delete: removing a payee is not destructive to
                            // money, but silently losing one is still a bad surprise.
                            <span className="inline-flex gap-2">
                              <Button
                                variant="danger"
                                onClick={() => {
                                  remove(b.id);
                                  setConfirmingId(null);
                                }}
                              >
                                Confirm
                              </Button>
                              <Button
                                variant="ghost"
                                onClick={() => setConfirmingId(null)}
                              >
                                Cancel
                              </Button>
                            </span>
                          ) : (
                            <Button
                              variant="ghost"
                              onClick={() => setConfirmingId(b.id)}
                              aria-label={`Remove ${b.name}`}
                            >
                              Remove
                            </Button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </TableWrap>
            )}
          </Card>
        </div>

        <Card title="Add a payee">
          <form
            className="space-y-4"
            onSubmit={(event) => {
              event.preventDefault();
              if (!valid || duplicate) return;
              add({
                name: form.name.trim(),
                accountId: form.accountId.trim(),
                nickname: form.nickname.trim() || undefined,
              });
              setForm({ name: '', accountId: '', nickname: '' });
            }}
          >
            <Field label="Name">
              {({ id }) => (
                <TextInput
                  id={id}
                  value={form.name}
                  onChange={(e) => setForm({ ...form, name: e.target.value })}
                  required
                />
              )}
            </Field>
            <Field
              label="Account id"
              error={
                form.accountId.length > 0 && !isAccountId(form.accountId)
                  ? 'That does not look like an account id'
                  : duplicate
                    ? 'You have already saved this account'
                    : undefined
              }
            >
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  value={form.accountId}
                  onChange={(e) => setForm({ ...form, accountId: e.target.value })}
                  invalid={
                    (form.accountId.length > 0 && !isAccountId(form.accountId)) ||
                    duplicate
                  }
                  spellCheck={false}
                  required
                />
              )}
            </Field>
            <Field label="Nickname" hint="Optional">
              {({ id, describedBy }) => (
                <TextInput
                  id={id}
                  aria-describedby={describedBy}
                  value={form.nickname}
                  onChange={(e) => setForm({ ...form, nickname: e.target.value })}
                />
              )}
            </Field>
            <Button type="submit" disabled={!valid || duplicate} className="w-full">
              Save payee
            </Button>
          </form>
        </Card>
      </div>
    </>
  );
}
