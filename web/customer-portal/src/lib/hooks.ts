'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, apiFetch } from './api';

interface QueryState<T> {
  data: T | undefined;
  error: ApiError | Error | undefined;
  loading: boolean;
  reload: () => void;
}

/**
 * Minimal data fetching.
 *
 * Deliberately not a caching library: the platform's data is money, and a stale balance
 * shown as current is worse than a spinner. Every mount fetches; `reload()` is explicit.
 *
 * The abort-on-unmount plus the `latest` guard prevent the classic bug where a slow
 * response for account A lands after the user has navigated to account B and overwrites
 * it — which in a banking UI means showing someone the wrong balance.
 */
export function useQuery<T>(
  path: string | null,
  deps: readonly unknown[] = [],
): QueryState<T> {
  const [data, setData] = useState<T>();
  const [error, setError] = useState<ApiError | Error>();
  const [loading, setLoading] = useState(path !== null);
  const [nonce, setNonce] = useState(0);
  const latest = useRef(0);

  const reload = useCallback(() => setNonce((n) => n + 1), []);

  useEffect(() => {
    if (path === null) {
      setLoading(false);
      return;
    }
    const request = ++latest.current;
    const controller = new AbortController();
    setLoading(true);
    setError(undefined);

    apiFetch<T>(path, { signal: controller.signal })
      .then((result) => {
        if (request === latest.current) {
          setData(result);
          setError(undefined);
        }
      })
      .catch((cause: unknown) => {
        if (controller.signal.aborted) return;
        if (request === latest.current) {
          setError(cause instanceof Error ? cause : new Error('Request failed'));
        }
      })
      .finally(() => {
        if (request === latest.current) setLoading(false);
      });

    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [path, nonce, ...deps]);

  return { data, error, loading, reload };
}

/**
 * A write with a stable idempotency key.
 *
 * The key is generated once per *intent* and reused across retries, so a user who taps
 * "Send" again after a timeout gets their original payment back rather than a second
 * one. It only resets once the call has definitively succeeded.
 */
export function useMutation<TInput, TResult>(
  send: (input: TInput, idempotencyKey: string) => Promise<TResult>,
) {
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<ApiError | Error>();
  const keyRef = useRef<string>(crypto.randomUUID());

  const mutate = useCallback(
    async (input: TInput): Promise<TResult | undefined> => {
      setLoading(true);
      setError(undefined);
      try {
        const result = await send(input, keyRef.current);
        // Only now is the intent finished; the next one deserves a fresh key.
        keyRef.current = crypto.randomUUID();
        return result;
      } catch (cause) {
        setError(cause instanceof Error ? cause : new Error('Request failed'));
        return undefined;
      } finally {
        setLoading(false);
      }
    },
    [send],
  );

  return { mutate, loading, error, reset: () => setError(undefined) };
}

/** Formats an API failure for a human, preferring the server's own wording. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    return error.problem.detail || error.problem.title || error.message;
  }
  if (error instanceof Error) return error.message;
  return 'Something went wrong';
}
