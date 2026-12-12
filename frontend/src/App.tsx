import {
  lazy,
  Suspense,
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from 'react'
import { createPortal } from 'react-dom'
import {
  Activity,
  Boxes,
  CalendarClock,
  ChartNoAxesColumn,
  ChevronDown,
  ChevronRight,
  Command,
  Database,
  FileUp,
  Inbox,
  Layers3,
  ListFilter,
  LogOut,
  Mail,
  Menu,
  Network,
  RefreshCw,
  Search,
  Server,
  Sparkles,
  VolumeX,
  X,
} from 'lucide-react'
import { Brand, Dialog } from './components/UI'
import { ImportCSV, SignIn } from './components/Entry'
import Studio, { type OrbState } from './components/Studio'
import Assistant, { type Turn } from './components/Assistant'
import { detail, loadMailbox, matchMail } from './lib/mailbox'
import { ApiError, json, message, readPage, request } from './lib/apiClient'
import type {
  Mail as Email,
  Detail,
  GraphData,
  GraphNode,
  Summary,
  Answer,
} from './lib/types'
const EnergyOrb = lazy(() => import('./components/three/EnergyOrbScene'))
const GraphExplorer = lazy(() =>
  import('./components/Explore').then((m) => ({ default: m.GraphExplorer })),
)
const Analytics = lazy(() =>
  import('./components/Explore').then((m) => ({ default: m.Analytics })),
)
const views = [
  'Neural Inbox',
  'Knowledge Graph',
  'Triage & RAG Analytics',
] as const
type View = (typeof views)[number]
const icons = [Inbox, Network, ChartNoAxesColumn]
const filters = ['All', 'Urgent', 'Work', 'Muted Spam']
const emptyScene = { nodes: [] as GraphNode[], matches: [] as string[] }
function initials(sender: string) {
  return sender
    .split('@')[0]
    .split(/[._ -]+/)
    .map((s) => s[0])
    .slice(0, 2)
    .join('')
    .toUpperCase()
}
function senderName(sender: string) {
  return sender
    .split('@')[0]
    .replace(/[._-]/g, ' ')
    .replace(/\b\w/g, (s) => s.toUpperCase())
}

function PersistentScene({
  slot,
  state,
  spatial,
  nodes,
  selected,
  matches,
  onSelect,
}: {
  slot: string
  state: OrbState
  spatial: boolean
  nodes: GraphNode[]
  selected: string | null
  matches: string[]
  onSelect: (v: string) => void
}) {
  const [host] = useState(() => {
    const el = document.createElement('div')
    el.className = 'scene-host'
    return el
  })
  useLayoutEffect(() => {
    function mount() {
      const destination =
        document.getElementById(slot) ||
        document.getElementById('scene-parking')
      if (destination && host.parentNode !== destination)
        destination.appendChild(host)
    }
    mount()
    const observer = new MutationObserver(mount)
    observer.observe(document.getElementById('root')!, {
      childList: true,
      subtree: true,
    })
    return () => observer.disconnect()
  }, [host, slot])
  return createPortal(
    <Suspense fallback={null}>
      <EnergyOrb
        visible={slot !== 'scene-parking'}
        {...{ state, spatial, nodes, selected, matches, onSelect }}
      />
    </Suspense>,
    host,
  )
}
export default function App() {
  const [locked, setLocked] = useState(false),
    [session, setSession] = useState(0)
  const [scene, setScene] = useState({
    slot: 'orb-slot',
    state: 'idle' as OrbState,
    spatial: false,
    ...emptyScene,
    selected: null as string | null,
  })
  const inspect = useRef<(id: string) => void>(() => {})
  useEffect(() => {
    function expire() {
      setLocked(true)
    }
    window.addEventListener('session-expired', expire)
    return () => window.removeEventListener('session-expired', expire)
  }, [])
  return (
    <>
      <div id="scene-parking" />
      {locked ? (
        <div className="login-page">
          <SignIn
            done={() => {
              setSession((s) => s + 1)
              setLocked(false)
            }}
          />
        </div>
      ) : (
        <Workspace
          key={session}
          onScene={setScene}
          inspect={inspect}
          signout={() => setLocked(true)}
        />
      )}
      <PersistentScene
        {...scene}
        {...(locked
          ? {
              slot: 'auth-slot',
              state: 'idle' as const,
              spatial: false,
              ...emptyScene,
              selected: null,
            }
          : {})}
        onSelect={(v) => inspect.current(v)}
      />
    </>
  )
}
type Scene = {
  slot: string
  state: OrbState
  spatial: boolean
  nodes: GraphNode[]
  matches: string[]
  selected: string | null
}
function Workspace({
  onScene,
  inspect,
  signout,
}: {
  onScene: (s: Scene) => void
  inspect: React.RefObject<(id: string) => void>
  signout: () => void
}) {
  const [view, setView] = useState<View>('Neural Inbox'),
    [modal, setModal] = useState(''),
    [rail, setRail] = useState(false)
  const [mails, setMails] = useState<Email[]>([]),
    [id, setId] = useState<number | null>(null),
    [graph, setGraph] = useState<GraphData | null>(null),
    [summary, setSummary] = useState<Summary | null>(null)
  const [details, setDetails] = useState<Record<number, Detail>>({}),
    [reload, setReload] = useState(0),
    [loading, setLoading] = useState(true),
    [err, setErr] = useState(''),
    [graphErr, setGraphErr] = useState(''),
    [summaryErr, setSummaryErr] = useState('')
  const [filter, setFilter] = useState('All'),
    [query, setQuery] = useState(''),
    [limit, setLimit] = useState(30),
    [palette, setPalette] = useState('')
  const [health, setHealth] = useState('Checking'),
    [syncing, setSyncing] = useState(false),
    [toast, setToast] = useState('')
  const [aux, setAux] = useState<OrbState | null>(null),
    [spatial, setSpatial] = useState(false),
    [node, setNode] = useState<string | null>(null),
    [orbit, setOrbit] = useState(emptyScene)
  const [chatBusy, setChatBusy] = useState(false),
    [turns, setTurns] = useState<Turn[]>([]),
    [chatErr, setChatErr] = useState(''),
    [source, setSource] = useState<{ kind: string; value: string } | null>(null)
  const [sourceBody, setSourceBody] = useState(''),
    [detailErr, setDetailErr] = useState('')
  const [bookingRevision, setBookingRevision] = useState(0)
  const [probe, setProbe] = useState<{ spring: string; graph: string } | null>(
    null,
  )
  useEffect(() => {
    const controller = new AbortController()
    async function status(path: string) {
      try {
        await request(path, { method: 'HEAD', signal: controller.signal })
        return 'Online'
      } catch {
        return 'Unavailable'
      }
    }
    async function refreshStatus() {
      const [spring, graph] = await Promise.all([
        status('/mailbox'),
        status('/api/analytics/summary'),
      ])
      if (!controller.signal.aborted) setProbe({ spring, graph })
    }
    setProbe(null)
    const interval = setInterval(refreshStatus, 60000)
    return () => {
      clearInterval(interval)
      controller.abort()
    }
  }, [reload])

  const cache = useRef(new Map<number, Promise<Detail>>())
  const current = useRef(0)
  const read = useCallback((mailId: number) => {
    const generation = current.current
    let promise = cache.current.get(mailId)
    if (!promise) {
      promise = detail(mailId)
        .then((result) => {
          if (current.current === generation)
            setDetails((d) => ({ ...d, [mailId]: result }))
          return result
        })
        .catch((e) => {
          if (current.current === generation) cache.current.delete(mailId)
          throw e
        })
      cache.current.set(mailId, promise)
    }
    return promise
  }, [])
  useEffect(() => {
    const ctrl = new AbortController()
    current.current++
    cache.current.clear()
    setDetails({})
    setLoading(true)
    setErr('')
    loadMailbox(ctrl.signal)
      .then((list) => {
        setMails(list)
        setId(
          (old) => list.find((m) => m.id === old)?.id ?? list[0]?.id ?? null,
        )
      })
      .catch((e) => {
        if (!ctrl.signal.aborted) setErr(message(e))
      })
      .finally(() => {
        if (!ctrl.signal.aborted) setLoading(false)
      })
    return () => {
      ctrl.abort()
      current.current++
    }
  }, [reload])
  useEffect(() => {
    const ctrl = new AbortController()
    json<GraphData>('/api/graph/overview', { signal: ctrl.signal })
      .then((g) => {
        setGraph(g)
        setGraphErr('')
      })
      .catch((e) => {
        if (!ctrl.signal.aborted) {
          setGraphErr(message(e))
          setGraph(null)
        }
      })
    json<Summary>('/api/analytics/summary', { signal: ctrl.signal })
      .then((s) => {
        setSummary(s)
        setSummaryErr('')
      })
      .catch((e) => {
        if (!ctrl.signal.aborted) {
          setSummaryErr(message(e))
          setSummary(null)
        }
      })
    return () => ctrl.abort()
  }, [reload, bookingRevision])
  useEffect(() => {
    let alive = true
    const ctrl = new AbortController()
    async function check() {
      try {
        const r = await json<{ status: string }>('/sidecar-health', {
          signal: ctrl.signal,
        })
        if (alive) setHealth(r.status === 'ok' ? 'Online' : 'Degraded')
      } catch {
        if (alive) setHealth('Unavailable')
      }
    }
    void check()
    const t = setInterval(check, 60000)
    return () => {
      alive = false
      ctrl.abort()
      clearInterval(t)
    }
  }, [])
  useEffect(() => {
    if (!toast) return
    const t = setTimeout(() => setToast(''), 4800)
    return () => clearTimeout(t)
  }, [toast])
  useEffect(() => {
    const hot = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        setPalette('')
        setModal((v) => (v === 'commands' ? '' : 'commands'))
      }
    }
    window.addEventListener('keydown', hot)
    return () => window.removeEventListener('keydown', hot)
  }, [])
  const mapped = useMemo(
    () => new Map(mails.map((m) => [m.id, matchMail(m, graph)])),
    [mails, graph],
  )
  const mail = mails.find((m) => m.id === id),
    selected = mail && mapped.get(mail.id),
    info = id ? details[id] : undefined
  const recipients = useMemo(
    () =>
      graph?.edges
        .filter((e) => e.from === selected?.id && e.label === 'SENT_TO')
        .map((e) =>
          String(
            graph.nodes.find((n) => n.id === e.to)?.properties.email || '',
          ),
        )
        .filter(Boolean) || [],
    [graph, selected],
  )
  const category = (m: Email) =>
    details[m.id]?.category ||
    String(mapped.get(m.id)?.properties.category || '')
  const sentiment = (m: Email) =>
    details[m.id]?.sentiment ??
    Number(
      mapped.get(m.id)?.properties.sentiment ??
        (/negative|frustrated/i.test(m.tone)
          ? -1
          : /positive/i.test(m.tone)
            ? 1
            : 0),
    )
  const matches = (m: Email, q: string) =>
    [m.sender, m.subject, m.preview, details[m.id]?.body]
      .join(' ')
      .toLowerCase()
      .includes(q.trim().toLowerCase())
  const filtered = mails.filter(
    (m) =>
      matches(m, query) &&
      (filter === 'All' ||
        category(m) ===
          (
            { Urgent: 'URGENT', Work: 'WORK', 'Muted Spam': 'SPAM' } as Record<
              string,
              string
            >
          )[filter]),
  )
  useEffect(() => {
    setLimit(30)
  }, [query, filter])
  useEffect(() => {
    if (!id) return
    let alive = true
    setDetailErr('')
    read(id).catch((e) => {
      if (alive) setDetailErr(message(e))
    })
    return () => {
      alive = false
    }
  }, [id, read, reload])
  // The HTML list omits triage and often summary. Fill visible rows in small batches;
  // complete the mailbox only when analytics or category filtering needs every row.
  useEffect(() => {
    let active = true
    const queue =
      view === views[2] || filter !== 'All' ? mails : mails.slice(0, limit)
    async function worker() {
      for (let index = next++; active && index < queue.length; index = next++) {
        try {
          await read(queue[index].id)
        } catch {
          if (active)
            setDetailErr(
              'Some message details are unavailable. Refresh to retry.',
            )
        }
      }
    }
    let next = 0
    void Promise.all(Array.from({ length: 3 }, () => worker()))
    return () => {
      active = false
    }
  }, [mails, read, view, limit, filter, reload])
  const state: OrbState = chatBusy
    ? 'retrieving'
    : (aux ??
      (mail && category(mail) === 'SPAM'
        ? 'muted'
        : mail && (category(mail) === 'URGENT' || sentiment(mail) < 0)
          ? 'urgent'
          : 'idle'))
  const sceneData = useCallback(
    (nodes: GraphNode[], matches: string[]) => setOrbit({ nodes, matches }),
    [],
  )
  useEffect(() => {
    inspect.current = setNode
    onScene({
      slot:
        view === views[0]
          ? 'orb-slot'
          : view === views[1] && spatial
            ? 'spatial-slot'
            : 'scene-parking',
      state,
      spatial: view === views[1] && spatial,
      ...orbit,
      selected: node,
    })
  }, [view, state, spatial, orbit, node, onScene, inspect])
  function navigate(v: View) {
    setView(v)
    setModal('')
    setRail(false)
  }
  function jump(mailId: number) {
    if (!mails.some((m) => m.id === mailId)) {
      setToast('This email is unavailable in the mailbox.')
      return
    }
    setId(mailId)
    setQuery('')
    setFilter('All')
    navigate(views[0])
    setLimit((n) => Math.max(n, mails.findIndex((m) => m.id === mailId) + 1))
  }
  async function sync() {
    if (syncing) return
    setSyncing(true)
    setModal('')
    try {
      const doc = readPage(
        await (await request('/sync', { method: 'POST' })).text(),
      )
      setToast(doc.querySelector('.notice')?.textContent || 'Sync finished.')
      setReload((r) => r + 1)
    } catch (e) {
      setToast(message(e))
    } finally {
      setSyncing(false)
    }
  }
  async function ask(question: string, emailId: number | null) {
    if (chatBusy) return
    setChatBusy(true)
    setChatErr('')
    setModal('assistant')
    try {
      const answer = await json<Answer>('/api/chat', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ question, emailId }),
      })
      setTurns((t) => [
        ...t,
        {
          question,
          scope: emailId ? 'EMAIL #' + emailId : 'ENTIRE MAILBOX',
          result: answer,
        },
      ])
    } catch (e) {
      setChatErr(message(e))
    } finally {
      setChatBusy(false)
    }
  }
  const sourceNode =
    source &&
    graph?.nodes.find((n) =>
      source.kind === 'emailIds'
        ? n.type === 'Email' && n.properties.messageId === source.value
        : source.kind === 'topics'
          ? n.type === 'Topic' &&
            [n.label, n.properties.key].includes(source.value)
          : n.type === 'ActionItem' && n.properties.taskId === source.value,
    )
  const sourceMails = sourceNode
    ? mails.filter((m) => mapped.get(m.id)?.id === sourceNode.id)
    : []
  const sourceId = sourceMails.length === 1 ? sourceMails[0].id : null
  useEffect(() => {
    let active = true
    setSourceBody('')
    if (sourceId)
      read(sourceId)
        .then((d) => {
          if (active) setSourceBody(d.body)
        })
        .catch((e) => {
          if (active) setSourceBody(message(e))
        })
    return () => {
      active = false
    }
  }, [sourceId, read])
  function cmd() {
    setPalette('')
    setModal('commands')
    setRail(false)
  }
  const range = Object.values(details)
  const savings =
    !loading && !err && range.length === mails.length
      ? range.reduce((a, d) => a + d.saved, 0)
      : null
  const statuses = [
    [
      'Spring Boot',
      probe?.spring ?? (err ? 'Unavailable' : loading ? 'Checking' : 'Online'),
    ],
    [
      'Neo4j Graph',
      probe?.graph ??
        (graphErr ? 'Unavailable' : graph ? 'Online' : 'Checking'),
    ],
    ['CrewAI Sidecar', health],
  ]
  const healthCount = statuses.filter(([, s]) => s === 'Online').length
  return (
    <div className="shell">
      {rail && (
        <button
          className="scrim"
          onClick={() => setRail(false)}
          aria-label="Close navigation"
        />
      )}
      <aside className={'rail ' + (rail ? 'show' : '')}>
        <Brand />
        <div className="rail-inner">
          <button className="workspace-switch" onClick={cmd}>
            <span className="ws-icon">
              <Layers3 />
            </span>
            <span>Mail workspace</span>
            <ChevronDown size={14} />
          </button>
          <div className="nav-label">WORKSPACE</div>
          <nav>
            {views.map((v, i) => {
              const I = icons[i]
              return (
                <button
                  key={v}
                  className={v === view ? 'active' : ''}
                  onClick={() => navigate(v)}
                >
                  <I />
                  {v === views[2] ? 'Triage & RAG Analytics' : v}
                </button>
              )
            })}
          </nav>
          <div className="nav-label">ACTIONS</div>
          <nav>
            <button onClick={sync} disabled={syncing}>
              <RefreshCw className={syncing ? 'spin' : ''} />
              Sync Zoho Mail
            </button>
            <button
              onClick={() => {
                setRail(false)
                setModal('import')
              }}
            >
              <FileUp />
              Import Email CSV
            </button>
            <button onClick={cmd}>
              <Command />
              Command palette<kbd>⌘ K</kbd>
            </button>
          </nav>
          <div className="rail-bottom">
            <div className="nav-label">
              SYSTEM STATUS <Activity size={13} />
            </div>
            {statuses.map(([name, s], i) => {
              const I = [Server, Database, Boxes][i]
              return (
                <div className="service" key={name} title={s}>
                  <I />
                  {name}
                  <i aria-label={s} className={'dot ' + s.toLowerCase()} />
                </div>
              )
            })}
            <button
              className="signout"
              onClick={async () => {
                try {
                  await request('/logout', { method: 'POST' })
                  signout()
                } catch (e) {
                  if (!(e instanceof ApiError && e.status === 401))
                    setToast(message(e))
                }
              }}
            >
              <LogOut />
              Sign out
            </button>
          </div>
        </div>
      </aside>
      <main className="main">
        <header className="topbar">
          <button
            className="mobile icon"
            aria-label="Open navigation"
            onClick={() => setRail(true)}
          >
            <Menu />
          </button>
          <Layers3 />
          <span>Workspace</span>
          <ChevronRight size={13} />
          <b>{view}</b>
          <button className="top-search" onClick={cmd}>
            <Search />
            Search workspace<kbd>⌘ K</kbd>
          </button>
        </header>
        <div className="page">
          <div className="page-head">
            <div>
              <div className="eyebrow">
                <i />
                {view === views[0]
                  ? 'MAIL INTELLIGENCE'
                  : view === views[1]
                    ? 'GRAPH EXPLORER'
                    : 'WORKSPACE METRICS'}
              </div>
              <h1>{view}</h1>
            </div>
            <span className="health-pill">
              <i
                className={'dot ' + (healthCount === 3 ? 'online' : 'checking')}
              />
              {healthCount === 3
                ? 'Systems online'
                : healthCount + ' / 3 systems online'}
            </span>
          </div>
          {view === views[0] ? (
            <div className="inbox-layout">
              <section className="stream panel">
                <div className="panel-top">
                  <span>
                    <Inbox />
                    Inbox stream
                  </span>
                  <code>{mails.length} EMAILS</code>
                </div>
                <div className="stream-controls">
                  <div className="search">
                    <Search />
                    <input
                      aria-label="Search emails"
                      placeholder="Search emails…"
                      value={query}
                      onChange={(e) => setQuery(e.target.value)}
                    />
                    <ListFilter />
                  </div>
                  <div className="filters">
                    {filters.map((f) => (
                      <button
                        key={f}
                        className={f === filter ? 'active' : ''}
                        onClick={() => setFilter(f)}
                      >
                        {f}
                      </button>
                    ))}
                  </div>
                </div>
                <div className="rows">
                  {filtered.slice(0, limit).map((m) => {
                    const cat = category(m),
                      sent = sentiment(m)
                    return (
                      <button
                        className={'email-row ' + (id === m.id ? 'chosen' : '')}
                        key={m.id}
                        onClick={() => setId(m.id)}
                      >
                        <div className="sender-line">
                          <span className={'avatar color' + (m.id % 5)}>
                            {initials(m.sender)}
                          </span>
                          <strong>{senderName(m.sender)}</strong>
                          <time title={m.time}>{m.time.slice(5, 10)}</time>
                        </div>
                        <h3>{m.subject}</h3>
                        <p>{m.preview || details[m.id]?.body || m.sender}</p>
                        <div className="card-foot">
                          <span className={'category ' + cat.toLowerCase()}>
                            {cat === 'SPAM' ? (
                              <VolumeX />
                            ) : cat === 'MEETING' ? (
                              <CalendarClock />
                            ) : (
                              <Mail />
                            )}
                            {cat === 'SPAM'
                              ? 'Muted spam'
                              : cat.toLowerCase() || 'Unclassified'}
                          </span>
                          <span
                            className={'sentiment s' + sent}
                            title={
                              sent < 0
                                ? 'Negative sentiment'
                                : sent > 0
                                  ? 'Positive sentiment'
                                  : 'Neutral sentiment'
                            }
                          >
                            <i />
                            <i />
                            <i />
                          </span>
                        </div>
                      </button>
                    )
                  })}
                  {!filtered.length && (
                    <div className="empty">
                      <Inbox />
                      <h3>
                        {loading
                          ? 'Loading inbox…'
                          : err
                            ? 'Inbox unavailable'
                            : mails.length
                              ? 'No matching emails'
                              : 'Your inbox is empty'}
                      </h3>
                      <p>
                        {err ||
                          (!loading &&
                            (mails.length
                              ? 'Try a different filter or search.'
                              : 'Sync Zoho Mail or import a CSV.'))}
                      </p>
                      {err && (
                        <button onClick={() => setReload((r) => r + 1)}>
                          Retry
                        </button>
                      )}
                    </div>
                  )}
                  {filtered.length > limit && (
                    <button
                      className="load-more"
                      onClick={() => setLimit((n) => n + 30)}
                    >
                      Load more emails
                    </button>
                  )}
                </div>
              </section>
              <div className="workspace-pane">
                {detailErr && (
                  <p className="notice">
                    {detailErr}{' '}
                    <button onClick={() => setReload((r) => r + 1)}>
                      Refresh
                    </button>
                  </p>
                )}
                <Studio
                  key={id}
                  mail={mail}
                  detail={info}
                  recipients={recipients}
                  state={state}
                  onState={setAux}
                  ask={(q) => (q ? void ask(q, id) : setModal('assistant'))}
                  source={(kind, value) => setSource({ kind, value })}
                  booked={() => setBookingRevision((n) => n + 1)}
                />
              </div>
            </div>
          ) : (
            <Suspense fallback={<p>Loading view…</p>}>
              {(view === views[1] ? graphErr : summaryErr) && (
                <p className="notice">
                  {view === views[1] ? graphErr : summaryErr}{' '}
                  <button onClick={() => setReload((r) => r + 1)}>Retry</button>
                </p>
              )}
              {view === views[1] ? (
                graph ? (
                  <GraphExplorer
                    {...{
                      graph,
                      spatial,
                      setSpatial,
                      selected: node,
                      onSelect: setNode,
                      onScene: sceneData,
                    }}
                  />
                ) : (
                  !graphErr && <p>Loading graph…</p>
                )
              ) : (
                <Analytics {...{ summary, graph, savings }} />
              )}
            </Suspense>
          )}
        </div>
        <button
          className="assistant-pill"
          onClick={() => setModal('assistant')}
        >
          <Sparkles />
          GraphRAG Assistant
        </button>
      </main>
      {toast && (
        <div className="toast" role="status">
          <Activity />
          {toast}
          <button
            className="icon"
            aria-label="Dismiss notification"
            onClick={() => setToast('')}
          >
            <X />
          </button>
        </div>
      )}
      {modal === 'commands' && (
        <Dialog title="Command palette" close={() => setModal('')}>
          <span className="modal-icon">
            <Command />
          </span>
          <h2>Command palette</h2>
          <div className="search">
            <Search />
            <input
              autoFocus
              value={palette}
              maxLength={4000}
              onChange={(e) => setPalette(e.target.value)}
              placeholder="Search emails or type a question…"
              aria-label="Search commands"
            />
          </div>
          <div className="commands">
            {views
              .filter((v) => v.toLowerCase().includes(palette.toLowerCase()))
              .map((v) => {
                const Icon = icons[views.indexOf(v)]
                return (
                  <button key={v} onClick={() => navigate(v)}>
                    <Icon />
                    {v}
                  </button>
                )
              })}
            {'sync zoho mail'.includes(palette.toLowerCase()) && (
              <button onClick={sync} disabled={syncing}>
                <RefreshCw />
                Sync Zoho Mail
              </button>
            )}
            {palette.trim() && (
              <button
                onClick={() => ask(palette.trim(), null)}
                disabled={chatBusy}
              >
                <Sparkles />
                Ask GraphRAG “{palette}”
              </button>
            )}
            {mails
              .filter((m) => matches(m, palette))
              .slice(0, 12)
              .map((m) => (
                <button key={m.id} onClick={() => jump(m.id)}>
                  <Mail />
                  {m.subject}
                </button>
              ))}
          </div>
        </Dialog>
      )}
      {modal === 'assistant' && (
        <Assistant
          {...{
            id,
            busy: chatBusy,
            turns,
            ask,
            jump,
            problem: chatErr,
            close: () => setModal(''),
          }}
        />
      )}
      {modal === 'import' && (
        <ImportCSV
          close={() => setModal('')}
          done={(s) => {
            setToast(s)
            setModal('')
            setReload((n) => n + 1)
          }}
        />
      )}
      {source && (
        <Dialog title="Provenance citation" close={() => setSource(null)}>
          <span className="modal-icon">
            <Network />
          </span>
          <h2>{sourceNode?.label || 'Provenance citation'}</h2>
          <code>{source.value}</code>
          {sourceId ? (
            <>
              <p className="bodytext">{sourceBody || 'Loading source…'}</p>
              <button
                onClick={() => {
                  setSource(null)
                  jump(sourceId)
                }}
              >
                Open source email
              </button>
            </>
          ) : sourceNode ? (
            <dl>
              {Object.entries(sourceNode.properties)
                .filter(([, v]) => v != null)
                .map(([k, v]) => (
                  <div key={k}>
                    <dt>{k}</dt>
                    <dd>{String(v)}</dd>
                  </div>
                ))}
            </dl>
          ) : (
            <p>Source details are unavailable for this citation.</p>
          )}
        </Dialog>
      )}
    </div>
  )
}
