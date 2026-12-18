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
import { useRouter } from 'next/navigation';
import { onSessionExpired, setAccessToken } from './api';

/**
 * Session state for the browser.
 *
 * The access token is held in module memory by lib/api.ts, not in this context's state:
 * React state ends up in the component tree and, with any SSR/serialisation, potentially
 * in the HTML. The context tracks only *whether* a session exists.
 */

interface Session {
  subject: string;
  email: string;
  customerId: string | null;
}

interface AuthState {
  session: Session | null;
  /** Undefined until the initial silent refresh settles — distinct from "logged out". */
  loading: boolean;
  login: (email: string, password: string) => Promise<LoginOutcome>;
  verifyMfa: (mfaToken: string, code: string) => Promise<void>;
  logout: () => Promise<void>;
}

export type LoginOutcome = { mfaRequired: true; mfaToken: string } | { mfaRequired: false };

const AuthContext = createContext<AuthState | null>(null);

/** Reads the subject/email out of a JWT without verifying it. */
function readClaims(token: string): Partial<Session> {
  try {
    const payload = token.split('.')[1];
    if (!payload) return {};
    const json = JSON.parse(
      atob(payload.replace(/-/g, '+').replace(/_/g, '/')),
    ) as Record<string, unknown>;
    return {
      subject: typeof json.sub === 'string' ? json.sub : undefined,
      email: typeof json.email === 'string' ? json.email : undefined,
      customerId: typeof json.customerId === 'string' ? json.customerId : null,
    };
  } catch {
    // Decoding is a convenience for showing a name in the header. The token's real
    // validation happens at the gateway and again in each service; a malformed one here
    // must degrade to "unknown user", never to a crash.
    return {};
  }
}

function toSession(token: string): Session {
  const claims = readClaims(token);
  return {
    subject: claims.subject ?? 'unknown',
    email: claims.email ?? '',
    customerId: claims.customerId ?? null,
  };
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const [loading, setLoading] = useState(true);
  const router = useRouter();

  // Silent refresh on load: the access token is in memory and therefore gone after a
  // page reload, but the httpOnly refresh cookie survives. Without this, every refresh
  // of the page would look like a logout.
  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const response = await fetch('/api/auth/refresh', { method: 'POST' });
        if (!cancelled && response.ok) {
          const body = (await response.json()) as { accessToken?: string };
          if (body.accessToken) {
            setAccessToken(body.accessToken);
            setSession(toSession(body.accessToken));
          }
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    onSessionExpired(() => {
      setSession(null);
      router.replace('/login');
    });
  }, [router]);

  const login = useCallback(async (email: string, password: string): Promise<LoginOutcome> => {
    const response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ email, password }),
    });
    const body = (await response.json()) as {
      accessToken?: string;
      mfaRequired?: boolean;
      mfaToken?: string;
      detail?: string;
      title?: string;
    };
    if (!response.ok) {
      throw new Error(body.detail ?? body.title ?? 'Sign in failed');
    }
    if (body.mfaRequired && body.mfaToken) {
      return { mfaRequired: true, mfaToken: body.mfaToken };
    }
    if (!body.accessToken) {
      throw new Error('Sign in failed');
    }
    setAccessToken(body.accessToken);
    setSession(toSession(body.accessToken));
    return { mfaRequired: false };
  }, []);

  const verifyMfa = useCallback(async (mfaToken: string, code: string) => {
    const response = await fetch('/api/auth/mfa', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ mfaToken, code }),
    });
    const body = (await response.json()) as {
      accessToken?: string;
      detail?: string;
      title?: string;
    };
    if (!response.ok || !body.accessToken) {
      throw new Error(body.detail ?? body.title ?? 'That code was not accepted');
    }
    setAccessToken(body.accessToken);
    setSession(toSession(body.accessToken));
  }, []);

  const logout = useCallback(async () => {
    await fetch('/api/auth/logout', { method: 'POST' }).catch(() => undefined);
    setAccessToken(null);
    setSession(null);
    router.replace('/login');
  }, [router]);

  const value = useMemo(
    () => ({ session, loading, login, verifyMfa, logout }),
    [session, loading, login, verifyMfa, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used inside <AuthProvider>');
  }
  return context;
}
