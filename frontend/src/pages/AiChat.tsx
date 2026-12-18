import { useMutation } from '@tanstack/react-query'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { api, ApiError } from '../api/client'
import type { ChatResponse } from '../api/types'
import { Badge, Button, Card, Input, PageTitle } from '../components/ui'

interface Msg {
  role: 'user' | 'assistant'
  content: string
  fallback?: boolean
}

const SUGGESTIONS = [
  'What is my current balance?',
  'How much did I spend recently?',
  'Do I have any loans outstanding?',
  'How can I save more each month?',
]

export default function AiChat() {
  const [messages, setMessages] = useState<Msg[]>([])
  const [input, setInput] = useState('')
  const bottomRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    bottomRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages])

  const send = useMutation({
    mutationFn: (vars: { message: string; history: Msg[] }) =>
      api<ChatResponse>('/ai/chat', {
        method: 'POST',
        body: {
          message: vars.message,
          history: vars.history.slice(-10).map((m) => ({ role: m.role, content: m.content })),
        },
      }),
    onSuccess: (res) => {
      setMessages((prev) => [...prev, { role: 'assistant', content: res.reply, fallback: res.fallback }])
    },
    onError: (e) => {
      setMessages((prev) => [
        ...prev,
        { role: 'assistant', content: e instanceof ApiError ? `Sorry — ${e.message}` : 'Sorry, something went wrong.', fallback: true },
      ])
    },
  })

  function submit(text: string) {
    const trimmed = text.trim()
    if (!trimmed || send.isPending) return
    const history = messages
    setMessages((prev) => [...prev, { role: 'user', content: trimmed }])
    setInput('')
    send.mutate({ message: trimmed, history })
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    submit(input)
  }

  return (
    <div>
      <PageTitle title="AI Chat Assistant" subtitle="Ask about your accounts, spending, loans, and more" />
      <Card className="flex h-[65vh] flex-col">
        <div className="flex-1 space-y-3 overflow-y-auto pr-1">
          {messages.length === 0 && (
            <div className="flex h-full flex-col items-center justify-center gap-3">
              <p className="text-sm text-[#898781]">Try one of these:</p>
              <div className="flex flex-wrap justify-center gap-2">
                {SUGGESTIONS.map((s) => (
                  <button key={s} onClick={() => submit(s)}
                          className="rounded-full border border-black/15 px-3 py-1.5 text-sm text-[#52514e] hover:bg-black/5">
                    {s}
                  </button>
                ))}
              </div>
            </div>
          )}
          {messages.map((m, i) => (
            <div key={i} className={`flex ${m.role === 'user' ? 'justify-end' : 'justify-start'}`}>
              <div className={`max-w-[80%] whitespace-pre-wrap rounded-2xl px-4 py-2.5 text-sm ${
                m.role === 'user' ? 'bg-[#2a78d6] text-white' : 'bg-black/5 text-[#0b0b0b]'
              }`}>
                {m.content}
                {m.role === 'assistant' && m.fallback && (
                  <div className="mt-1.5"><Badge tone="warn">offline assistant</Badge></div>
                )}
              </div>
            </div>
          ))}
          {send.isPending && (
            <div className="flex justify-start">
              <div className="rounded-2xl bg-black/5 px-4 py-2.5 text-sm text-[#898781]">Thinking…</div>
            </div>
          )}
          <div ref={bottomRef} />
        </div>
        <form onSubmit={onSubmit} className="mt-4 flex gap-2 border-t border-black/10 pt-4">
          <Input
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder="Ask about your finances…"
            maxLength={2000}
          />
          <Button type="submit" disabled={send.isPending || !input.trim()}>Send</Button>
        </form>
      </Card>
      <p className="mt-2 text-xs text-[#898781]">
        Powered by Claude when an Anthropic API key is configured on the server; otherwise a rule-based
        assistant answers from your account data. Not financial advice.
      </p>
    </div>
  )
}
