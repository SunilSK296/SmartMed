import { heapHeight, layoutHeap } from '../../utils/heapLayout'
import type { HeapNode } from '../../types'

/** SVG rendering of the heap exactly as held by the backend (array index -> position). Nothing here is simulated. */
export function HeapTree({ nodes, highlightId }: { nodes: HeapNode[]; highlightId?: string }) {
  if (nodes.length === 0) return null
  const levels = Math.floor(Math.log2(nodes.length)) + 1
  const width = Math.max(720, 2 ** (levels - 1) * 78)
  const pos = layoutHeap(nodes.length, width)
  const height = heapHeight(nodes.length) + 46

  return (
    <div className="overflow-x-auto rounded-lg border border-slate-200 bg-white">
      <svg viewBox={`0 0 ${width} ${height}`} width={width} height={height} role="img" aria-label="Indexed max-heap tree">
        {pos.map((p) => p.parent >= 0 && (
          <line key={`e${p.index}`} x1={pos[p.parent].x} y1={pos[p.parent].y} x2={p.x} y2={p.y} stroke="#cbd5e1" strokeWidth={2} />
        ))}
        {pos.map((p, i) => {
          const t = nodes[i].task
          const root = i === 0
          const fill = t.emergency ? '#fee2e2' : root ? '#dbeafe' : '#ffffff'
          const stroke = t.emergency ? '#dc2626' : root ? '#1d4ed8' : '#64748b'
          return (
            <g key={t.taskId} transform={`translate(${p.x},${p.y})`}>
              <title>{`#${i} ${t.medicineName}\npriority ${t.priority.toFixed(2)} (computed ${t.computedScore.toFixed(2)})${t.emergency ? '\nEMERGENCY: ' + t.emergencyReason : ''}`}</title>
              <circle r={26} fill={fill} stroke={t.taskId === highlightId ? '#f59e0b' : stroke} strokeWidth={root || t.taskId === highlightId ? 3 : 2} />
              <text textAnchor="middle" y={4} fontSize={12} fontWeight={700} fill="#0f2c52">{t.priority >= 100 ? Math.round(t.priority) : t.priority.toFixed(1)}</text>
              <text textAnchor="middle" y={42} fontSize={10.5} fill="#475569">{t.medicineName.length > 16 ? t.medicineName.slice(0, 15) + '…' : t.medicineName}</text>
              <text textAnchor="middle" y={-31} fontSize={9} fill="#94a3b8">[{i}]</text>
            </g>
          )
        })}
      </svg>
    </div>
  )
}
