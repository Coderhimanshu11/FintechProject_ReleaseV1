'use client';

import { useEffect, useRef, useState } from 'react';
import { useAccount } from '@/lib/account';
import { getAccessToken } from '@/lib/api';
import { PageHeader } from '@/components/shell';
import { Alert, Button, Card, TextInput } from '@/components/ui';

interface ChatMessage {
  role: 'user' | 'assistant';
  content: string;
}

const SUGGESTIONS = [
  'What did I spend most on recently?',
  'How much do I owe on my loans?',
  'When is my next instalment due?',
  'Summarise my last few transactions.',
];

export default function AssistantPage() {
  const { accountId } = useAccount();
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const endRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages, busy]);

  const ask = async (question: string) => {
    const trimmed = question.trim();
    if (!trimmed || busy) return;

    const next: ChatMessage[] = [...messages, { role: 'user', content: trimmed }];
    setMessages(next);
    setInput('');
    setBusy(true);
    setError(undefined);

    try {
      const token = getAccessToken();
      const response = await fetch('/api/assistant', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
        },
        // The whole conversation is sent so the model has the thread; the server adds
        // account context itself, using this same token.
        body: JSON.stringify({ messages: next, accountId }),
      });

      const body = (await response.json()) as { reply?: string; detail?: string; title?: string };
      if (!response.ok) {
        throw new Error(body.detail ?? body.title ?? 'The assistant could not answer');
      }
      setMessages([...next, { role: 'assistant', content: body.reply ?? '' }]);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'The assistant could not answer');
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <PageHeader
        title="Assistant"
        description="Ask about your accounts. It can read, never act."
      />

      <div className="mb-4">
        <Alert tone="info" title="What this can and cannot do">
          The assistant answers from your own account data. It cannot move money, change
          settings, or see anything you could not see yourself. Always check important
          figures against your statement.
        </Alert>
      </div>

      <Card>
        <div
          className="mb-4 max-h-[26rem] min-h-[16rem] space-y-4 overflow-y-auto"
          role="log"
          aria-live="polite"
          aria-label="Conversation"
        >
          {messages.length === 0 && (
            <div className="py-8 text-center">
              <p className="text-sm text-[var(--color-ink-muted)]">
                Ask a question to get started.
              </p>
              <div className="mt-4 flex flex-wrap justify-center gap-2">
                {SUGGESTIONS.map((suggestion) => (
                  <button
                    key={suggestion}
                    type="button"
                    onClick={() => ask(suggestion)}
                    className="rounded-full border border-[var(--color-border)] px-3 py-1.5 text-xs hover:bg-[var(--color-surface-sunken)]"
                  >
                    {suggestion}
                  </button>
                ))}
              </div>
            </div>
          )}

          {messages.map((message, index) => (
            <div
              key={index}
              className={message.role === 'user' ? 'flex justify-end' : 'flex justify-start'}
            >
              <div
                className={`max-w-[85%] whitespace-pre-wrap rounded-2xl px-4 py-2.5 text-sm ${
                  message.role === 'user'
                    ? 'bg-[var(--color-brand)] text-[var(--color-brand-ink)]'
                    : 'bg-[var(--color-surface-sunken)]'
                }`}
              >
                {message.content}
              </div>
            </div>
          ))}

          {busy && (
            <div className="flex justify-start">
              <div className="rounded-2xl bg-[var(--color-surface-sunken)] px-4 py-2.5 text-sm text-[var(--color-ink-muted)]">
                Thinking…
              </div>
            </div>
          )}
          <div ref={endRef} />
        </div>

        {error && (
          <div className="mb-4">
            <Alert tone="negative">{error}</Alert>
          </div>
        )}

        <form
          onSubmit={(event) => {
            event.preventDefault();
            ask(input);
          }}
          className="flex gap-2"
        >
          <label htmlFor="assistant-input" className="sr-only">
            Your question
          </label>
          <TextInput
            id="assistant-input"
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder="Ask about your accounts…"
            disabled={busy}
            autoComplete="off"
          />
          <Button type="submit" loading={busy} disabled={!input.trim()}>
            Send
          </Button>
        </form>
      </Card>
    </>
  );
}
