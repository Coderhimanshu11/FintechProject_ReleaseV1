'use client';

import { useState } from 'react';
import { apiFetch } from '@/lib/api';
import { useAuth } from '@/lib/auth';
import { errorMessage, useQuery } from '@/lib/hooks';
import type { Customer, KycDocument } from '@/lib/types';
import { PageHeader } from '@/components/shell';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Field,
  Skeleton,
  StatusBadge,
  TableWrap,
} from '@/components/ui';

const DOCUMENT_TYPES = [
  { value: 'PASSPORT', label: 'Passport' },
  { value: 'DRIVING_LICENCE', label: 'Driving licence' },
  { value: 'NATIONAL_ID', label: 'National ID' },
  { value: 'PROOF_OF_ADDRESS', label: 'Proof of address' },
];

const MAX_BYTES = 10 * 1024 * 1024;
const ALLOWED = ['image/jpeg', 'image/png', 'application/pdf'];

interface UploadTicket {
  documentId: string;
  uploadUrl: string;
}

/**
 * KYC documents.
 *
 * The file goes **straight from the browser to object storage** using a pre-signed URL;
 * it never passes through this app or any service. That keeps multi-megabyte scans off
 * the JVM heap and means identity documents are not sitting in application logs or
 * request buffers.
 *
 * The flow is: ask customer-service for a ticket → PUT the bytes to storage → tell
 * customer-service the upload finished, which verifies the object actually exists before
 * marking the document received.
 */
export default function DocumentsPage() {
  const { session } = useAuth();
  const customerId = session?.customerId ?? session?.subject ?? '';

  const customer = useQuery<Customer>(customerId ? `/customers/${customerId}` : null);
  const documents = useQuery<KycDocument[]>(
    customerId ? `/customers/${customerId}/documents` : null,
  );

  const [type, setType] = useState(DOCUMENT_TYPES[0]!.value);
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState<string>();
  const [status, setStatus] = useState<string>();
  const [busy, setBusy] = useState(false);

  const validate = (candidate: File): string | undefined => {
    if (!ALLOWED.includes(candidate.type)) {
      return 'Upload a JPEG, PNG or PDF';
    }
    if (candidate.size > MAX_BYTES) {
      return 'That file is larger than 10 MB';
    }
    return undefined;
  };

  const upload = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!file) return;
    const problem = validate(file);
    if (problem) {
      setError(problem);
      return;
    }

    setBusy(true);
    setError(undefined);
    setStatus('Requesting an upload location…');
    try {
      const ticket = await apiFetch<UploadTicket>(
        `/customers/${customerId}/documents`,
        {
          method: 'POST',
          idempotencyKey: crypto.randomUUID(),
          body: { type, fileName: file.name, contentType: file.type },
        },
      );

      setStatus('Uploading…');
      // Direct to storage. Deliberately a plain fetch, not apiFetch: this request must
      // NOT carry the platform bearer token — the pre-signed URL is its own credential,
      // and sending our token to a third-party host would leak it.
      const put = await fetch(ticket.uploadUrl, {
        method: 'PUT',
        headers: { 'Content-Type': file.type },
        body: file,
      });
      if (!put.ok) {
        throw new Error('The upload was rejected by storage');
      }

      setStatus('Confirming…');
      await apiFetch(`/customers/${customerId}/documents/${ticket.documentId}/complete`, {
        method: 'POST',
        idempotencyKey: crypto.randomUUID(),
      });

      setStatus('Uploaded');
      setFile(null);
      documents.reload();
      customer.reload();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Upload failed');
      setStatus(undefined);
    } finally {
      setBusy(false);
    }
  };

  const rows = documents.data ?? [];

  return (
    <>
      <PageHeader
        title="Documents"
        description="Identity documents for verification."
      />

      {customer.data && (
        <div className="mb-6">
          <Alert
            tone={
              customer.data.kycStatus === 'VERIFIED'
                ? 'positive'
                : customer.data.kycStatus === 'REJECTED'
                  ? 'negative'
                  : 'info'
            }
            title={`Verification: ${customer.data.kycStatus.replace(/_/g, ' ').toLowerCase()}`}
          >
            {customer.data.kycStatus === 'VERIFIED'
              ? 'Your identity is verified. All features are available.'
              : customer.data.kycStatus === 'PENDING_REVIEW'
                ? 'Your documents are with our team. This usually takes one working day.'
                : customer.data.kycStatus === 'REJECTED'
                  ? 'We could not verify your documents. Please upload clearer copies.'
                  : 'Upload a document to start verification. Some features stay locked until then.'}
          </Alert>
        </div>
      )}

      <div className="grid gap-4 lg:grid-cols-3">
        <div className="lg:col-span-2">
          <Card title="Your documents">
            {documents.loading ? (
              <Skeleton className="h-40 w-full" />
            ) : rows.length === 0 ? (
              <EmptyState title="No documents uploaded">
                Add one using the form to begin verification.
              </EmptyState>
            ) : (
              <TableWrap>
                <table className="w-full min-w-[32rem] text-sm">
                  <caption className="sr-only">Uploaded identity documents</caption>
                  <thead>
                    <tr className="text-left text-xs text-[var(--color-ink-muted)]">
                      <th scope="col" className="pb-2 font-medium">Type</th>
                      <th scope="col" className="pb-2 font-medium">File</th>
                      <th scope="col" className="pb-2 font-medium">Uploaded</th>
                      <th scope="col" className="pb-2 font-medium">Status</th>
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((document) => (
                      <tr
                        key={document.id}
                        className="border-t border-[var(--color-border)]"
                      >
                        <td className="py-2.5">
                          {document.type.replace(/_/g, ' ').toLowerCase()}
                        </td>
                        <td className="py-2.5 text-[var(--color-ink-secondary)]">
                          {document.fileName ?? '—'}
                        </td>
                        <td className="py-2.5">
                          {document.uploadedAt
                            ? new Date(document.uploadedAt).toLocaleDateString()
                            : '—'}
                        </td>
                        <td className="py-2.5">
                          <StatusBadge status={document.status} />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </TableWrap>
            )}
          </Card>
        </div>

        <Card title="Upload a document">
          {error && (
            <div className="mb-4">
              <Alert tone="negative">{error}</Alert>
            </div>
          )}
          {status && !error && (
            <div className="mb-4">
              <Alert tone={status === 'Uploaded' ? 'positive' : 'info'}>{status}</Alert>
            </div>
          )}
          <form onSubmit={upload} className="space-y-4">
            <Field label="Document type">
              {({ id }) => (
                <select
                  id={id}
                  value={type}
                  onChange={(e) => setType(e.target.value)}
                  className="w-full rounded-lg border border-[var(--color-border)] bg-[var(--color-surface)] px-3 py-2 text-sm"
                >
                  {DOCUMENT_TYPES.map((option) => (
                    <option key={option.value} value={option.value}>
                      {option.label}
                    </option>
                  ))}
                </select>
              )}
            </Field>
            <Field label="File" hint="JPEG, PNG or PDF, up to 10 MB">
              {({ id, describedBy }) => (
                <input
                  id={id}
                  aria-describedby={describedBy}
                  type="file"
                  accept={ALLOWED.join(',')}
                  onChange={(e) => {
                    const chosen = e.target.files?.[0] ?? null;
                    setFile(chosen);
                    setError(chosen ? validate(chosen) : undefined);
                  }}
                  className="w-full text-sm file:mr-3 file:rounded-lg file:border-0 file:bg-[var(--color-surface-sunken)] file:px-3 file:py-2 file:text-sm"
                />
              )}
            </Field>
            <Button type="submit" loading={busy} disabled={!file || Boolean(error)}>
              Upload
            </Button>
          </form>
          <p className="mt-4 text-xs text-[var(--color-ink-muted)]">
            Your file is sent directly to encrypted storage. It does not pass through this
            website.
          </p>
        </Card>
      </div>
    </>
  );
}
