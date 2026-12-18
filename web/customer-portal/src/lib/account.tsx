'use client';

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';

/**
 * The selected ledger account.
 *
 * KNOWN GAP: ledger-service has no "list accounts for this owner" endpoint — accounts
 * are addressed by id, and ids are minted server-side. Until
 * `GET /v1/accounts?ownerRef=` exists, the portal asks the customer to link their
 * account id once and remembers it.
 *
 * This is deliberately stored in localStorage rather than invented client-side: an
 * account id is not a secret (every authorisation check happens server-side against the
 * token), so caching it is safe, whereas guessing one would not be.
 */

interface AccountState {
  accountId: string | null;
  setAccountId: (id: string | null) => void;
  ready: boolean;
}

const STORAGE_KEY = 'fintech.accountId';

/**
 * Demo environments can pre-link an account so the first signed-in screen is the real
 * dashboard rather than the link prompt. Unset in production builds, where inventing a
 * default account id would only mask the linking step this file documents.
 */
const DEMO_ACCOUNT_ID = process.env.NEXT_PUBLIC_DEMO_ACCOUNT_ID ?? null;

const AccountContext = createContext<AccountState | null>(null);

export function AccountProvider({ children }: { children: ReactNode }) {
  const [accountId, setStored] = useState<string | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    try {
      setStored(localStorage.getItem(STORAGE_KEY) ?? DEMO_ACCOUNT_ID);
    } finally {
      setReady(true);
    }
  }, []);

  const setAccountId = useCallback((id: string | null) => {
    setStored(id);
    if (id) localStorage.setItem(STORAGE_KEY, id);
    else localStorage.removeItem(STORAGE_KEY);
  }, []);

  const value = useMemo(
    () => ({ accountId, setAccountId, ready }),
    [accountId, setAccountId, ready],
  );
  return <AccountContext.Provider value={value}>{children}</AccountContext.Provider>;
}

export function useAccount(): AccountState {
  const context = useContext(AccountContext);
  if (!context) throw new Error('useAccount must be used inside <AccountProvider>');
  return context;
}

/** Rejects anything that is not a UUID before it reaches the API. */
export function isAccountId(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(
    value.trim(),
  );
}
