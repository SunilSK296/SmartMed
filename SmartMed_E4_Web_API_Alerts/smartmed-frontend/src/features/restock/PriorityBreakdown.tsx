import type { ReorderTask } from '../../types'
import { Meter } from '../../components/ui'
import { fmtNumber } from '../../utils/format'

/** The four normalised factors of the priority formula for one task. */
export function PriorityBreakdown({ task }: { task: ReorderTask }) {
  return (
    <div className="grid gap-x-8 gap-y-2 text-sm sm:grid-cols-2">
      <div className="flex items-center justify-between gap-3"><span className="text-slate-500">Stock urgency (W1)</span><Meter value={task.stockUrgency} tone="bg-red-500" /></div>
      <div className="flex items-center justify-between gap-3"><span className="text-slate-500">Consumption urgency (W2)</span><Meter value={task.consumptionUrgency} tone="bg-amber-500" /></div>
      <div className="flex items-center justify-between gap-3"><span className="text-slate-500">Criticality (W3)</span><Meter value={task.criticalityFactor} tone="bg-purple-500" /></div>
      <div className="flex items-center justify-between gap-3"><span className="text-slate-500">Expiry risk (W4)</span><Meter value={task.expiryRisk} tone="bg-blue-500" /></div>
      <div className="sm:col-span-2 mt-1 rounded-lg bg-slate-50 px-3 py-2 text-xs text-slate-600">
        Score = 100 × (W1·stock + W2·consumption + W3·criticality + W4·expiry) = <b>{fmtNumber(task.computedScore, 2)}</b>
        {task.emergency && <> - manual emergency override <b>{fmtNumber(task.manualOverride, 0)}</b> by {task.emergencyBy}: “{task.emergencyReason}”</>}
        <br />Trigger: {task.trigger ?? '-'} - stock {fmtNumber(task.currentStock)} vs reorder level {fmtNumber(task.reorderLevel)} - suggested order {fmtNumber(task.suggestedQuantity)}
      </div>
    </div>
  )
}
