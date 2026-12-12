import {
  Component,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react'
import { Canvas, useFrame, useThree } from '@react-three/fiber'
import { Html, OrbitControls } from '@react-three/drei'
import * as THREE from 'three'

import type { SpatialProps } from './EnergyOrbScene'
const nodeColors: Record<string, string> = {
  Email: '#22d3ee',
  Person: '#a78bfa',
  Topic: '#fbbf24',
  ActionItem: '#fb7185',
  Meeting: '#34d399',
}
class SceneBoundary extends Component<
  { children: ReactNode; fallback: ReactNode },
  { failed: boolean }
> {
  state = { failed: false }
  static getDerivedStateFromError() {
    return { failed: true }
  }
  render() {
    return this.state.failed ? this.props.fallback : this.props.children
  }
}

// Instances keep graph rendering at a fixed draw-call count as the mailbox grows.
function SpatialNodes({
  nodes,
  selected,
  matches,
  onSelect,
}: Pick<SpatialProps, 'nodes' | 'selected' | 'matches' | 'onSelect'>) {
  const mesh = useRef<THREE.InstancedMesh>(null!)
  const system = useRef<THREE.Group>(null!)
  const [hover, setHover] = useState<string | null>(null)
  const positions = useMemo(
    () =>
      nodes.map((_, i) => {
        const angle = i * Math.PI * (3 - Math.sqrt(5))
        const z = 1 - (2 * (i + 0.5)) / nodes.length
        const radius = 1.12 + (i % 4) * 0.13
        const r = Math.sqrt(1 - z * z) * radius
        return new THREE.Vector3(
          r * Math.cos(angle),
          radius * z * 0.8,
          r * Math.sin(angle),
        )
      }),
    [nodes],
  )
  useLayoutEffect(() => {
    const matrix = new THREE.Object3D()
    const color = new THREE.Color()
    const highlights = new Set(matches)
    nodes.forEach((node, index) => {
      const active = selected === node.id || hover === node.id
      matrix.position.copy(positions[index])
      matrix.scale.setScalar(
        active ? 0.064 : highlights.has(node.id) ? 0.054 : 0.035,
      )
      matrix.updateMatrix()
      mesh.current.setMatrixAt(index, matrix.matrix)
      color.set(
        active || highlights.has(node.id)
          ? '#ffffff'
          : nodeColors[node.type] || '#aab8c8',
      )
      mesh.current.setColorAt(index, color)
    })
    mesh.current.instanceMatrix.needsUpdate = true
    if (mesh.current.instanceColor)
      mesh.current.instanceColor.needsUpdate = true
    mesh.current.computeBoundingSphere()
  }, [nodes, positions, selected, matches, hover])
  useFrame((_, delta) => {
    if (!hover) system.current.rotation.y += delta * 0.075
  })
  const focused = nodes.findIndex((n) => n.id === (hover ?? selected))
  return (
    <group ref={system}>
      <instancedMesh
        ref={mesh}
        args={[undefined, undefined, nodes.length]}
        onPointerMove={(e) => {
          e.stopPropagation()
          setHover(nodes[e.instanceId ?? -1]?.id ?? null)
        }}
        onPointerOut={() => setHover(null)}
        onClick={(e) => {
          e.stopPropagation()
          const n = nodes[e.instanceId ?? -1]
          if (n && e.delta < 5) onSelect(n.id)
        }}
      >
        <sphereGeometry args={[1, 10, 8]} />
        <meshBasicMaterial />
      </instancedMesh>
      {focused >= 0 && (
        <Html
          position={positions[focused]}
          center
          style={{
            pointerEvents: 'none',
            transform: 'translateY(-20px)',
            whiteSpace: 'nowrap',
            color: '#effaff',
            background: '#0b1024ee',
            border: '1px solid #576388',
            borderRadius: 6,
            padding: '3px 8px',
            fontSize: 12,
          }}
        >
          {nodes[focused].label}
        </Html>
      )}
    </group>
  )
}

function Scene(props: SpatialProps) {
  const viewport = useThree((s) => s.viewport)
  const fit = Math.min(1, viewport.width / 3.6, viewport.height / 3.6)
  return (
    <>
      <group scale={fit}>
        <SpatialNodes {...props} />
      </group>
      <OrbitControls
        makeDefault
        enableZoom={false}
        enablePan={false}
        autoRotate
        autoRotateSpeed={0.28}
      />
    </>
  )
}

function ContextMonitor({ onChange }: { onChange: (lost: boolean) => void }) {
  const canvas = useThree((s) => s.gl.domElement)
  useEffect(() => {
    const onLost = (event: Event) => {
      event.preventDefault()
      onChange(true)
    }
    const onRestored = () => onChange(false)
    canvas.addEventListener('webglcontextlost', onLost)
    canvas.addEventListener('webglcontextrestored', onRestored)
    return () => {
      canvas.removeEventListener('webglcontextlost', onLost)
      canvas.removeEventListener('webglcontextrestored', onRestored)
    }
  }, [canvas, onChange])
  return null
}

export default function SpatialGraph(props: SpatialProps) {
  const [contextLost, setContextLost] = useState(false)
  const fallback = (
    <div
      style={{
        width: '100%',
        height: '100%',
        display: 'grid',
        placeItems: 'center',
      }}
    >
      <select
        aria-label="Inspect a graph node"
        value={props.selected ?? ''}
        onChange={(e) => props.onSelect(e.target.value)}
      >
        <option value="" disabled>
          Inspect a node
        </option>
        {props.nodes.map((node) => (
          <option key={node.id} value={node.id}>
            {node.type} · {node.label}
          </option>
        ))}
      </select>
    </div>
  )
  return (
    <SceneBoundary fallback={fallback}>
      <div style={{ width: '100%', height: '100%', position: 'relative' }}>
        <Canvas
          frameloop={props.visible ? 'always' : 'never'}
          dpr={[1, 1.5]}
          camera={{ position: [0, 0, 4.7], fov: 38 }}
          gl={{
            antialias: true,
            alpha: true,
            powerPreference: 'high-performance',
          }}
          aria-label="Spatial knowledge graph, drag to orbit and select a node to inspect"
          fallback={fallback}
        >
          <ContextMonitor onChange={setContextLost} />
          <Scene {...props} />
        </Canvas>
        {contextLost && (
          <div style={{ position: 'absolute', inset: 0 }}>{fallback}</div>
        )}
      </div>
    </SceneBoundary>
  )
}
