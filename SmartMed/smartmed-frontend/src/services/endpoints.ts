import { api, downloadFile } from './api'
import type * as T from '../types'

type Params = Record<string, string | number | boolean | undefined | null>
const clean = (p?: Params) => Object.fromEntries(Object.entries(p ?? {}).filter(([, v]) => v !== undefined && v !== null && v !== ''))
const get = async <R>(url: string, params?: Params) => (await api.get<R>(url, { params: clean(params) })).data
const post = async <R>(url: string, body?: unknown, headers?: Record<string, string>) => (await api.post<R>(url, body, { headers })).data
const put = async <R>(url: string, body?: unknown) => (await api.put<R>(url, body)).data

export const AuthApi = {
  login: (username: string, password: string) => post<T.LoginResponse>('/auth/login', { username, password }),
  logout: () => post<void>('/auth/logout'),
  me: () => get<T.User>('/auth/me'),
}
export const UserApi = {
  update: (b: { fullName: string; email: string; department?: string }) => put<T.User>('/users/me', b),
  changePassword: (b: { currentPassword: string; newPassword: string }) => post<void>('/users/me/password', b),
}
export const MetaApi = { get: () => get<T.Meta>('/meta') }

export const MedicineApi = {
  search: (p: Params) => get<T.PageResponse<T.Medicine>>('/medicines', p),
  get: (id: string) => get<T.Medicine>(`/medicines/${id}`),
  create: (b: T.MedicineInput) => post<T.Medicine>('/medicines', b),
  update: (id: string, b: T.MedicineInput) => put<T.Medicine>(`/medicines/${id}`, b),
  remove: async (id: string) => (await api.delete(`/medicines/${id}`)).data as { deactivated?: boolean; message?: string } | '',
  types: () => get<T.MedicineType[]>('/medicine-types'),
  createType: (b: { name: string; description?: string }) => post<T.MedicineType>('/medicine-types', b),
  updateType: (id: string, b: { name: string; description?: string; active?: boolean }) => put<T.MedicineType>(`/medicine-types/${id}`, b),
  removeType: (id: string) => api.delete(`/medicine-types/${id}`),
}
export const BatchApi = {
  list: (p: Params) => get<T.PageResponse<T.Batch>>('/batches', p),
  create: (b: { medicineId: string; batchNumber: string; supplierId?: string; quantity: number; expiryDate: string }) => post<T.Batch>('/batches', b),
  update: (id: string, b: { batchNumber?: string; supplierId?: string; expiryDate?: string; quantity?: number; reason?: string; version?: number }) => put<T.Batch>(`/batches/${id}`, b),
}
export const ConsumptionApi = {
  record: (b: { medicineId: string; quantity: number; department: string; consumedAt?: string }, idempotencyKey: string) =>
    post<T.ConsumptionResponse>('/consumption', b, { 'Idempotency-Key': idempotencyKey }),
  history: (p: Params) => get<T.PageResponse<T.ConsumptionLog>>('/consumption', p),
  upload: (file: File) => {
    const data = new FormData()
    data.append('file', file)
    return post<T.ConsumptionUploadResponse>('/consumption/upload', data)
  },
  downloadTemplate: () => downloadFile('/consumption/template', {}, 'consumption_template.csv'),
}
export const DashboardApi = {
  summary: () => get<T.DashboardSummary>('/dashboard/summary'),
  alerts: (p: Params) => get<T.PageResponse<T.StockAlert>>('/dashboard/stock-alerts', p),
  analytics: (days: number) => get<T.Analytics>('/dashboard/analytics', { days }),
  expirySweep: () => post<{ writeOffEventsSubmitted: number }>('/inventory/expiry-sweep'),
}
export const RestockApi = {
  list: (p: Params) => get<T.PageResponse<T.ReorderTask>>('/restock/tasks', p),
  priority: () => get<T.TaskView[]>('/restock/tasks/priority'),
  emergency: (b: { medicineId: string; reason: string; overrideScore?: number }) => post<T.ReorderTask>('/restock/tasks/emergency', b),
  approve: (id: string, note?: string) => post<T.ReorderTask>(`/restock/tasks/${id}/approve`, { note }),
  reject: (id: string, note: string) => post<T.ReorderTask>(`/restock/tasks/${id}/reject`, { note }),
}
export const SupplierApi = {
  list: (p: Params) => get<T.PageResponse<T.Supplier>>('/suppliers', p),
  create: (b: T.SupplierInput) => post<T.Supplier>('/suppliers', b),
  update: (id: string, b: T.SupplierInput) => put<T.Supplier>(`/suppliers/${id}`, b),
}
export const PoApi = {
  list: (p: Params) => get<T.PageResponse<T.PurchaseOrder>>('/purchase-orders', p),
  get: (id: string) => get<T.PurchaseOrderDetail>(`/purchase-orders/${id}`),
  create: (b: { supplierId: string; expectedDate?: string; notes?: string; taskId?: string; items: { medicineId: string; quantity: number; unitCost: number }[] }) => post<T.PurchaseOrderDetail>('/purchase-orders', b),
  send: (id: string) => post<T.PurchaseOrderDetail>(`/purchase-orders/${id}/send`),
  cancel: (id: string) => post<T.PurchaseOrderDetail>(`/purchase-orders/${id}/cancel`),
}
export const ReceiptApi = {
  list: (p: Params) => get<T.PageResponse<T.StockReceipt>>('/stock-receipts', p),
  receive: (b: { purchaseOrderId: string; idempotencyKey: string; lines: { medicineId: string; batchNumber: string; quantity: number; expiryDate: string }[] }) => post<T.StockReceipt[]>('/stock-receipts', b),
}
export const ReportApi = {
  consumption: (p: Params) => get<T.ConsumptionReport>('/reports/consumption', p),
  stock: () => get<T.StockReport>('/reports/stock'),
}
export const AuditApi = { list: (p: Params) => get<T.PageResponse<T.AuditLog>>('/audit-logs', p) }
export const NotificationApi = {
  list: () => get<T.AppNotification[]>('/notifications'),
  unread: () => get<{ unread: number }>('/notifications/unread-count'),
  read: (id: string) => post<void>(`/notifications/${id}/read`),
  readAll: () => post<void>('/notifications/read-all'),
}
export const EngineApi = {
  status: () => get<T.EngineStatus>('/engines/status'),
  os: () => get<T.OsMetrics>('/engines/os/metrics'),
  heap: () => get<T.HeapSnapshot>('/engines/daa/heap'),
  recalc: () => post<{ recalculatedTasks: number; validHeap: boolean }>('/engines/daa/recalculate'),
  rebuild: () => post<{ rebuiltFromPersistedTasks: number }>('/engines/daa/rebuild'),
  demo: (scenario: string) => post<T.DemoReport>(`/engines/os/demo/${scenario}`),
}
