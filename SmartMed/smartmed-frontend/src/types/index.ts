export type Role = 'PHARMACY_STAFF' | 'INVENTORY_MANAGER' | 'PHARMACY_MANAGER'
export type Criticality = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'
export type StockStatus = 'OUT' | 'CRITICAL' | 'LOW' | 'OK'

export interface User { id: string; username: string; fullName: string; email: string; role: Role; department?: string; lastLoginAt?: string }
export interface LoginResponse { token: string; tokenType: string; expiresAt: string; user: User }

export interface PageResponse<T> { content: T[]; page: number; size: number; totalElements: number; totalPages: number }

export interface Medicine {
  id: string; code: string; name: string; genericName?: string; typeId?: string; typeName?: string; form?: string; strength?: string
  unit?: string; reorderLevel: number; criticalLevel: number; criticality: Criticality; unitCost: number; totalQuantity: number
  avgDailyConsumption: number; stockStatus: StockStatus; preferredSupplierId?: string; active: boolean; demo: boolean
  version?: number; createdAt?: string; updatedAt?: string
}
export interface MedicineInput {
  code: string; name: string; genericName?: string; typeId?: string; form?: string; strength?: string; unit?: string
  reorderLevel: number; criticalLevel: number; criticality: Criticality; unitCost: number; preferredSupplierId?: string
  active?: boolean; version?: number
}
export interface MedicineType { id: string; name: string; description?: string; active: boolean }

export interface Batch {
  id: string; medicineId: string; medicineName?: string; batchNumber: string; supplierId?: string; supplierName?: string
  quantity: number; initialQuantity: number; expiryDate: string; receivedDate?: string; status: 'ACTIVE' | 'DEPLETED' | 'EXPIRED'
  daysToExpiry: number; version?: number
}

export interface ConsumptionLog { id: string; eventId: string; medicineId: string; medicineName: string; quantity: number; department: string; username: string; consumedAt: string; allocationCount: number }
export interface ConsumptionResponse { eventId: string; status: string; duplicate: boolean; resultingTotal?: number; quantity: number; latencyMs: number; worker?: string; allocations: string[] }

export type AlertType = 'LOW_STOCK' | 'CRITICAL_STOCK' | 'EXPIRY_SOON' | 'EXPIRED'
export interface StockAlert { id: string; medicineId: string; medicineName: string; type: AlertType; status: string; currentQuantity: number; threshold: number; batchNumber?: string; expiryDate?: string; daysToExpiry?: number; message: string; createdAt: string }

export type TaskStatus = 'OPEN' | 'APPROVED' | 'REJECTED' | 'ORDERED' | 'FULFILLED' | 'CANCELLED'
export interface ReorderTask {
  id: string; medicineId: string; medicineName: string; status: TaskStatus; computedScore: number; priorityScore: number
  stockUrgency: number; consumptionUrgency: number; criticalityFactor: number; expiryRisk: number; currentStock: number
  reorderLevel: number; suggestedQuantity: number; trigger?: string; emergency: boolean; manualOverride?: number
  emergencyReason?: string; emergencyBy?: string; decidedBy?: string; decidedAt?: string; decisionNote?: string
  purchaseOrderId?: string; createdAt: string; updatedAt?: string; version?: number
}
export interface TaskView { rank?: number; task: ReorderTask }

export interface Supplier { id: string; name: string; contactPerson?: string; email?: string; phone?: string; address?: string; leadTimeDays: number; active: boolean; demo?: boolean; version?: number }
export interface SupplierInput { name: string; contactPerson?: string; email?: string; phone?: string; address?: string; leadTimeDays: number; active?: boolean; version?: number }

export type PoStatus = 'CREATED' | 'SENT' | 'PARTIALLY_RECEIVED' | 'RECEIVED' | 'CANCELLED'
export interface PurchaseOrder { id: string; poNumber: string; supplierId: string; supplierName: string; status: PoStatus; taskId?: string; createdBy: string; createdAt: string; expectedDate?: string; notes?: string; itemCount: number; totalQuantity: number; receivedQuantity: number }
export interface PurchaseOrderItem { id: string; purchaseOrderId: string; medicineId: string; medicineName: string; quantityOrdered: number; quantityReceived: number; unitCost: number }
export interface PurchaseOrderDetail { order: PurchaseOrder; items: PurchaseOrderItem[] }
export interface StockReceipt { id: string; receiptNumber: string; purchaseOrderId: string; poNumber: string; medicineId: string; medicineName: string; batchNumber: string; quantity: number; expiryDate: string; receivedBy: string; receivedAt: string }

export interface AuditLog { id: string; timestamp: string; username: string; role: string; category: string; action: string; entityType?: string; entityId?: string; medicineId?: string; medicineName?: string; details?: Record<string, unknown> }
export interface AppNotification { id: string; type: string; severity: 'INFO' | 'WARNING' | 'CRITICAL'; title: string; message: string; status: string; attempts: number; createdAt: string; readBy: string[] }

export interface DashboardSummary {
  generatedAt: string; activeMedicines: number; totalUnits: number; outOfStock: number; criticalStock: number; lowStock: number
  expiringSoon: number; expired: number; consumptionToday: number; consumptionEventsToday: number
  openRestockTasks?: number; emergencyTasks?: number; openPurchaseOrders?: number; queueLength?: number; failedEvents?: number
}
export interface Analytics {
  days: number; consumptionByDay: { date: string; quantity: number; events: number }[]
  byDepartment: { name: string; quantity: number; events: number }[]; topMedicines: { name: string; quantity: number; events: number }[]
  stockStatus: Record<string, number>; priorityBuckets: Record<string, number>
}

export interface Breakdown { stockUrgency: number; consumptionUrgency: number; criticality: number; expiryRisk: number; score: number; weights: { stock: number; consumption: number; criticality: number; expiry: number } }
export interface HeapTaskView { taskId: string; medicineId: string; medicineName: string; priority: number; computedScore: number; emergency: boolean; manualOverride?: number; emergencyReason?: string; emergencyBy?: string; createdAtMillis: number; breakdown?: Breakdown }
export interface HeapNode { index: number; parent: number; left: number; right: number; child1?: number; child2?: number; child3?: number; child4?: number; children?: number[]; task: HeapTaskView }
export interface HeapOperation { seq: number; at: string; type: string; taskId?: string; medicineName?: string; priorityBefore?: number; priorityAfter?: number; heapSizeAfter: number; detail?: string }
export interface HeapSnapshot { size: number; array: HeapNode[]; highest?: HeapTaskView; validHeap: boolean; indexConsistent: boolean; stats: { comparisons: number; swaps: number; inserts: number; extracts: number; updates: number; deletes: number }; operations: HeapOperation[] }

export interface WorkerInfo { name: string; state: string; currentEventId?: string; currentMedicineId?: string; processed: number; failed: number }
export interface EventResult { eventId: string; type: string; medicineId: string; status: string; quantityRequested: number; quantityApplied: number; resultingTotal: number; errorCode?: string; errorMessage?: string; workerName: string; attempts: number; latencyMs: number; completedAt: string }
export interface PartitionMetrics { partition: number; queueLength: number; processed: number; failed: number; batches: number; restarts: number; halted: boolean }
export interface OsMetrics {
  at: string; running: boolean; workerCount: number; activeWorkers: number; queueLength: number; queueCapacity: number; submitted: number
  processing: number; completed: number; failed: number; duplicatesRejected: number; retried: number; recovered: number; queueRejected: number
  avgLatencyMs: number; p95LatencyMs: number; maxLatencyMs: number; throughputPerSec: number; lockAcquisitions: number; lockContentions: number
  lockTimeouts: number; activeLocks: number; workers: WorkerInfo[]; recent: EventResult[]
  mode?: 'SINGLE_WRITER' | 'LOCK_BASELINE'; batchSize?: number; partitions?: PartitionMetrics[]; groupCommits?: number; avgBatchSize?: number
}
export interface EngineInfo { id: string; name: string; subject: string; status: 'UP' | 'DEGRADED'; details: Record<string, unknown> }
export interface EngineStatus { generatedAt: string; engines: EngineInfo[] }

export interface DemoEventLine { label: string; quantity: number; submit: string; status: string; errorCode?: string; worker?: string; attempts: number; latencyMs: number; allocations: string[] }
export interface DemoReport { scenario: string; description: string; ranAt: string; initialStock: number; finalStock: number; events: DemoEventLine[]; observations: Record<string, unknown>; passed: boolean }

export interface ConsumptionReport { from: string; to: string; totalQuantity: number; totalEvents: number; byMedicine: { key: string; label: string; quantity: number; events: number }[]; byDepartment: { key: string; label: string; quantity: number; events: number }[] }
export interface ConsumptionUploadRowResult {
  rowNumber: number
  medicineInput: string
  medicineId?: string
  medicineName?: string
  quantity: number
  department: string
  status: 'COMPLETED' | 'FAILED'
  duplicate: boolean
  resultingTotal?: number
  worker?: string
  allocations: string[]
  errorCode?: string
  errorMessage?: string
}
export interface ConsumptionUploadResponse {
  filename: string
  totalRows: number
  successfulRows: number
  failedRows: number
  totalQuantityRecorded: number
  rows: ConsumptionUploadRowResult[]
}
export interface StockReportRow { code: string; name: string; total: number; usable: number; expired: number; reorderLevel: number; criticalLevel: number; status: StockStatus; nextExpiry?: string }
export interface StockReport { generatedAt: string; rows: StockReportRow[] }

export interface Meta { departments: string[]; criticalities: Criticality[]; roles: Role[]; eventTypes: string[] }
export interface ApiErrorBody { status: number; code: string; message: string; details?: string[] }
