import Anthropic from '@anthropic-ai/sdk';
import { NextRequest, NextResponse } from 'next/server';
import { gatewayUrl } from '@/lib/server/gateway';

/**
 * The banking assistant.
 *
 * Three decisions worth stating:
 *
 *  1. **The model never moves money.** It has no tools and no write path — it answers
 *     questions about data the *caller* is already authorised to see. Giving an LLM the
 *     ability to initiate a payment would put a probabilistic system on the money path,
 *     which the platform architecture rules out everywhere else too.
 *
 *  2. **Context is fetched server-side with the caller's own token.** The assistant
 *     cannot see anything the customer could not fetch themselves, because it is
 *     literally the same authenticated request. No service account, no elevation.
 *
 *  3. **The API key never reaches the browser.** It is read from the server environment
 *     in this route handler only.
 */

const MODEL = 'claude-opus-5';

const SYSTEM_PROMPT = `You are a banking assistant for a retail customer.

Rules you must follow:
- Answer only from the account context provided. If the answer is not in it, say you do
  not have that information and suggest where in the app to look.
- You cannot move money, open accounts, or change settings. If asked, explain that the
  customer must do it themselves and name the screen.
- All amounts in the context are in MINOR UNITS (cents). Convert them for display and
  always include the currency.
- Never invent a transaction, balance, or date.
- Be brief and concrete. This is someone's money, not a chat toy.
- If asked about fraud or a suspicious transaction, tell them to contact support
  immediately and not to act on your assessment alone.`;

interface AccountContext {
  balance?: unknown;
  recentTransactions?: unknown;
  loans?: unknown;
}

/** Fetches only what the caller is already entitled to, using their own token. */
async function loadContext(
  authorization: string,
  accountId: string | null,
): Promise<AccountContext> {
  const get = async (path: string): Promise<unknown> => {
    try {
      const response = await fetch(gatewayUrl(path), {
        headers: { Authorization: authorization, Accept: 'application/json' },
        cache: 'no-store',
      });
      return response.ok ? await response.json() : undefined;
    } catch {
      // A missing slice of context degrades the answer; it must not fail the request.
      return undefined;
    }
  };

  const [balance, statement, loans] = await Promise.all([
    accountId ? get(`/api/v1/accounts/${accountId}/balance`) : undefined,
    accountId
      ? get(`/api/v1/accounts/${accountId}/statement?page=0&size=25`)
      : undefined,
    get('/api/v1/loans?customerId=me'),
  ]);

  return { balance, recentTransactions: statement, loans };
}

export async function POST(request: NextRequest): Promise<NextResponse> {
  const authorization = request.headers.get('authorization');
  if (!authorization) {
    return NextResponse.json(
      {
        type: 'https://fintech.example/problems/unauthenticated',
        title: 'Authentication required',
        status: 401,
        detail: 'Sign in to use the assistant.',
      },
      { status: 401 },
    );
  }

  const apiKey = process.env.ANTHROPIC_API_KEY;
  if (!apiKey) {
    // An explicit, honest failure rather than a canned reply that pretends to be a model.
    return NextResponse.json(
      {
        title: 'Assistant not configured',
        status: 503,
        detail:
          'ANTHROPIC_API_KEY is not set on the server, so the assistant is unavailable.',
      },
      { status: 503 },
    );
  }

  const body = (await request.json().catch(() => null)) as {
    messages?: { role: 'user' | 'assistant'; content: string }[];
    accountId?: string | null;
  } | null;

  if (!body?.messages?.length) {
    return NextResponse.json(
      { title: 'Invalid request', status: 400, detail: 'Expected messages.' },
      { status: 400 },
    );
  }

  const context = await loadContext(authorization, body.accountId ?? null);

  const anthropic = new Anthropic({ apiKey });

  try {
    const message = await anthropic.messages.create({
      model: MODEL,
      max_tokens: 1024,
      system: `${SYSTEM_PROMPT}\n\nAccount context (JSON):\n${JSON.stringify(context)}`,
      messages: body.messages.map((entry) => ({
        role: entry.role,
        content: entry.content,
      })),
    });

    const reply = message.content
      .filter((block): block is Anthropic.TextBlock => block.type === 'text')
      .map((block) => block.text)
      .join('\n')
      .trim();

    return NextResponse.json({ reply });
  } catch (cause) {
    // The upstream error can echo prompt content, which here contains the customer's
    // balance and transactions. It is logged server-side and never returned.
    console.error('Assistant request failed', cause);
    return NextResponse.json(
      {
        title: 'Assistant unavailable',
        status: 502,
        detail: 'The assistant could not answer just now. Please try again.',
      },
      { status: 502 },
    );
  }
}
