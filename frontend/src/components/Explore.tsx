import { useEffect, useMemo, useRef, useState, type PointerEvent } from 'react'
import {
  forceCenter,
  forceCollide,
  forceLink,
  forceManyBody,
  forceSimulation,
  type SimulationNodeDatum,
} from 'd3-force'
import {
  Activity,
  Box,
  CalendarCheck,
  CheckCheck,
  CircleDot,
  Focus,
  GitFork,
  Inbox,
  ListChecks,
  Minus,
  Plus,
  Search,
  Workflow,
  Zap,
} from 'lucide-react'
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import type { GraphData, GraphNode, Summary } from '../lib/types'
import './Explore.css'

const colors: Record<string, string> = {
  Email: '#36cde4',
  Person: '#ab8bf9',
  Topic: '#fbbf24',
  ActionItem: '#fb7185',
  Meeting: '#53d7ac',
}
const nodeColor = (type: string) => colors[type] ?? '#a1acbf'
const palette = Object.values(colors)

type Positioned = GraphNode & SimulationNodeDatum
type GraphProps = {
  graph: GraphData
  spatial: boolean
  setSpatial: (v: boolean) => void
  selected: string | null
  onSelect: (v: string | null) => void
  onScene: (nodes: GraphNode[], matches: string[]) => void
}

function display(value: unknown): string {
  if (Array.isArray(value)) return value.map(display).join(', ')
  return typeof value === 'object' && value !== null
    ? JSON.stringify(value)
    : String(value ?? '')
}

function ForceView({
  nodes,
  edges,
  matches,
  selected,
  onSelect,
}: {
  nodes: GraphNode[]
  edges: GraphData['edges']
  matches: Set<string>
  selected: string | null
  onSelect: GraphProps['onSelect']
}) {
  const svg = useRef<SVGSVGElement>(null)
  const layout = useMemo(() => {
    const points: Positioned[] = nodes.map((n) => ({ ...n }))
    const byId = new Map(points.map((n) => [n.id, n]))
    const lines = edges.flatMap((edge) => {
      const source = byId.get(edge.from),
        target = byId.get(edge.to)
      return source && target ? [{ source, target, label: edge.label }] : []
    })
    const sim = forceSimulation(points)
      .force(
        'link',
        forceLink<Positioned, (typeof lines)[number]>(lines)
          .distance(56)
          .strength(0.42),
      )
      .force('spacing', forceManyBody().strength(-105))
      .force('collide', forceCollide(12))
      .force('center', forceCenter(0, 0))
      .stop()
    sim.tick(45)
    return { points, lines, sim }
  }, [nodes, edges])
  const [, redraw] = useState(0)
  const [view, setView] = useState({ x: 0, y: 0, zoom: 1 })
  const [hover, setHover] = useState<string | null>(null)
  const interaction = useRef<{
    point: Positioned | null
    id: number
    x: number
    y: number
  } | null>(null)
  const radius = Math.max(130, Math.sqrt(nodes.length) * 23)
  useEffect(() => {
    layout.sim.on('tick', () => redraw((i) => i + 1)).restart()
    return () => {
      layout.sim.stop()
    }
  }, [layout])
  const changeZoom = (factor: number) =>
    setView((v) => ({
      ...v,
      zoom: Math.max(0.2, Math.min(8, v.zoom * factor)),
    }))
  useEffect(() => {
    const el = svg.current
    function wheel(e: WheelEvent) {
      e.preventDefault()
      changeZoom(Math.exp(Math.max(-1, Math.min(1, -e.deltaY / 500))))
    }
    el?.addEventListener('wheel', wheel, { passive: false })
    return () => el?.removeEventListener('wheel', wheel)
  }, [])
  function pointAt(e: PointerEvent<SVGElement>) {
    const p = new DOMPoint(e.clientX, e.clientY)
    return p.matrixTransform(svg.current!.getScreenCTM()!.inverse())
  }
  function begin(e: PointerEvent<SVGElement>, point: Positioned | null) {
    if (e.button !== 0 || interaction.current) return
    e.stopPropagation()
    const p = pointAt(e)
    interaction.current = { point, id: e.pointerId, x: p.x, y: p.y }
    svg.current!.setPointerCapture(e.pointerId)
    if (point) {
      onSelect(point.id)
      point.fx = point.x
      point.fy = point.y
    }
  }
  function move(e: PointerEvent<SVGElement>) {
    const drag = interaction.current
    if (!drag || drag.id !== e.pointerId) return
    const p = pointAt(e)
    const dx = p.x - drag.x,
      dy = p.y - drag.y
    if (drag.point) {
      drag.point.fx = (drag.point.fx ?? 0) + dx / view.zoom
      drag.point.fy = (drag.point.fy ?? 0) + dy / view.zoom
      layout.sim.alpha(0.22).restart()
    } else setView((v) => ({ ...v, x: v.x + dx, y: v.y + dy }))
    drag.x = p.x
    drag.y = p.y
  }
  function end(e: PointerEvent<SVGElement>) {
    const drag = interaction.current
    if (!drag || drag.id !== e.pointerId) return
    if (drag.point) {
      drag.point.fx = null
      drag.point.fy = null
    }
    interaction.current = null
  }
  const dotSize = radius / 52
  return (
    <div className="explore-map">
      <svg
        ref={svg}
        className="explore-svg"
        aria-label="Knowledge graph. Drag nodes to move them, drag the background to pan, and scroll to zoom."
        viewBox={[-radius * 1.35, -radius, radius * 2.7, radius * 2].join(' ')}
        onPointerDown={(e) => begin(e, null)}
        onPointerMove={move}
        onPointerUp={end}
        onPointerCancel={end}
        onLostPointerCapture={end}
      >
        <g transform={`translate(${view.x} ${view.y}) scale(${view.zoom})`}>
          {layout.lines.map(({ source, target, label }, i) => (
            <line
              key={i}
              x1={source.x}
              y1={source.y}
              x2={target.x}
              y2={target.y}
              stroke={
                source.id === selected || target.id === selected
                  ? '#8195b2'
                  : '#374558'
              }
              strokeWidth={1}
              vectorEffect="non-scaling-stroke"
            >
              <title>{label}</title>
            </line>
          ))}
          {layout.points.map((p) => {
            const active =
              p.id === selected || p.id === hover || matches.has(p.id)
            return (
              <g
                key={p.id}
                transform={`translate(${p.x},${p.y})`}
                role="button"
                tabIndex={0}
                className="explore-dot"
                aria-label={`${p.type} · ${p.label}`}
                onFocus={() => setHover(p.id)}
                onBlur={() => setHover(null)}
                onPointerEnter={() => setHover(p.id)}
                onPointerLeave={() => setHover(null)}
                onPointerDown={(e) => begin(e, p)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault()
                    onSelect(p.id)
                  }
                }}
              >
                <title>
                  {p.type} · {p.label}
                </title>
                <circle r={dotSize * 2.3} fill="transparent" />
                {active && (
                  <circle
                    r={dotSize * 1.8}
                    stroke={nodeColor(p.type)}
                    strokeWidth={1.3}
                    vectorEffect="non-scaling-stroke"
                    fill="none"
                  />
                )}
                <circle r={dotSize} fill={nodeColor(p.type)} />
                {(active || nodes.length <= 15) && (
                  <text
                    y={-dotSize * 2.7}
                    textAnchor="middle"
                    fontSize={dotSize * 2.9}
                  >
                    {(p.label || p.type).slice(0, 32)}
                  </text>
                )}
              </g>
            )
          })}
        </g>
      </svg>
      {!nodes.length && <p className="explore-empty">No nodes to display</p>}
      <div className="explore-map-tools">
        <button aria-label="Zoom in" onClick={() => changeZoom(1.3)}>
          <Plus size={16} />
        </button>
        <button aria-label="Zoom out" onClick={() => changeZoom(1 / 1.3)}>
          <Minus size={16} />
        </button>
        <button
          aria-label="Reset graph view"
          onClick={() => setView({ x: 0, y: 0, zoom: 1 })}
        >
          <Focus size={16} />
        </button>
      </div>
    </div>
  )
}

export function GraphExplorer({
  graph,
  spatial,
  setSpatial,
  selected,
  onSelect,
  onScene,
}: GraphProps) {
  const [disabled, setDisabled] = useState<string[]>([])
  const [query, setQuery] = useState('')
  const nodes = useMemo(
    () => graph.nodes.filter((n) => !disabled.includes(n.type)),
    [graph.nodes, disabled],
  )
  const matches = useMemo(() => {
    const q = query.trim().toLowerCase()
    return q
      ? nodes.filter((n) =>
          [n.id, n.label, ...Object.values(n.properties)].some((v) =>
            display(v).toLowerCase().includes(q),
          ),
        )
      : []
  }, [query, nodes])
  const ids = useMemo(() => matches.map((n) => n.id), [matches])
  const highlights = useMemo(() => new Set(ids), [ids])
  const scene = useRef(onScene)
  scene.current = onScene
  useEffect(() => {
    scene.current(nodes, ids)
  }, [nodes, ids])
  const index = useMemo(
    () => new Map(graph.nodes.map((n) => [n.id, n])),
    [graph.nodes],
  )
  const item = selected ? index.get(selected) : null
  const neighbors = item
    ? graph.edges.filter((e) => e.from === item.id || e.to === item.id)
    : []
  function inspect(n: GraphNode) {
    if (disabled.includes(n.type))
      setDisabled((current) => current.filter((t) => t !== n.type))
    onSelect(n.id)
  }
  return (
    <section className="explore-layout">
      <div className="explore-panel">
        <div className="explore-header">
          <h2>
            <Workflow size={18} />
            Graph explorer
          </h2>
          <div className="explore-mode">
            <button aria-pressed={!spatial} onClick={() => setSpatial(false)}>
              <GitFork size={15} />
              2D Graph
            </button>
            <button aria-pressed={spatial} onClick={() => setSpatial(true)}>
              <Box size={15} />
              3D Orbit
            </button>
          </div>
        </div>
        <label className="explore-search">
          <Search size={17} />
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Find a node or property…"
            aria-label="Find a node or property"
          />
        </label>
        {query.trim() && (
          <div className="explore-results">
            <span>{matches.length} matches</span>
            {matches.slice(0, 16).map((n) => (
              <button key={n.id} onClick={() => inspect(n)}>
                {n.label || n.type}
              </button>
            ))}
          </div>
        )}
        {spatial ? (
          <div
            id="spatial-slot"
            className="explore-space"
            aria-label="Spatial graph viewport"
          />
        ) : (
          <ForceView
            nodes={nodes}
            edges={graph.edges}
            matches={highlights}
            selected={selected}
            onSelect={onSelect}
          />
        )}
        <div className="explore-legend" aria-label="Visible node types">
          {Object.entries(colors).map(([type, color]) => (
            <button
              key={type}
              aria-pressed={!disabled.includes(type)}
              onClick={() => {
                setDisabled((old) =>
                  old.includes(type)
                    ? old.filter((t) => t !== type)
                    : [...old, type],
                )
                if (item?.type === type && !disabled.includes(type))
                  onSelect(null)
              }}
            >
              <i style={{ background: color }} />
              {type}
            </button>
          ))}
        </div>
        <div className="explore-foot">
          {nodes.length.toLocaleString()} /{' '}
          {graph.nodes.length.toLocaleString()} nodes ·{' '}
          {graph.edges.length.toLocaleString()} total connections
        </div>
      </div>
      <aside className="explore-panel explore-inspector">
        <h2>
          <CircleDot size={18} />
          Node inspector
        </h2>
        {item ? (
          <>
            <span
              className="explore-kind"
              style={{ color: nodeColor(item.type) }}
            >
              {item.type}
            </span>
            <h3>{item.label || item.type}</h3>
            <dl>
              <dt>Node ID</dt>
              <dd>{item.id}</dd>
              {Object.entries(item.properties)
                .filter(([, v]) => v != null)
                .map(([k, v]) => (
                  <div key={k}>
                    <dt>{k}</dt>
                    <dd>{display(v)}</dd>
                  </div>
                ))}
            </dl>
            <h4>
              Connected nodes <small>{neighbors.length}</small>
            </h4>
            {neighbors.map((edge, i) => {
              const other = index.get(
                edge.from === item.id ? edge.to : edge.from,
              )
              return (
                other && (
                  <button
                    className="explore-neighbor"
                    key={i}
                    onClick={() => inspect(other)}
                  >
                    <i style={{ background: nodeColor(other.type) }} />
                    <span>
                      {other.label || other.type}
                      <small>{edge.label}</small>
                    </span>
                  </button>
                )
              )
            })}
          </>
        ) : (
          <p>Select a node to inspect its properties and connections.</p>
        )}
      </aside>
    </section>
  )
}

const tooltip = {
  backgroundColor: '#121a29',
  border: '1px solid #324056',
  borderRadius: 10,
  color: '#f0f5fe',
}
const axis = { fill: '#a5b2c5', fontSize: 12 }
function chartData(group: Record<string, number> | undefined) {
  return Object.entries(group ?? {}).map(([name, value]) => ({ name, value }))
}

export function Analytics({
  summary,
  graph,
  savings,
}: {
  summary: Summary | null
  graph: GraphData | null
  savings: number | null
}) {
  const categories = chartData(summary?.categories)
  const sentiment = chartData(summary?.sentiment)
  const actions = chartData(summary?.actionItems)
  const metrics = [
    {
      label: 'Emails indexed',
      value: summary && categories.reduce((sum, d) => sum + d.value, 0),
      Icon: Inbox,
      color: colors.Email,
    },
    {
      label: 'Regex fast-path savings',
      value: savings,
      detail: 'model calls skipped',
      Icon: Zap,
      color: colors.Person,
    },
    {
      label: 'Open action items',
      value: summary && (summary.actionItems.Pending ?? 0),
      Icon: ListChecks,
      color: colors.ActionItem,
    },
    {
      label: 'Confirmed meetings',
      value:
        graph &&
        graph.nodes.filter(
          (n) => n.type === 'Meeting' && n.properties.status === 'CONFIRMED',
        ).length,
      Icon: CalendarCheck,
      color: colors.Meeting,
    },
  ]
  const sentimentColor: Record<string, string> = {
    Positive: '#53d7ac',
    Neutral: '#66b3dd',
    Negative: '#f77994',
    Unknown: '#979bb2',
  }
  const chartHeight = 244
  return (
    <div className="explore-analytics">
      <div className="explore-metrics">
        {metrics.map(({ label, value, Icon, detail, color }) => (
          <article key={label} className="explore-panel">
            <Icon size={20} style={{ color }} />
            <h3>{label}</h3>
            <strong>{value?.toLocaleString() ?? '—'}</strong>
            {detail && (
              <small>
                {value == null ? 'Unavailable from summary' : detail}
              </small>
            )}
          </article>
        ))}
      </div>
      <div className="explore-charts">
        <article className="explore-panel">
          <h2>
            <Inbox size={18} />
            Email categories
          </h2>
          {categories.length ? (
            <ResponsiveContainer width="100%" height={chartHeight}>
              <BarChart
                data={categories}
                layout="vertical"
                margin={{ left: 0, right: 24, top: 10, bottom: 0 }}
              >
                <CartesianGrid
                  stroke="#283143"
                  horizontal={false}
                  strokeDasharray="2 5"
                />
                <XAxis
                  type="number"
                  allowDecimals={false}
                  tick={axis}
                  axisLine={false}
                  tickLine={false}
                />
                <YAxis
                  dataKey="name"
                  type="category"
                  tick={axis}
                  width={82}
                  axisLine={false}
                  tickLine={false}
                />
                <Tooltip
                  contentStyle={tooltip}
                  itemStyle={{ color: 'white' }}
                  cursor={{ fill: '#ffffff08' }}
                />
                <Bar
                  name="Emails"
                  dataKey="value"
                  radius={[0, 4, 4, 0]}
                  maxBarSize={22}
                >
                  {categories.map((d, i) => (
                    <Cell key={d.name} fill={palette[i % palette.length]} />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          ) : (
            <p>
              {summary
                ? 'No indexed emails yet.'
                : 'Category data unavailable.'}
            </p>
          )}
        </article>
        <article className="explore-panel">
          <h2>
            <Activity size={18} />
            Sentiment distribution
          </h2>
          {sentiment.length ? (
            <>
              <ResponsiveContainer width="100%" height={190}>
                <PieChart>
                  <Pie
                    data={sentiment}
                    dataKey="value"
                    nameKey="name"
                    innerRadius={53}
                    outerRadius={78}
                    paddingAngle={3}
                    stroke="none"
                  >
                    {sentiment.map((d) => (
                      <Cell
                        key={d.name}
                        fill={sentimentColor[d.name] || '#a78bfa'}
                      />
                    ))}
                  </Pie>
                  <Tooltip
                    contentStyle={tooltip}
                    itemStyle={{ color: 'white' }}
                  />
                </PieChart>
              </ResponsiveContainer>
              <div className="explore-values">
                {sentiment.map((d) => (
                  <span key={d.name}>
                    <i style={{ background: sentimentColor[d.name] }} />
                    {d.name} <b>{d.value}</b>
                  </span>
                ))}
              </div>
            </>
          ) : (
            <p>
              {summary
                ? 'No sentiment data yet.'
                : 'Sentiment data unavailable.'}
            </p>
          )}
        </article>
        <article className="explore-panel">
          <h2>
            <CheckCheck size={18} />
            Action item status
          </h2>
          {actions.length ? (
            <ResponsiveContainer width="100%" height={chartHeight}>
              <BarChart
                data={actions}
                margin={{ top: 12, right: 20, bottom: 0, left: 0 }}
              >
                <CartesianGrid
                  stroke="#283143"
                  vertical={false}
                  strokeDasharray="2 5"
                />
                <XAxis
                  dataKey="name"
                  tick={axis}
                  axisLine={false}
                  tickLine={false}
                />
                <YAxis
                  allowDecimals={false}
                  tick={axis}
                  width={38}
                  axisLine={false}
                  tickLine={false}
                />
                <Tooltip
                  contentStyle={tooltip}
                  itemStyle={{ color: 'white' }}
                  cursor={{ fill: '#ffffff08' }}
                />
                <Bar
                  name="Action items"
                  dataKey="value"
                  maxBarSize={56}
                  radius={[5, 5, 0, 0]}
                >
                  {actions.map((d) => (
                    <Cell
                      key={d.name}
                      fill={
                        d.name === 'Pending'
                          ? colors.ActionItem
                          : colors.Meeting
                      }
                    />
                  ))}
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          ) : (
            <p>
              {summary
                ? 'No action items yet.'
                : 'Action item data unavailable.'}
            </p>
          )}
        </article>
      </div>
    </div>
  )
}
