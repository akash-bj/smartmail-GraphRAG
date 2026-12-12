import { useState } from 'react'
import Markdown from 'react-markdown'
import { Orbit, Send, MessageSquare, Quote } from 'lucide-react'
import type { Answer } from '../lib/types'
import { Dialog } from './UI'
export interface Turn {
  question: string
  scope: string
  result: Answer
}
export default function Assistant({
  id,
  close,
  ask,
  busy,
  turns,
  jump,
  problem,
}: {
  id: number | null
  close: () => void
  ask: (q: string, id: number | null) => void
  busy: boolean
  turns: Turn[]
  jump: (id: number) => void
  problem: string
}) {
  const [all, setAll] = useState(!id),
    [text, setText] = useState('')
  function submit(q: string) {
    if (q.trim() && !busy) {
      ask(q.trim(), all ? null : id)
      setText('')
    }
  }
  return (
    <Dialog title="GraphRAG Assistant" kind="drawer" close={close}>
      <span className="modal-icon violet">
        <Orbit />
      </span>
      <h2>GraphRAG Assistant</h2>
      <div className="segmented">
        <button
          disabled={!id}
          className={!all ? 'active' : ''}
          onClick={() => setAll(false)}
        >
          Current email context
        </button>
        <button className={all ? 'active' : ''} onClick={() => setAll(true)}>
          Entire mailbox graph
        </button>
      </div>
      <div className="conversation">
        {turns.map((t, i) => (
          <article key={i}>
            <code>{t.scope}</code>
            <h3>{t.question}</h3>
            <Markdown>{t.result.answer}</Markdown>
            <div className="chips">
              {t.result.citations.map((c) =>
                c.emailId ? (
                  <button key={c.messageId} onClick={() => jump(c.emailId!)}>
                    <Quote />
                    {c.messageId}
                  </button>
                ) : (
                  <span key={c.messageId}>{c.messageId}</span>
                ),
              )}
            </div>
            {!!t.result.evidenceSnippets.length && (
              <details>
                <summary>Source evidence</summary>
                {t.result.evidenceSnippets.map((s, i) => (
                  <blockquote key={i}>{s}</blockquote>
                ))}
              </details>
            )}
          </article>
        ))}
        {!turns.length && (
          <div className="starters">
            <MessageSquare />
            <h3>Ask about your mail</h3>
            {[
              'Which tasks are still open?',
              'What meetings were proposed?',
            ].map((q) => (
              <button key={q} disabled={busy} onClick={() => submit(q)}>
                {q}
              </button>
            ))}
          </div>
        )}
        {busy && <p role="status">Retrieving email evidence…</p>}
        {problem && <p className="error">{problem}</p>}
      </div>
      <form
        className="ask-inline"
        onSubmit={(e) => {
          e.preventDefault()
          submit(text)
        }}
      >
        <input
          placeholder="Ask a question…"
          aria-label="Question"
          value={text}
          onChange={(e) => setText(e.target.value)}
          maxLength={4000}
        />
        <button disabled={!text.trim() || busy} aria-label="Send question">
          <Send />
        </button>
      </form>
    </Dialog>
  )
}
