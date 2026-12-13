import { useEffect, useState } from 'react'
import {
  Activity,
  Orbit,
  Sparkles,
  CalendarClock,
  MessageSquare,
  Send,
  MailOpen,
  Copy,
  Check,
  Download,
  ExternalLink,
  GitBranch,
  Layers3,
  Timer,
} from 'lucide-react'
import { ApiError, json, request, message } from '../lib/apiClient'
import type { Mail, Detail, Meeting, Reply } from '../lib/types'
export type OrbState = 'idle' | 'retrieving' | 'urgent' | 'booked' | 'muted'
const statuses = {
  idle: 'STANDBY',
  retrieving: 'CREWAI AGENTS ACTIVE',
  urgent: 'ESCALATION DETECTED',
  booked: 'MEETING BOOKED',
  muted: 'SPAM MUTED',
}
const stages = [
  'Neo4j Multi-Hop Retrieval',
  'Drafter Agent',
  'Critic Verification',
  'Final Synthesis',
]
type Props = {
  mail: Mail | undefined
  detail: Detail | undefined
  recipients: string[]
  state: OrbState
  onState: (s: OrbState | null) => void
  ask: (q?: string) => void
  source: (kind: string, value: string) => void
  booked: () => void
}
function displayAddress(address: string) {
  const entities: Record<string, string> = {
    lt: '<',
    gt: '>',
    amp: '&',
    quot: '"',
    apos: "'",
    '#39': "'",
  }
  return address
    .replace(/&amp;(?=(?:lt|gt|quot|apos|#39|amp);)/g, '&')
    .replace(
      /&(lt|gt|amp|quot|apos|#39);/g,
      (_, name: string) => entities[name],
    )
}

export default function Studio({
  mail,
  detail,
  recipients,
  state,
  onState,
  ask,
  source,
  booked,
}: Props) {
  const [reply, setReply] = useState<Reply | null>(null),
    [meeting, setMeeting] = useState<Meeting | null>(null)
  const [busy, setBusy] = useState(false),
    [calendarBusy, setCalendarBusy] = useState(false),
    [issue, setIssue] = useState(''),
    [calendarMsg, setCalendarMsg] = useState('')
  const [q, setQ] = useState(''),
    [copied, setCopied] = useState(false),
    [elapsed, setElapsed] = useState(0)
  const base = '/api/emails/' + mail?.id + '/'
  useEffect(() => {
    onState(
      busy
        ? 'retrieving'
        : meeting?.status === 'CONFIRMED'
          ? 'booked'
          : reply?.muted
            ? 'muted'
            : null,
    )
    return () => onState(null)
  }, [busy, meeting, reply?.muted, onState])
  useEffect(() => {
    if (!busy) return
    const start = Date.now()
    const t = setInterval(() => setElapsed((Date.now() - start) / 1000), 250)
    return () => clearInterval(t)
  }, [busy])
  useEffect(() => {
    if (!detail?.hasMeeting) return
    const ctrl = new AbortController()
    json<Meeting>(base + 'meeting-proposal', { signal: ctrl.signal })
      .then(setMeeting)
      .catch((e) => {
        if (!ctrl.signal.aborted) setCalendarMsg(message(e))
      })
    return () => ctrl.abort()
  }, [base, detail?.hasMeeting])
  async function generate() {
    setBusy(true)
    setIssue('')
    setCopied(false)
    setElapsed(0)
    try {
      setReply(
        await json<Reply>(
          base + 'generate-reply?mode=graphrag&useCrewAi=true',
          { method: 'POST' },
        ),
      )
    } catch (e) {
      setIssue(message(e))
    } finally {
      setBusy(false)
    }
  }
  async function calendar(confirm = false) {
    setCalendarBusy(true)
    setCalendarMsg('')
    try {
      const result =
        confirm && meeting
          ? await json<Meeting>(
              base +
                'schedule?expectedStart=' +
                encodeURIComponent(meeting.start),
              { method: 'POST' },
            )
          : await json<Meeting>(base + 'meeting-proposal')
      setMeeting(result)
      if (confirm) booked()
    } catch (e) {
      setCalendarMsg(message(e))
      if (e instanceof ApiError && e.status === 409) {
        setMeeting(null)
        try {
          setMeeting(await json<Meeting>(base + 'meeting-proposal'))
        } catch (err) {
          setCalendarMsg(message(err))
        }
      }
    } finally {
      setCalendarBusy(false)
    }
  }
  async function download() {
    try {
      const blob = await (await request(base + 'calendar.ics')).blob()
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = 'meeting-' + mail?.id + '.ics'
      a.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (e) {
      setCalendarMsg(message(e))
    }
  }
  return (
    <section className="studio">
      <div className={'telemetry panel ' + state}>
        <div className="panel-top">
          <span>
            <Activity />
            Neural telemetry
          </span>
          <b className={'state ' + state}>
            <i />
            {statuses[state]}
          </b>
        </div>
        <div className="hero">
          <div id="orb-slot" className="orb-slot" />
          <div className="hero-copy">
            <span className="eyebrow">GRAPHRAG ENGINE</span>
            <h2>GraphRAG Studio</h2>
            <p>
              {mail
                ? 'Retrieve evidence and draft a grounded reply to this thread.'
                : 'Select a message to explore its graph context.'}
            </p>
            <button
              className="primary"
              disabled={!mail || busy}
              onClick={generate}
            >
              <Sparkles />
              {busy ? 'Generating reply…' : 'Generate GraphRAG Reply'}
            </button>
          </div>
        </div>
        <div className="action-row">
          <button disabled={!mail || calendarBusy} onClick={() => calendar()}>
            <CalendarClock />
            Check / Book Meeting
          </button>
          <button onClick={() => ask()}>
            <MessageSquare />
            Open Assistant
          </button>
        </div>
        <form
          className="ask-inline"
          onSubmit={(e) => {
            e.preventDefault()
            if (q.trim()) {
              ask(q)
              setQ('')
            }
          }}
        >
          <Orbit />
          <input
            aria-label="Ask GraphRAG about this thread"
            placeholder="Ask GraphRAG about this thread…"
            maxLength={4000}
            value={q}
            onChange={(e) => setQ(e.target.value)}
            disabled={!mail}
          />
          <button disabled={!mail || !q.trim()} aria-label="Ask question">
            <Send size={15} />
          </button>
        </form>
      </div>
      {mail && (
        <>
          <article className="reader panel">
            <div className="panel-top">
              <span>
                <MailOpen />
                Message reader
              </span>
              <code>EMAIL #{mail.id}</code>
            </div>
            <h2>{mail.subject}</h2>
            <div className="meta">
              <span className="avatar">
                {displayAddress(mail.sender).slice(0, 2).toUpperCase()}
              </span>
              <div>
                <b>{displayAddress(mail.sender)}</b>
                <small>
                  {recipients.length
                    ? 'To ' + recipients.map(displayAddress).join(', ')
                    : 'Recipients unavailable'}
                </small>
              </div>
              <time>{mail.time}</time>
            </div>
            <p className="bodytext">{detail?.body ?? 'Loading message…'}</p>
            {!!detail?.topics.length && (
              <div className="chips">
                <b>Topics</b>
                {detail.topics.map((t) => (
                  <span key={t}>{t}</span>
                ))}
              </div>
            )}
            {!!detail?.tasks.length && (
              <div className="chips">
                <b>Action items</b>
                {detail.tasks.map((t) => (
                  <span key={t}>{t}</span>
                ))}
              </div>
            )}
          </article>
          <section className="panel section-card">
            <div className="section-title">
              <Layers3 />
              <h3>Reply studio</h3>
            </div>
            {busy && (
              <div role="status">
                <small className="mono">
                  <Timer size={13} /> Generating · {elapsed.toFixed(1)}s
                </small>
                <div
                  className="pipeline-track"
                  role="progressbar"
                  aria-label="Generating GraphRAG reply"
                >
                  <i />
                </div>
                <ol className="pipeline">
                  {stages.map((s, index) => (
                    <li key={s}>
                      <span>{index + 1}</span>
                      {s}
                    </li>
                  ))}
                </ol>
              </div>
            )}
            {issue && <p className="error">{issue}</p>}
            {!reply && !busy && !issue && (
              <p>
                Generate a reply to review the draft, critique, and supporting
                evidence.
              </p>
            )}
            {reply && (
              <>
                {reply.muted ? (
                  <div className="notice">Reply muted · {reply.muteReason}</div>
                ) : (
                  <>
                    {reply.reviewRequired && (
                      <div className="notice">{reply.critiqueNotes}</div>
                    )}
                    <label>
                      {reply.reviewRequired ? 'Editable draft' : 'Final reply'}
                      <textarea
                        rows={6}
                        value={reply.finalReply}
                        onChange={(e) => {
                          setReply({ ...reply, finalReply: e.target.value })
                          setCopied(false)
                        }}
                      />
                    </label>
                    <button
                      onClick={async () => {
                        try {
                          await navigator.clipboard.writeText(reply.finalReply)
                          setCopied(true)
                        } catch {
                          setIssue(
                            'Select the reply and use your device’s copy command.',
                          )
                        }
                      }}
                    >
                      {copied ? <Check /> : <Copy />}
                      {copied ? 'Copied!' : 'Copy Reply'}
                    </button>
                    {!reply.reviewRequired && <details>
                      <summary>Draft v1 &amp; critique notes</summary>
                      <div className="comparison">
                        <div>
                          <b>Draft v1</b>
                          <p>{reply.draftV1}</p>
                        </div>
                        <div>
                          <b>Critique notes</b>
                          <p>{reply.critiqueNotes}</p>
                        </div>
                      </div>
                    </details>}
                  </>
                )}
                <h4>Provenance citations</h4>
                <div className="chips">
                  {Object.entries(reply.citations).flatMap(([k, items]) =>
                    items.map((v: string) => (
                      <button key={k + v} onClick={() => source(k, v)}>
                        <GitBranch size={13} />
                        {v}
                      </button>
                    )),
                  )}
                </div>
                <h4>CrewAI agent trace</h4>
                {reply.agentTrace.length ? (
                  <ol className="trace">
                    {reply.agentTrace.map((step, i) => (
                      <li key={i}>
                        <b>
                          {step.match(/^[^:]{1,35}:/)?.[0].slice(0, -1) ||
                            'Step ' + (i + 1)}
                        </b>{' '}
                        {step.replace(/^[^:]{1,35}:\s*/, '')}
                      </li>
                    ))}
                  </ol>
                ) : (
                  <p>No agent steps returned.</p>
                )}
              </>
            )}
          </section>
          <section className="panel section-card">
            <div className="section-title">
              <CalendarClock />
              <h3>Calendar &amp; conflicts</h3>
            </div>
            {calendarMsg && <p role="status">{calendarMsg}</p>}
            {!meeting ? (
              <button disabled={calendarBusy} onClick={() => calendar()}>
                {calendarBusy ? 'Checking…' : 'Check availability'}
              </button>
            ) : (
              <>
                <b className={meeting.conflict ? 'amber' : 'green'}>
                  {meeting.status === 'CONFIRMED'
                    ? 'Meeting booked'
                    : meeting.conflict
                      ? 'Schedule conflict — next slot suggested'
                      : 'Available'}
                </b>
                <h4>{meeting.title}</h4>
                <p>
                  {new Date(meeting.start).toLocaleString()} ·{' '}
                  {(Date.parse(meeting.end) - Date.parse(meeting.start)) /
                    60000}{' '}
                  min
                  <br />
                  {meeting.location}
                  <br />
                  {meeting.participants.join(', ')}
                </p>
                <div className="buttons">
                  {meeting.status !== 'CONFIRMED' && (
                    <button
                      disabled={calendarBusy}
                      onClick={() => calendar(true)}
                    >
                      Confirm &amp; Book
                    </button>
                  )}
                  <button onClick={download}>
                    <Download />
                    Download .ics
                  </button>
                  <a
                    href={meeting.googleCalendarUrl}
                    target="_blank"
                    rel="noreferrer"
                  >
                    <ExternalLink />
                    Open in Google Calendar
                  </a>
                </div>
              </>
            )}
          </section>
        </>
      )}
    </section>
  )
}
