import {
  lazy,
  Suspense,
  useEffect,
  useId,
  useState,
  type CSSProperties,
} from 'react'
import type { GraphNode } from '../../lib/types'

export type OrbState = 'idle' | 'retrieving' | 'urgent' | 'booked' | 'muted'
export interface SpatialProps {
  visible: boolean
  nodes: GraphNode[]
  selected: string | null
  matches: string[]
  onSelect: (id: string) => void
}
const SpatialGraph = lazy(() => import('./SpatialGraph'))
const orbits = [
  { radius: 87, rise: 31, tilt: -26 },
  { radius: 76, rise: 33, tilt: 54 },
  { radius: 65, rise: 27, tilt: -69 },
]

function Crystal({ state }: { state: OrbState }) {
  const id = useId()
  const paint = (name: string) => 'url(#' + id + name + ')'
  function arcs(front: boolean) {
    return orbits.map(({ radius, rise, tilt }, i) => {
      const d =
        'M ' +
        -radius +
        ' 0 A ' +
        radius +
        ' ' +
        rise +
        ' 0 0 ' +
        (front ? '0' : '1') +
        ' ' +
        radius +
        ' 0'
      return (
        <g key={radius} transform={'rotate(' + tilt + ')'}>
          <g
            className="gimbal"
            style={
              {
                '--cycle': [18, 24, 29][i] + 's',
                '--phase': [-2, -11, -6][i] + 's',
              } as CSSProperties
            }
          >
            <path d={d} stroke="#090d15" strokeWidth="6.8" />
            <path d={d} stroke={paint('alloy')} strokeWidth="5" />
            <path
              d={d}
              stroke={paint('gold')}
              strokeWidth="1.4"
              strokeDasharray="18 3 2 3 2 15"
              className="circuit"
            />
          </g>
        </g>
      )
    })
  }
  return (
    <div
      className={'core-art core-' + state}
      role="img"
      aria-label={'Neural core, ' + state}
    >
      <div className="core-aura" />
      <div className="core-aura accent" />
      <svg viewBox="-108 -102 216 204" aria-hidden="true" fill="none">
        <defs>
          <linearGradient
            id={id + 'alloy'}
            x2=".65"
            y2="1"
            gradientUnits="objectBoundingBox"
          >
            <stop stopColor="#88919b" />
            <stop offset=".19" stopColor="#222c39" />
            <stop offset=".48" stopColor="#101722" />
            <stop offset=".72" stopColor="#53636e" />
            <stop offset="1" stopColor="#171e2f" />
          </linearGradient>
          <linearGradient id={id + 'gold'}>
            <stop stopColor="#775424" />
            <stop offset=".32" stopColor="#ffdfa0" />
            <stop offset=".7" stopColor="#956a32" />
            <stop offset="1" stopColor="#eec681" />
          </linearGradient>
          <linearGradient id={id + 'left'} x2="1" y2="1">
            <stop stopColor="#f5ffff" />
            <stop offset=".35" stopColor="#8affff" />
            <stop offset="1" stopColor="#1486a6" />
          </linearGradient>
          <linearGradient id={id + 'right'} x2=".3" y2="1">
            <stop stopColor="#8af4ff" />
            <stop offset=".45" stopColor="#2395ae" />
            <stop offset="1" stopColor="#11324d" />
          </linearGradient>
          <linearGradient id={id + 'tip'} x2=".7" y2="1">
            <stop stopColor="#09627c" />
            <stop offset=".65" stopColor="#43ccd9" />
            <stop offset="1" stopColor="#bfffff" />
          </linearGradient>
        </defs>
        <g className="core-orbits">
          {arcs(false)}
          <g className="prism">
            <path d="M-3 -52 -32 -5 -9 11Z" fill={paint('left')} />
            <path d="M-3 -52 -9 11 22 -2Z" fill="#55dbe7" />
            <path d="M-3 -52 22 -2 32 -12Z" fill={paint('right')} />
            <path d="M-32 -5 -9 11 3 54Z" fill="#168ba4" />
            <path d="M-9 11 22 -2 3 54Z" fill={paint('tip')} />
            <path d="M22 -2 32 -12 3 54Z" fill="#135269" />
            <path
              d="M-3 -52 -9 11 3 54 M-32 -5 -9 11 22 -2 32 -12"
              stroke="#d5ffff"
              strokeOpacity=".74"
              strokeWidth=".8"
            />
            <path d="M-5 -44 -18 -9 -13 -6Z" fill="#f6ffff" opacity=".78" />
          </g>
          {arcs(true)}
        </g>
      </svg>
    </div>
  )
}

export default function EnergyOrbScene(
  props: SpatialProps & { state: OrbState; spatial: boolean },
) {
  const [openedSpatial, setOpenedSpatial] = useState(props.spatial)
  useEffect(() => {
    if (props.spatial) setOpenedSpatial(true)
  }, [props.spatial])
  return (
    <div
      className={'neural-scene' + (props.spatial ? ' spatial' : '')}
      data-visible={props.visible}
    >
      <Crystal state={props.state} />
      {(openedSpatial || props.spatial) && (
        <div
          className="spatial-layer"
          aria-hidden={!props.spatial}
          style={{ visibility: props.spatial ? 'visible' : 'hidden' }}
        >
          <Suspense fallback={null}>
            <SpatialGraph {...props} visible={props.spatial && props.visible} />
          </Suspense>
        </div>
      )}
    </div>
  )
}
