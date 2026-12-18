'use client';

import { useCallback, useEffect, useState } from 'react';

/**
 * Saved payees.
 *
 * KNOWN GAP: the platform has no beneficiary service, so these live in this browser
 * only. That is a real limitation and is surfaced in the UI rather than hidden — a user
 * who assumes their payees are on the server would lose them on a new device.
 *
 * Nothing here is trusted for authorisation: a beneficiary is a convenience label over
 * an account id, and every transfer is still authorised server-side.
 */

export interface Beneficiary {
  id: string;
  name: string;
  accountId: string;
  nickname?: string;
  createdAt: string;
}

const STORAGE_KEY = 'fintech.beneficiaries';

function read(): Beneficiary[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return [];
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as Beneficiary[]) : [];
  } catch {
    // A corrupted entry must not break the page; an empty list is a safe default.
    return [];
  }
}

export function useBeneficiaries() {
  const [beneficiaries, setBeneficiaries] = useState<Beneficiary[]>([]);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    setBeneficiaries(read());
    setReady(true);
  }, []);

  const persist = useCallback((next: Beneficiary[]) => {
    setBeneficiaries(next);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  }, []);

  const add = useCallback(
    (beneficiary: Omit<Beneficiary, 'id' | 'createdAt'>) => {
      const next = [
        ...read(),
        { ...beneficiary, id: crypto.randomUUID(), createdAt: new Date().toISOString() },
      ];
      persist(next);
    },
    [persist],
  );

  const remove = useCallback(
    (id: string) => persist(read().filter((b) => b.id !== id)),
    [persist],
  );

  return { beneficiaries, ready, add, remove };
}
